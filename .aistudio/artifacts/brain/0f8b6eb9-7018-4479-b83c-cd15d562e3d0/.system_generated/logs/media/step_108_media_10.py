"""Usuarios, contraseñas (mismo PBKDF2 que la app Android) y sesiones."""
from __future__ import annotations

import base64
import hashlib
import hmac
import secrets
from dataclasses import dataclass

from .util import ApiError, now_ms, text

OWNER, SELLER, WAREHOUSE = "OWNER", "SELLER", "WAREHOUSE"
ROLES = (OWNER, SELLER, WAREHOUSE)
ITERATIONS = 120_000
SESSION_MS = 30 * 24 * 3600 * 1000
MIN_PASSWORD = 4


def _pbkdf2(password: str, salt: bytes) -> bytes:
    return hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, ITERATIONS, 32)


def hash_password(password: str) -> tuple[str, str]:
    salt = secrets.token_bytes(16)
    return base64.b64encode(_pbkdf2(password, salt)).decode(), base64.b64encode(salt).decode()


def verify_password(password: str, hash_b64: str, salt_b64: str) -> bool:
    try:
        return hmac.compare_digest(_pbkdf2(password, base64.b64decode(salt_b64)), base64.b64decode(hash_b64))
    except Exception:
        return False


def token_hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


@dataclass(frozen=True)
class User:
    id: int
    username: str
    display_name: str
    role: str

    def require(self, *roles: str) -> None:
        if self.role not in roles:
            raise ApiError("Tu rol no permite esta operación.", 403)

    def public(self) -> dict:
        return {"id": self.id, "username": self.username, "displayName": self.display_name, "role": self.role}


def insert_user(conn, username: str, display_name: str, password: str, role: str) -> int:
    username = text(username, "usuario", True, 40)
    if role not in ROLES:
        raise ApiError("Rol no válido.")
    if not isinstance(password, str) or len(password) < MIN_PASSWORD:
        raise ApiError(f"La contraseña debe tener al menos {MIN_PASSWORD} caracteres.")
    if conn.execute("SELECT 1 FROM users WHERE username=?", (username,)).fetchone():
        raise ApiError("Ese nombre de usuario ya existe.", 409)
    hashed, salt = hash_password(password)
    return conn.execute(
        "INSERT INTO users(username,display_name,role,password_hash,password_salt,created_at) VALUES(?,?,?,?,?,?)",
        (username, text(display_name, "nombre", False, 80) or username, role, hashed, salt, now_ms())).lastrowid


class LoginLimiter:
    """Frena intentos repetidos: 5 fallos por usuario e IP bloquean 60 s."""

    def __init__(self):
        self._fails: dict[str, list[int]] = {}

    def check(self, key: str) -> None:
        recent = [t for t in self._fails.get(key, []) if now_ms() - t < 60_000]
        self._fails[key] = recent
        if len(recent) >= 5:
            raise ApiError("Demasiados intentos. Espera un minuto.", 429)

    def fail(self, key: str) -> None:
        self._fails.setdefault(key, []).append(now_ms())

    def ok(self, key: str) -> None:
        self._fails.pop(key, None)


def login(db, username: str, password: str) -> dict:
    with db.read() as conn:
        row = conn.execute("SELECT * FROM users WHERE username=?", (str(username).strip(),)).fetchone()
    if not row or not row["is_active"] or not verify_password(str(password), row["password_hash"], row["password_salt"]):
        raise ApiError("Usuario o contraseña incorrectos.", 401)
    token = secrets.token_urlsafe(32)
    with db.write() as conn:
        conn.execute("DELETE FROM sessions WHERE expires_at<?", (now_ms(),))
        conn.execute("INSERT INTO sessions VALUES(?,?,?,?)",
                     (token_hash(token), row["id"], now_ms(), now_ms() + SESSION_MS))
    return {"token": token, "user": User(row["id"], row["username"], row["display_name"], row["role"]).public()}


def authenticate(db, token: str | None) -> User:
    if token:
        with db.read() as conn:
            row = conn.execute(
                "SELECT u.* FROM sessions s JOIN users u ON u.id=s.user_id "
                "WHERE s.token_hash=? AND s.expires_at>? AND u.is_active=1",
                (token_hash(token), now_ms())).fetchone()
        if row:
            return User(row["id"], row["username"], row["display_name"], row["role"])
    raise ApiError("Sesión no válida. Inicia sesión de nuevo.", 401)


def logout(db, token: str) -> None:
    with db.write() as conn:
        conn.execute("DELETE FROM sessions WHERE token_hash=?", (token_hash(token),))
