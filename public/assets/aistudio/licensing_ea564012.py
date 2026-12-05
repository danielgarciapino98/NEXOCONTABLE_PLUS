"""Licencia por negocio: tokens NEXO1 firmados (ECDSA P-256) ligados al ID del servidor."""
from __future__ import annotations

import base64
import calendar
import datetime as dt
import hashlib
import json

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.serialization import load_der_public_key

from .db import get_meta, set_meta
from .util import ApiError, now_ms

# Misma clave pública que LicenseContract en la app Android. La privada NUNCA va en el repositorio.
PUBLIC_KEY_SPKI_B64 = ("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEA5TTINO98AlHcMf5kxBCJJloMG9M1GrkIzlrRFvZ48u1H"
                       "/AYcppg5hbq7dNABdGTYSibDtd9oFbpBFvJlLjaMw==")
DAY_MS = 86_400_000
TRIAL_MS = 7 * DAY_MS


def _b64url(part: str) -> bytes:
    return base64.urlsafe_b64decode(part + "=" * (-len(part) % 4))


def add_months(ms: int, months: int) -> int:
    d = dt.datetime.fromtimestamp(ms / 1000)
    year, month0 = divmod(d.year * 12 + d.month - 1 + months, 12)
    day = min(d.day, calendar.monthrange(year, month0 + 1)[1])
    return int(d.replace(year=year, month=month0 + 1, day=day).timestamp() * 1000)


class Licensing:
    def __init__(self, db, public_key_b64: str = PUBLIC_KEY_SPKI_B64):
        self.db = db
        self.key = load_der_public_key(base64.b64decode(public_key_b64))

    def verify_token(self, token: str, server_id: str) -> dict:
        parts = token.strip().split(".")
        if len(parts) != 3 or parts[0] != "NEXO1":
            raise ApiError("Formato inválido. El código debe comenzar con NEXO1.")
        try:
            payload, signature = _b64url(parts[1]), _b64url(parts[2])
            self.key.verify(signature, payload, ec.ECDSA(hashes.SHA256()))
            data = json.loads(payload.decode("utf-8"))
            assert data["v"] == 1 and data["licenseId"]
            issued, expires = int(data["issuedAt"]), int(data["expiresAt"])
        except Exception:
            raise ApiError("Firma digital inválida o licencia dañada.")
        # No se admiten licencias comodín ("*"): servirían en cualquier servidor.
        if str(data.get("deviceId", "")).lower() != server_id.lower():
            raise ApiError("Este código no fue emitido para este servidor.")
        if expires <= issued:
            raise ApiError("Fechas de vigencia inconsistentes.")
        return data

    def status(self, conn) -> dict:
        # max_seen_ms impide alargar la licencia atrasando el reloj de Windows.
        now = max(now_ms(), int(get_meta(conn, "max_seen_ms", "0")))
        expires = int(get_meta(conn, "license_expires_at", "0"))
        if expires:
            state = "ACTIVE" if now <= expires else "EXPIRED"
        else:
            expires = int(get_meta(conn, "trial_started_at")) + TRIAL_MS
            state = "TRIAL" if now <= expires else "EXPIRED"
        return {"state": state, "canWrite": state != "EXPIRED", "expiresAt": expires,
                "daysRemaining": max(0, -(-(expires - now) // DAY_MS)),
                "licenseId": get_meta(conn, "license_id"), "serverId": get_meta(conn, "server_id")}

    def require_write(self, conn) -> None:
        set_meta(conn, "max_seen_ms", max(now_ms(), int(get_meta(conn, "max_seen_ms", "0"))))
        if not self.status(conn)["canWrite"]:
            raise ApiError("Licencia vencida. Puedes consultar y exportar, pero no registrar operaciones.", 402)

    def activate(self, token: str) -> dict:
        with self.db.write() as conn:
            data = self.verify_token(token, get_meta(conn, "server_id"))
            now = max(now_ms(), int(get_meta(conn, "max_seen_ms", "0")))
            if now > int(data["expiresAt"]):
                raise ApiError("Este código de licencia ya está vencido.")
            digest = hashlib.sha256(token.strip().encode()).hexdigest()
            if conn.execute("SELECT 1 FROM consumed_license_tokens WHERE token_hash=? OR license_id=?",
                            (digest, data["licenseId"])).fetchone():
                raise ApiError("Esta licencia ya fue activada.", 409)
            current = int(get_meta(conn, "license_expires_at", "0"))
            start = current if current > now else now
            months = int(data.get("months", 0) or 0)
            span = int(data["expiresAt"]) - int(data["issuedAt"])
            if months <= 0 and str(data.get("plan", "MONTHLY")).upper() == "MONTHLY" \
                    and 28 <= span // DAY_MS <= 31:
                months = 1
            expires = add_months(start, months) if months > 0 else start + span
            set_meta(conn, "license_expires_at", expires)
            set_meta(conn, "license_id", data["licenseId"])
            conn.execute("INSERT INTO consumed_license_tokens VALUES(?,?,?)", (digest, data["licenseId"], now))
            return self.status(conn)
