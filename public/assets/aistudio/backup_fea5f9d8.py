"""Importador del respaldo de la app clásica (.zip/.json) y exportación del servidor."""
from __future__ import annotations

import base64
import hashlib
import io
import json
import sqlite3
import tempfile
import zipfile
from pathlib import Path

from . import media
from .db import next_revision, set_meta
from .util import ApiError, now_ms

APP_SIGNATURE = "NEXO_CONTABLE_BACKUP"
MAX_ENTRIES = 20_000
MAX_ENTRY_BYTES = 32 * 1024 * 1024
MAX_TOTAL_BYTES = 512 * 1024 * 1024


def _sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _read_zip(raw: bytes) -> dict[str, bytes]:
    """Lee en memoria con límites y verifica checksum.sha256. No extrae nada al disco."""
    entries: dict[str, bytes] = {}
    total = 0
    with zipfile.ZipFile(io.BytesIO(raw)) as zf:
        infos = [i for i in zf.infolist() if not i.is_dir()]
        if len(infos) > MAX_ENTRIES:
            raise ApiError("El ZIP tiene demasiados archivos.", 413)
        for info in infos:
            with zf.open(info) as fh:
                data = fh.read(MAX_ENTRY_BYTES + 1)
            total += len(data)
            if len(data) > MAX_ENTRY_BYTES or total > MAX_TOTAL_BYTES or info.filename in entries:
                raise ApiError("El ZIP es demasiado grande o tiene archivos repetidos.", 413)
            entries[info.filename] = data
    if "backup_data.json" not in entries or "checksum.sha256" not in entries:
        raise ApiError("El ZIP no es un respaldo completo de Nexo Contable.")
    manifest = json.loads(entries["checksum.sha256"])
    expected = manifest.get("entries", {})
    joined = "\n".join(f"{k}:{v}" for k, v in sorted(expected.items()))
    if manifest.get("app") != APP_SIGNATURE or "backup_data.json" not in expected \
            or _sha(joined.encode()) != str(manifest.get("globalSha256", "")).lower():
        raise ApiError("El manifiesto de integridad no es válido.")
    for name, digest in expected.items():
        if name not in entries or _sha(entries[name]) != str(digest).lower():
            raise ApiError(f"El archivo {name} falta o está alterado.")
    return {k: v for k, v in entries.items() if k in expected}


def parse(raw: bytes) -> tuple[dict, dict[str, bytes]]:
    try:
        entries = _read_zip(raw) if raw[:2] == b"PK" else {}
        root = json.loads(entries.get("backup_data.json", raw).decode("utf-8-sig"))
        if root.get("app") != APP_SIGNATURE or not 1 <= int(root.get("formatVersion", 0)) <= 4:
            raise ApiError("No es un respaldo compatible de Nexo Contable.")
        payload = root["dataPayload"]
        if _sha(payload.encode("utf-8")) != str(root["checksumSha256"]).lower():
            raise ApiError("El respaldo está dañado o alterado (SHA-256 no coincide).")
        data = json.loads(payload)
        if not data["users"] or not data["businessConfig"]["businessName"] or "products" not in data:
            raise ApiError("El respaldo está incompleto.")
        return data, entries
    except ApiError:
        raise
    except Exception:
        raise ApiError("No se pudo leer el respaldo.")


def _images(data, entries, map_key, b64_key) -> dict[int, bytes]:
    found = {}
    for key, name in (data.get(map_key) or {}).items():
        if name in entries:
            found[int(key)] = entries[name]
    for key, encoded in (data.get(b64_key) or {}).items():
        try:
            found.setdefault(int(key), base64.b64decode(encoded))
        except ValueError:
            pass
    return found


def _insert(conn, table: str, row: dict) -> None:
    conn.execute(f"INSERT INTO {table}({','.join(row)}) VALUES({','.join('?' * len(row))})", tuple(row.values()))


# tabla destino, clave del respaldo, {columna: (campo, valor por defecto)}
def _spec(**columns):
    return {k: v if isinstance(v, tuple) else (v, None) for k, v in columns.items()}


TABLES = [
    ("sales", "sales", _spec(
        id="id", receipt_number="receiptNumber", client_operation_id="clientOperationId",
        customer_name=("customerName", ""), subtotal_cents="subtotalCents", discount_cents="discountCents",
        total_cents="totalCents", total_cost_cents="totalCostCents", payment_method="paymentMethod",
        payment_account_id="paymentAccountId", payment_account_label=("paymentAccountLabel", ""),
        amount_paid_cents="amountPaidCents", change_cents="changeCents", notes=("notes", ""),
        performed_by="performedBy", timestamp="timestamp", shift_id="shiftId",
        returned_cents=("returnedCents", 0), returned_cost_cents=("returnedCostCents", 0),
        return_notes=("returnNotes", ""))),
    ("sale_items", "saleItems", _spec(
        id="id", sale_id="saleId", product_id="productId", product_code="productCodeSnapshot",
        product_name="productNameSnapshot", quantity="quantity", unit_price_cents="unitPriceCents",
        unit_cost_cents="unitCostCents", line_total_cents="lineTotalCents", line_cost_cents="lineCostCents",
        returned_quantity=("returnedQuantity", 0))),
    ("purchases", "purchases", _spec(
        id="id", invoice_number="invoiceNumber", client_operation_id="clientOperationId",
        supplier_name="supplierName", total_cents="totalCents", payment_method="paymentMethod",
        is_paid=("isPaid", 1), notes=("notes", ""), performed_by="performedBy", purchase_date="purchaseDate",
        created_at=("createdAt", 0), shift_id="shiftId")),
    ("purchase_items", "purchaseItems", _spec(
        id="id", purchase_id="purchaseId", product_id="productId", product_code="productCodeSnapshot",
        product_name="productNameSnapshot", quantity="quantity", unit_cost_cents="unitCostCents",
        line_total_cents="lineTotalCents")),
    ("expenses", "expenses", _spec(
        id="id", client_operation_id="clientOperationId", category="category", concept="concept",
        amount_cents="amountCents", payment_method="paymentMethod", notes=("notes", ""),
        performed_by="performedBy", expense_date="expenseDate", created_at=("createdAt", 0), shift_id="shiftId")),
    ("cash_movements", "cashMovements", _spec(
        id="id", type="type", amount_cents="amountCents", is_income="isIncome",
        payment_channel=("paymentChannel", "Efectivo"), description=("description", ""),
        reference_type="referenceType", reference_id="referenceId", performed_by="performedBy",
        timestamp="timestamp", shift_id="shiftId")),
    ("inventory_movements", "inventoryMovements", _spec(
        id="id", product_id="productId", product_code="productCodeSnapshot", product_name="productNameSnapshot",
        type="type", quantity_delta="quantityDelta", previous_stock="previousStock", new_stock="newStock",
        unit_cost_cents="unitCostCents", reason=("reason", ""), reference_type="referenceType",
        reference_id="referenceId", performed_by="performedBy", timestamp="timestamp")),
]
LEGACY_KEYS = ("cashDenominations", "cashAudits", "inventoryAudits", "inventoryAuditItems", "workShifts")


def import_backup(services, raw: bytes) -> dict:
    """Solo sobre un servidor sin datos comerciales. Todo o nada."""
    data, entries = parse(raw)
    if any(s.get("closedAt") is None for s in data.get("workShifts", [])):
        raise ApiError("El respaldo tiene un turno abierto. Ciérralo en la app clásica y exporta de nuevo.", 409)
    db = services.db
    written: list[str] = []
    try:
        with db.write() as conn:
            services.licensing.require_write(conn)
            for table in ("products", "sales", "purchases", "expenses", "shifts", "cash_movements"):
                if conn.execute(f"SELECT 1 FROM {table} LIMIT 1").fetchone():
                    raise ApiError("El servidor ya tiene datos. La importación solo se hace sobre uno vacío.", 409)
            conn.execute("DELETE FROM sessions")
            conn.execute("DELETE FROM users")
            conn.execute("DELETE FROM payment_accounts")
            cfg = data["businessConfig"]
            set_meta(conn, "business_name", cfg["businessName"])
            set_meta(conn, "currency_code", cfg.get("currencyCode", "CUP"))
            set_meta(conn, "currency_symbol", cfg.get("currencySymbol", "CUP "))
            conn.execute("INSERT INTO legacy_records(kind,payload_json) VALUES('businessConfig',?)",
                         (json.dumps({k: v for k, v in cfg.items() if "icense" not in k}),))
            for u in data["users"]:
                role = {"ADMIN": "OWNER", "OWNER": "OWNER", "WAREHOUSE": "WAREHOUSE"}.get(
                    str(u.get("role", "ADMIN")).upper(), "SELLER")
                _insert(conn, "users", {
                    "id": u["id"], "username": u["username"], "display_name": u["displayName"], "role": role,
                    "password_hash": u["passwordHash"], "password_salt": u["passwordSalt"],
                    "is_active": int(u.get("isActive", True)), "created_at": u.get("createdAt", now_ms())})
            if not conn.execute("SELECT 1 FROM users WHERE role='OWNER' AND is_active=1").fetchone():
                raise ApiError("El respaldo no tiene un administrador activo.")

            def image(kind, blob):
                if not blob:
                    return None
                try:
                    name = media.store(db, kind, blob)
                except ApiError:
                    return None
                written.append(name)
                return name

            rev = next_revision(conn)
            product_images = _images(data, entries, "productImageEntries", "productImagesBase64")
            qr_images = _images(data, entries, "qrImageEntries", "qrImagesBase64")
            for p in data["products"]:
                _insert(conn, "products", {
                    "id": p["id"], "code": p["code"], "name": p["name"], "description": p.get("description", ""),
                    "category": p.get("category", "General"), "cost_price_cents": p["costPriceCents"],
                    "sale_price_cents": p["salePriceCents"], "stock": p["stock"], "min_stock": p["minStock"],
                    "image_name": image("prod", product_images.get(p["id"])),
                    "is_active": int(p.get("isActive", True)), "created_at": p.get("createdAt", now_ms()),
                    "updated_at": p.get("updatedAt", now_ms()), "rev": rev})
            for a in data.get("paymentAccounts", []):
                _insert(conn, "payment_accounts", {
                    "id": a["id"], "holder_name": a["holderName"], "bank_name": a["bankName"],
                    "account_number": a["accountOrCardNumber"], "last_four": a["lastFourDigits"],
                    "phone_number": a.get("phoneNumber", ""), "currency_code": a.get("currencyCode", "CUP"),
                    "qr_image_name": image("qr", qr_images.get(a["id"])),
                    "supports_transfer": int(a.get("supportsTransfer", True)),
                    "supports_transfermovil": int(a.get("supportsTransfermovil", True)),
                    "is_active": int(a.get("isActive", True)), "created_at": a.get("createdAt", now_ms())})
            for s in data.get("workShifts", []):
                _insert(conn, "shifts", {
                    "id": s["id"], "opened_at": s["openedAt"], "closed_at": s["closedAt"],
                    "opened_by": s.get("username", ""), "closed_by": s.get("username", ""),
                    "opening_cash_cents": s.get("openingCashCents", 0),
                    "expected_cash_cents": s.get("expectedCashCents"), "counted_cash_cents": s.get("countedCashCents"),
                    "difference_cents": s.get("differenceCents"), "notes": s.get("notes", "")})
            for table, key, spec in TABLES:
                for item in data.get(key, []):
                    row = {}
                    for column, (field, default) in spec.items():
                        value = item.get(field)
                        value = default if value is None else value
                        row[column] = int(value) if isinstance(value, bool) else value
                    _insert(conn, table, row)
            for key in LEGACY_KEYS:
                for item in data.get(key, []):
                    conn.execute("INSERT INTO legacy_records(kind,payload_json) VALUES(?,?)", (key, json.dumps(item)))
            summary = {"businessName": cfg["businessName"], "users": len(data["users"]),
                       "products": len(data["products"]), "sales": len(data.get("sales", [])),
                       "images": len(written)}
    except BaseException as exc:
        for name in written:
            (db.media_dir / name).unlink(missing_ok=True)
        if isinstance(exc, (KeyError, TypeError, ValueError, sqlite3.Error)):
            raise ApiError(f"El respaldo contiene datos no válidos ({type(exc).__name__}: {exc}).")
        raise
    services.publish([{"type": "products.changed", "revision": rev}])
    return summary


def export_zip(db) -> bytes:
    """Copia consistente de la base + imágenes. Permitida aunque la licencia esté vencida."""
    buffer = io.BytesIO()
    with tempfile.TemporaryDirectory() as tmp:
        copy_path = Path(tmp) / "nexo_pro.db"
        source = sqlite3.connect(db.path)
        target = sqlite3.connect(copy_path)
        try:
            source.backup(target)
            target.execute("DELETE FROM sessions")
            target.commit()
            target.execute("VACUUM")
        finally:
            source.close()
            target.close()
        with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as zf:
            zf.write(copy_path, "nexo_pro.db")
            for file in sorted(db.media_dir.iterdir()):
                if media.NAME_RE.match(file.name):
                    zf.write(file, f"media/{file.name}")
    return buffer.getvalue()
