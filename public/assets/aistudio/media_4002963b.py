"""Imágenes de productos y QR de pago. El nombre lo genera siempre el servidor."""
from __future__ import annotations

import re
import secrets

from .util import ApiError

MAX_IMAGE_BYTES = 8 * 1024 * 1024
NAME_RE = re.compile(r"^(prod|qr)_[0-9a-f]{24}\.(jpg|png|webp)$")


def detect_extension(data: bytes) -> str:
    if data.startswith(b"\xff\xd8\xff"):
        return "jpg"
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return "png"
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "webp"
    raise ApiError("La imagen debe ser JPG, PNG o WEBP.", 415)


def store(db, kind: str, data: bytes) -> str:
    if not data or len(data) > MAX_IMAGE_BYTES:
        raise ApiError("La imagen está vacía o supera 8 MB.", 413)
    name = f"{kind}_{secrets.token_hex(12)}.{detect_extension(data)}"
    (db.media_dir / name).write_bytes(data)
    return name


def path_for(db, name: str):
    path = db.media_dir / name
    if not NAME_RE.match(name) or not path.is_file():
        raise ApiError("Imagen no encontrada.", 404)
    return path


def attach(services, user, kind: str, target_id: int, data: bytes) -> dict:
    """kind: 'prod' (producto) o 'qr' (cuenta de pago)."""
    user.require("OWNER")
    table, column = ("products", "image_name") if kind == "prod" else ("payment_accounts", "qr_image_name")
    written: list[str] = []
    old: list[str] = []

    def body(conn, events):
        row = conn.execute(f"SELECT {column} FROM {table} WHERE id=?", (target_id,)).fetchone()
        if not row:
            raise ApiError("Registro no encontrado.", 404)
        written.append(store(services.db, kind, data))
        old.append(row[0] or "")
        conn.execute(f"UPDATE {table} SET {column}=? WHERE id=?", (written[0], target_id))
        if kind == "prod":
            rev = services._event(conn, events, "products.changed", productIds=[target_id])
            conn.execute("UPDATE products SET rev=? WHERE id=?", (rev, target_id))
        else:
            services._event(conn, events, "accounts.changed")
        return {"imageName": written[0]}

    result = services._mutate(body)
    if old[0] and NAME_RE.match(old[0]):
        (services.db.media_dir / old[0]).unlink(missing_ok=True)
    return result
