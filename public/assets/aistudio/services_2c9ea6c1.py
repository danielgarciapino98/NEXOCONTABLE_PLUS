"""Reglas de negocio. Sin dependencias web: la API solo llama a esta capa."""
from __future__ import annotations

import hashlib
import json

from .db import get_meta, next_revision, set_meta
from .security import OWNER, ROLES, SELLER, WAREHOUSE, User, hash_password, insert_user, MIN_PASSWORD
from .util import ApiError, cents, now_ms, qty, round_half_up, text

CASH, TRANSFER, TRANSFERMOVIL = "Efectivo", "Transferencia", "Transfermóvil"
CARD, CREDIT, OWNER_FUNDS = "Tarjeta", "Crédito / Por pagar", "Aporte del dueño"
METHODS = {"CASH": CASH, "TRANSFER": TRANSFER, "TRANSFERMOVIL": TRANSFERMOVIL, "CARD": CARD,
           "CREDIT": CREDIT, "OWNER": OWNER_FUNDS}
EXPENSE_CATEGORIES = {"ELECTRICITY": "Electricidad", "TRANSPORT": "Transporte", "RENT": "Alquiler",
                      "SALARIES": "Salarios", "REPAIRS": "Reparaciones", "SERVICES": "Servicios",
                      "OTHER": "Otros gastos"}
# tipo -> signo (None = el signo lo da la cantidad)
STOCK_TYPES = {"ENTRY": 1, "LOSS": -1, "DAMAGED": -1, "EXIT": -1, "ADJUSTMENT": None}
EPS = 0.0001


def method(value, allowed: tuple[str, ...]) -> str:
    if value not in allowed:
        raise ApiError("Forma de pago no permitida. Opciones: " + ", ".join(allowed))
    return METHODS[value]


def _items(data: dict, key: str = "lines") -> list[dict]:
    lines = data.get(key)
    if not isinstance(lines, list) or not lines or len(lines) > 1000 or not all(isinstance(x, dict) for x in lines):
        raise ApiError("Agrega al menos una línea válida.")
    return lines


def _int(value, name: str) -> int:
    if isinstance(value, bool) or not isinstance(value, int):
        raise ApiError(f"Falta o no es válido el campo {name}.")
    return value


class Services:
    def __init__(self, db, licensing, publish=lambda events: None):
        self.db = db
        self.licensing = licensing
        self.publish = publish  # recibe la lista de eventos DESPUÉS de confirmar la transacción

    # ---------- idempotencia y transacción común ----------
    def _operation(self, user: User, op_type: str, data: dict, body):
        op_id = text(data.get("clientOperationId"), "clientOperationId", True, 100)
        digest = hashlib.sha256(json.dumps([op_type, data], sort_keys=True, default=str).encode()).hexdigest()
        events: list[dict] = []
        with self.db.write() as conn:
            prior = conn.execute("SELECT * FROM operations WHERE client_operation_id=?", (op_id,)).fetchone()
            if prior:
                if prior["request_hash"] != digest or prior["user_id"] != user.id:
                    raise ApiError("clientOperationId ya usado en una operación distinta.", 409)
                return json.loads(prior["response_json"])
            self.licensing.require_write(conn)
            result = body(conn, op_id, events)
            conn.execute("INSERT INTO operations VALUES(?,?,?,?,?,?)",
                         (op_id, op_type, user.id, digest, json.dumps(result), now_ms()))
        self.publish(events)
        return result

    def _mutate(self, body):
        events: list[dict] = []
        with self.db.write() as conn:
            self.licensing.require_write(conn)
            result = body(conn, events)
        self.publish(events)
        return result

    @staticmethod
    def _event(conn, events, kind: str, **extra) -> int:
        rev = next_revision(conn)
        events.append({"type": kind, "revision": rev, **extra})
        return rev

    # ---------- usuarios y negocio ----------
    def setup(self, business_name: str, owner_username: str, password: str, display_name: str = "") -> None:
        """Alta inicial. Solo la usa el panel local de Windows."""
        with self.db.write() as conn:
            if conn.execute("SELECT 1 FROM users").fetchone():
                raise ApiError("El negocio ya está configurado.", 409)
            set_meta(conn, "business_name", text(business_name, "negocio", True, 120))
            set_meta(conn, "currency_code", "CUP")
            set_meta(conn, "currency_symbol", "CUP ")
            insert_user(conn, owner_username, display_name, password, OWNER)

    def business(self) -> dict:
        with self.db.read() as conn:
            return {"name": get_meta(conn, "business_name", ""), "currencyCode": get_meta(conn, "currency_code", "CUP"),
                    "currencySymbol": get_meta(conn, "currency_symbol", "CUP "),
                    "configured": conn.execute("SELECT 1 FROM users").fetchone() is not None}

    def list_users(self, user: User) -> list[dict]:
        user.require(OWNER)
        with self.db.read() as conn:
            return [{"id": r["id"], "username": r["username"], "displayName": r["display_name"], "role": r["role"],
                     "isActive": bool(r["is_active"])} for r in conn.execute("SELECT * FROM users ORDER BY id")]

    def create_user(self, user: User, data: dict) -> dict:
        user.require(OWNER)
        return self._mutate(lambda conn, ev: {"id": insert_user(
            conn, data.get("username"), data.get("displayName"), data.get("password"), data.get("role"))})

    def update_user(self, user: User, user_id: int, data: dict) -> dict:
        user.require(OWNER)

        def body(conn, ev):
            row = conn.execute("SELECT * FROM users WHERE id=?", (user_id,)).fetchone()
            if not row:
                raise ApiError("Usuario no encontrado.", 404)
            role = data.get("role", row["role"])
            active = bool(data.get("isActive", row["is_active"]))
            if role not in ROLES:
                raise ApiError("Rol no válido.")
            if row["role"] == OWNER and (role != OWNER or not active) and conn.execute(
                    "SELECT COUNT(*) FROM users WHERE role='OWNER' AND is_active=1").fetchone()[0] <= 1:
                raise ApiError("Debe quedar al menos un Dueño activo.")
            if (role != row["role"] or not active) and conn.execute(
                    "SELECT 1 FROM sub_boxes WHERE user_id=? AND closed_at IS NULL", (user_id,)).fetchone():
                raise ApiError("Cierra primero la sub-caja de este usuario.")
            conn.execute("UPDATE users SET role=?, is_active=? WHERE id=?", (role, int(active), user_id))
            password = data.get("password")
            if password is not None:
                if not isinstance(password, str) or len(password) < MIN_PASSWORD:
                    raise ApiError(f"La contraseña debe tener al menos {MIN_PASSWORD} caracteres.")
                conn.execute("UPDATE users SET password_hash=?, password_salt=? WHERE id=?",
                             (*hash_password(password), user_id))
            if password is not None or role != row["role"] or not active:
                conn.execute("DELETE FROM sessions WHERE user_id=?", (user_id,))
            return {"id": user_id}
        return self._mutate(body)

    # ---------- productos ----------
    @staticmethod
    def product_dto(row, user: User) -> dict:
        dto = {"id": row["id"], "code": row["code"], "name": row["name"], "description": row["description"],
               "category": row["category"], "salePriceCents": row["sale_price_cents"], "stock": row["stock"],
               "minStock": row["min_stock"], "imageName": row["image_name"], "isActive": bool(row["is_active"]),
               "updatedAt": row["updated_at"], "revision": row["rev"]}
        if user.role in (OWNER, WAREHOUSE):
            dto["costPriceCents"] = row["cost_price_cents"]
        return dto

    def list_products(self, user: User, since: int = 0, limit: int = 500, after_id: int = 0) -> dict:
        """Catálogo sin límite total, paginado por id. `since` devuelve solo lo cambiado."""
        limit = max(1, min(limit, 1000))
        with self.db.read() as conn:
            rows = conn.execute("SELECT * FROM products WHERE rev>? AND id>? ORDER BY id LIMIT ?",
                                (since, after_id, limit)).fetchall()
            return {"revision": int(get_meta(conn, "revision", "0")),
                    "items": [self.product_dto(r, user) for r in rows],
                    "nextAfterId": rows[-1]["id"] if len(rows) == limit else None}

    def save_product(self, user: User, data: dict, product_id: int | None = None) -> dict:
        user.require(OWNER)

        def body(conn, ev):
            old = None
            if product_id is not None:
                old = conn.execute("SELECT * FROM products WHERE id=?", (product_id,)).fetchone()
                if not old:
                    raise ApiError("Producto no encontrado.", 404)

            def pick(key, column, default):
                return data[key] if key in data else (old[column] if old else default)

            code = text(pick("code", "code", ""), "código", True, 80)
            clash = conn.execute("SELECT id FROM products WHERE code=?", (code,)).fetchone()
            if clash and clash["id"] != product_id:
                raise ApiError("Ya existe un producto con ese código.", 409)
            values = [code, text(pick("name", "name", ""), "nombre", True, 200),
                      text(pick("description", "description", ""), "descripción", False, 2000),
                      text(pick("category", "category", "General"), "categoría", False, 80) or "General",
                      cents(pick("costPriceCents", "cost_price_cents", 0), "costo"),
                      cents(pick("salePriceCents", "sale_price_cents", 0), "precio"),
                      qty(pick("minStock", "min_stock", 0)), int(bool(pick("isActive", "is_active", True))), now_ms()]
            rev = self._event(conn, ev, "products.changed")
            if old:
                # El stock nunca se edita aquí: solo mediante operaciones con historial.
                conn.execute("UPDATE products SET code=?,name=?,description=?,category=?,cost_price_cents=?,"
                             "sale_price_cents=?,min_stock=?,is_active=?,updated_at=?,rev=? WHERE id=?",
                             (*values, rev, product_id))
                pid = product_id
            else:
                stock = qty(data.get("stock", 0))
                if stock < 0:
                    raise ApiError("El stock inicial no puede ser negativo.")
                pid = conn.execute(
                    "INSERT INTO products(code,name,description,category,cost_price_cents,sale_price_cents,"
                    "min_stock,is_active,updated_at,rev,created_at,stock) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                    (*values, rev, now_ms(), stock)).lastrowid
                if stock > 0:
                    row = conn.execute("SELECT * FROM products WHERE id=?", (pid,)).fetchone()
                    self._movement(conn, row, "ENTRY", stock, 0, stock, row["cost_price_cents"],
                                   "Stock inicial", "MANUAL", None, user.username)
            ev[-1]["productIds"] = [pid]
            return self.product_dto(conn.execute("SELECT * FROM products WHERE id=?", (pid,)).fetchone(), user)
        return self._mutate(body)

    @staticmethod
    def _movement(conn, product, kind, delta, before, after, unit_cost, reason, ref_type, ref_id, who, when=None):
        conn.execute("INSERT INTO inventory_movements(product_id,product_code,product_name,type,quantity_delta,"
                     "previous_stock,new_stock,unit_cost_cents,reason,reference_type,reference_id,performed_by,timestamp)"
                     " VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                     (product["id"], product["code"], product["name"], kind, delta, before, after, unit_cost,
                      reason, ref_type, ref_id, who, when or now_ms()))

    @staticmethod
    def _product(conn, product_id):
        row = conn.execute("SELECT * FROM products WHERE id=?", (_int(product_id, "productId"),)).fetchone()
        if not row:
            raise ApiError("Producto no encontrado.", 404)
        return row

    def _set_stock(self, conn, ev, product, new_stock: float, cost: int | None = None):
        conn.execute("UPDATE products SET stock=?, cost_price_cents=?, updated_at=?, rev=? WHERE id=?",
                     (new_stock, product["cost_price_cents"] if cost is None else cost, now_ms(),
                      self._event(conn, ev, "stock.changed", productIds=[product["id"]]), product["id"]))

    # ---------- turno global y sub-cajas ----------
    @staticmethod
    def _active_shift(conn, required=True):
        row = conn.execute("SELECT * FROM shifts WHERE closed_at IS NULL").fetchone()
        if not row and required:
            raise ApiError("No hay un turno abierto en el negocio.", 409)
        return row

    @staticmethod
    def _open_box(conn, shift_id, user_id, required=True):
        row = conn.execute("SELECT * FROM sub_boxes WHERE shift_id=? AND user_id=? AND closed_at IS NULL",
                           (shift_id, user_id)).fetchone()
        if not row and required:
            raise ApiError("Abre tu sub-caja antes de registrar operaciones.", 409)
        return row

    @staticmethod
    def _balance(conn, shift_id, box, channels: tuple[str, ...], opening: int = 0) -> int:
        """Saldo de una sub-caja (box=id) o del fondo central del turno (box=None)."""
        marks = ",".join("?" * len(channels))
        total = conn.execute(
            f"SELECT COALESCE(SUM(CASE WHEN is_income THEN amount_cents ELSE -amount_cents END),0) "
            f"FROM cash_movements WHERE shift_id=? AND sub_box_id IS ? AND payment_channel IN ({marks})",
            (shift_id, box, *channels)).fetchone()[0]
        return opening + total

    @staticmethod
    def _cash(conn, kind, amount, income, channel, description, ref_type, ref_id, who, shift_id, box_id, when=None):
        conn.execute("INSERT INTO cash_movements(type,amount_cents,is_income,payment_channel,description,"
                     "reference_type,reference_id,performed_by,timestamp,shift_id,sub_box_id) "
                     "VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                     (kind, amount, int(income), channel, description, ref_type, ref_id, who,
                      when or now_ms(), shift_id, box_id))

    def shift_status(self, user: User) -> dict:
        with self.db.read() as conn:
            shift = self._active_shift(conn, False)
            if not shift:
                return {"shift": None, "myBox": None, "boxes": []}
            rows = conn.execute("SELECT b.*, u.username FROM sub_boxes b JOIN users u ON u.id=b.user_id "
                                "WHERE shift_id=? ORDER BY b.id", (shift["id"],)).fetchall()
            boxes = []
            for r in rows:
                if user.role != OWNER and r["user_id"] != user.id:
                    continue
                boxes.append({"id": r["id"], "userId": r["user_id"], "username": r["username"],
                              "openedAt": r["opened_at"], "closedAt": r["closed_at"],
                              "openingCashCents": r["opening_cash_cents"],
                              "expectedCashCents": r["expected_cash_cents"] if r["closed_at"] else
                              self._balance(conn, shift["id"], r["id"], (CASH,), r["opening_cash_cents"]),
                              "countedCashCents": r["counted_cash_cents"], "differenceCents": r["difference_cents"]})
            info = {"id": shift["id"], "openedAt": shift["opened_at"], "openedBy": shift["opened_by"]}
            if user.role == OWNER:
                info["openingCashCents"] = shift["opening_cash_cents"]
                info["centralCashCents"] = self._balance(conn, shift["id"], None, (CASH,), shift["opening_cash_cents"])
            mine = next((b for b in boxes if b["userId"] == user.id and b["closedAt"] is None), None)
            return {"shift": info, "myBox": mine, "boxes": boxes}

    def open_shift(self, user: User, data: dict) -> dict:
        user.require(OWNER)

        def body(conn, op_id, ev):
            if self._active_shift(conn, False):
                raise ApiError("Ya hay un turno abierto.", 409)
            sid = conn.execute("INSERT INTO shifts(opened_at,opened_by,opening_cash_cents,notes) VALUES(?,?,?,?)",
                               (now_ms(), user.username, cents(data.get("openingCashCents", 0), "fondo inicial"),
                                text(data.get("notes"), "notas"))).lastrowid
            self._event(conn, ev, "shift.changed", shiftId=sid)
            return {"shiftId": sid}
        return self._operation(user, "shift.open", data, body)

    def open_box(self, user: User, data: dict) -> dict:
        user.require(OWNER, SELLER)

        def body(conn, op_id, ev):
            shift = self._active_shift(conn)
            if self._open_box(conn, shift["id"], user.id, False):
                raise ApiError("Ya tienes una sub-caja abierta.", 409)
            bid = conn.execute("INSERT INTO sub_boxes(shift_id,user_id,opened_at,opening_cash_cents) VALUES(?,?,?,?)",
                               (shift["id"], user.id, now_ms(),
                                cents(data.get("openingCashCents", 0), "fondo inicial"))).lastrowid
            self._event(conn, ev, "shift.changed", shiftId=shift["id"])
            return {"boxId": bid}
        return self._operation(user, "box.open", data, body)

    def close_box(self, user: User, box_id: int, data: dict) -> dict:
        user.require(OWNER, SELLER)

        def body(conn, op_id, ev):
            box = conn.execute("SELECT * FROM sub_boxes WHERE id=?", (box_id,)).fetchone()
            if not box or (user.role != OWNER and box["user_id"] != user.id):
                raise ApiError("Sub-caja no encontrada.", 404)
            if box["closed_at"]:
                raise ApiError("La sub-caja ya está cerrada.", 409)
            counted = cents(data.get("countedCashCents"), "efectivo contado")
            expected = self._balance(conn, box["shift_id"], box_id, (CASH,), box["opening_cash_cents"])
            conn.execute("UPDATE sub_boxes SET closed_at=?,expected_cash_cents=?,counted_cash_cents=?,"
                         "difference_cents=?,notes=? WHERE id=?",
                         (now_ms(), expected, counted, counted - expected, text(data.get("notes"), "notas"), box_id))
            self._event(conn, ev, "shift.changed", shiftId=box["shift_id"])
            return {"boxId": box_id, "expectedCashCents": expected, "differenceCents": counted - expected}
        return self._operation(user, f"box.close:{box_id}", data, body)

    def close_shift(self, user: User, data: dict) -> dict:
        user.require(OWNER)

        def body(conn, op_id, ev):
            shift = self._active_shift(conn)
            if conn.execute("SELECT 1 FROM sub_boxes WHERE shift_id=? AND closed_at IS NULL", (shift["id"],)).fetchone():
                raise ApiError("Hay sub-cajas abiertas. Ciérralas antes de cerrar el turno.", 409)
            # Esperado = fondo central + movimientos centrales + lo esperado de cada sub-caja.
            expected = self._balance(conn, shift["id"], None, (CASH,), shift["opening_cash_cents"]) + conn.execute(
                "SELECT COALESCE(SUM(expected_cash_cents),0) FROM sub_boxes WHERE shift_id=?", (shift["id"],)).fetchone()[0]
            counted = cents(data.get("countedCashCents"), "efectivo contado")
            conn.execute("UPDATE shifts SET closed_at=?,closed_by=?,expected_cash_cents=?,counted_cash_cents=?,"
                         "difference_cents=?,notes=trim(notes||' '||?) WHERE id=?",
                         (now_ms(), user.username, expected, counted, counted - expected,
                          text(data.get("notes"), "notas"), shift["id"]))
            self._event(conn, ev, "shift.changed", shiftId=shift["id"])
            return {"shiftId": shift["id"], "expectedCashCents": expected, "differenceCents": counted - expected}
        return self._operation(user, "shift.close", data, body)

    # ---------- ventas ----------
    @staticmethod
    def _sale_dto(conn, sale_id: int, user: User) -> dict:
        s = conn.execute("SELECT * FROM sales WHERE id=?", (sale_id,)).fetchone()
        owner = user.role == OWNER
        dto = {"id": s["id"], "receiptNumber": s["receipt_number"], "clientOperationId": s["client_operation_id"],
               "customerName": s["customer_name"], "subtotalCents": s["subtotal_cents"],
               "discountCents": s["discount_cents"], "totalCents": s["total_cents"],
               "paymentMethod": s["payment_method"], "paymentAccountLabel": s["payment_account_label"],
               "amountPaidCents": s["amount_paid_cents"], "changeCents": s["change_cents"], "notes": s["notes"],
               "performedBy": s["performed_by"], "timestamp": s["timestamp"], "shiftId": s["shift_id"],
               "returnedCents": s["returned_cents"], "returnNotes": s["return_notes"], "items": []}
        if owner:
            dto["totalCostCents"] = s["total_cost_cents"]
        for i in conn.execute("SELECT * FROM sale_items WHERE sale_id=? ORDER BY id", (sale_id,)):
            dto["items"].append({"id": i["id"], "productId": i["product_id"], "productCode": i["product_code"],
                                 "productName": i["product_name"], "quantity": i["quantity"],
                                 "unitPriceCents": i["unit_price_cents"], "lineTotalCents": i["line_total_cents"],
                                 "returnedQuantity": i["returned_quantity"],
                                 **({"unitCostCents": i["unit_cost_cents"]} if owner else {})})
        return dto

    def list_sales(self, user: User, limit: int = 100, before_id: int | None = None) -> list[dict]:
        user.require(OWNER, SELLER)
        sql, args = "SELECT id FROM sales WHERE 1=1", []
        if user.role == SELLER:
            sql, args = sql + " AND performed_by=?", [user.username]
        if before_id:
            sql += " AND id<?"
            args.append(before_id)
        with self.db.read() as conn:
            rows = conn.execute(sql + " ORDER BY id DESC LIMIT ?", (*args, max(1, min(limit, 500)))).fetchall()
            return [self._sale_dto(conn, r["id"], user) for r in rows]

    def create_sale(self, user: User, data: dict) -> dict:
        user.require(OWNER, SELLER)

        def body(conn, op_id, ev):
            shift = self._active_shift(conn)
            box = self._open_box(conn, shift["id"], user.id)
            pay = method(data.get("paymentMethod"), tuple(METHODS))
            discount = cents(data.get("discountCents", 0), "descuento")
            subtotal = total_cost = 0
            items = []
            for line in _items(data):
                amount = qty(line.get("quantity"))
                if amount <= 0:
                    raise ApiError("Todas las cantidades deben ser mayores a cero.")
                p = self._product(conn, line.get("productId"))  # se relee por línea: admite repetidos
                if not p["is_active"]:
                    raise ApiError(f"{p['name']} está archivado.", 409)
                left = round(p["stock"] - amount, 4)
                if left < -EPS:
                    raise ApiError(f"Stock insuficiente para {p['name']} (disponible: {p['stock']:g}).", 409)
                line_total = round_half_up(p["sale_price_cents"] * amount)
                line_cost = round_half_up(p["cost_price_cents"] * amount)
                subtotal += line_total
                total_cost += line_cost
                self._set_stock(conn, ev, p, max(left, 0.0))
                items.append((p, amount, line_total, line_cost, p["stock"], max(left, 0.0)))
            if discount > subtotal:
                raise ApiError("El descuento no puede superar el subtotal.")
            total = subtotal - discount
            paid = cents(data.get("amountPaidCents", 0), "monto recibido") if pay == CASH else total
            if paid < total:
                raise ApiError("El monto recibido es menor al total a cobrar.")
            account = None
            if data.get("paymentAccountId") is not None:
                account = conn.execute("SELECT * FROM payment_accounts WHERE id=? AND is_active=1",
                                       (_int(data["paymentAccountId"], "paymentAccountId"),)).fetchone()
                if not account:
                    raise ApiError("Cuenta de pago no encontrada.", 404)
            number = conn.execute("SELECT COALESCE(MAX(id),0)+1 FROM sales").fetchone()[0]
            receipt = f"V-{number:08d}"
            sale_id = conn.execute(
                "INSERT INTO sales(receipt_number,client_operation_id,customer_name,subtotal_cents,discount_cents,"
                "total_cents,total_cost_cents,payment_method,payment_account_id,payment_account_label,"
                "amount_paid_cents,change_cents,notes,performed_by,timestamp,shift_id,sub_box_id) "
                "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                (receipt, op_id, text(data.get("customerName"), "cliente", False, 200), subtotal, discount, total,
                 total_cost, pay, account["id"] if account else None,
                 f"{account['bank_name']} • ****{account['last_four']}" if account else "",
                 paid, paid - total, text(data.get("notes"), "notas"), user.username, now_ms(),
                 shift["id"], box["id"])).lastrowid
            for p, amount, line_total, line_cost, before, after in items:
                conn.execute("INSERT INTO sale_items(sale_id,product_id,product_code,product_name,quantity,"
                             "unit_price_cents,unit_cost_cents,line_total_cents,line_cost_cents) VALUES(?,?,?,?,?,?,?,?,?)",
                             (sale_id, p["id"], p["code"], p["name"], amount, p["sale_price_cents"],
                              p["cost_price_cents"], line_total, line_cost))
                self._movement(conn, p, "SALE", -amount, before, after, p["cost_price_cents"],
                               f"Venta {receipt}", "SALE", sale_id, user.username)
            if total > 0 and pay not in (CREDIT, OWNER_FUNDS):
                self._cash(conn, "SALE_INCOME", total, True, pay, f"Cobro venta {receipt} ({pay})",
                           "SALE", sale_id, user.username, shift["id"], box["id"])
            return self._sale_dto(conn, sale_id, user)
        return self._operation(user, "sale", data, body)

    def return_sale(self, user: User, sale_id: int, data: dict) -> dict:
        user.require(OWNER, SELLER)

        def body(conn, op_id, ev):
            shift = self._active_shift(conn)
            box = self._open_box(conn, shift["id"], user.id)
            refund_method = method(data.get("refundMethod"), ("CASH", "TRANSFER", "TRANSFERMOVIL"))
            sale = conn.execute("SELECT * FROM sales WHERE id=?", (sale_id,)).fetchone()
            if not sale:
                raise ApiError("Venta no encontrada.", 404)
            net = sale["total_cents"] - sale["returned_cents"]
            reason = text(data.get("reason"), "motivo") or "Devolución de cliente"
            raw = cost = 0
            summary = []
            for line in _items(data):
                item = conn.execute("SELECT * FROM sale_items WHERE id=? AND sale_id=?",
                                    (_int(line.get("saleItemId"), "saleItemId"), sale_id)).fetchone()
                if not item:
                    raise ApiError("Artículo de venta no encontrado.", 404)
                amount = qty(line.get("quantity"))
                remaining = round(item["quantity"] - item["returned_quantity"], 4)
                if amount <= 0 or amount > remaining + EPS:
                    raise ApiError(f"Cantidad a devolver no válida para {item['product_name']} "
                                   f"(disponible: {remaining:g}).", 409)
                amount = min(amount, remaining)
                raw += item["line_total_cents"] if abs(amount - item["quantity"]) < EPS \
                    else round_half_up(item["unit_price_cents"] * amount)
                cost += round_half_up(item["unit_cost_cents"] * amount)
                conn.execute("UPDATE sale_items SET returned_quantity=? WHERE id=?",
                             (min(round(item["returned_quantity"] + amount, 4), item["quantity"]), item["id"]))
                restock = line.get("restockToSellable", True) is not False
                p = conn.execute("SELECT * FROM products WHERE id=?", (item["product_id"],)).fetchone()
                if p:
                    up = round(p["stock"] + amount, 4)
                    self._movement(conn, p, "RETURN_IN", amount, p["stock"], up, item["unit_cost_cents"],
                                   f"Devolución venta {sale['receipt_number']}: {reason}", "SALE_RETURN",
                                   sale_id, user.username)
                    if restock:
                        self._set_stock(conn, ev, p, up)
                    else:
                        self._movement(conn, p, "DAMAGED", -amount, up, p["stock"], item["unit_cost_cents"],
                                       f"Defectuoso en devolución {sale['receipt_number']}: {reason}",
                                       "SALE_RETURN_DEFECTIVE", sale_id, user.username)
                summary.append(f"{amount:g}x {item['product_name']} ({'al stock' if restock else 'defectuoso'})")
            pending = conn.execute("SELECT 1 FROM sale_items WHERE sale_id=? AND quantity-returned_quantity>?",
                                   (sale_id, EPS)).fetchone()
            if pending:
                ratio = sale["total_cents"] / sale["subtotal_cents"] if sale["subtotal_cents"] else 1.0
                refund = max(0, min(round_half_up(raw * ratio), net))
            else:
                refund = net
            if refund_method == CASH:
                available = self._balance(conn, shift["id"], box["id"], (CASH,), box["opening_cash_cents"])
            else:
                available = self._balance(conn, shift["id"], box["id"], (TRANSFER, TRANSFERMOVIL))
            from_box = max(0, min(refund, available))
            from_owner = refund - from_box
            note = f"{', '.join(summary)} • Reembolso {refund / 100:.2f} ({refund_method}" + \
                   (f", Capital+ {from_owner / 100:.2f}" if from_owner else "") + f") • {reason}"
            conn.execute("UPDATE sales SET returned_cents=?, returned_cost_cents=?, return_notes=? WHERE id=?",
                         (min(sale["returned_cents"] + refund, sale["total_cents"]),
                          min(sale["returned_cost_cents"] + cost, sale["total_cost_cents"]),
                          "\n".join(x for x in (sale["return_notes"], note) if x), sale_id))
            if from_box:
                self._cash(conn, "SALE_RETURN", from_box, False, refund_method,
                           f"Devolución venta {sale['receipt_number']} - {reason}", "SALE_RETURN", sale_id,
                           user.username, shift["id"], box["id"])
            return {**self._sale_dto(conn, sale_id, user), "refundCents": refund, "ownerPortionCents": from_owner}
        return self._operation(user, f"return:{sale_id}", data, body)

    # ---------- inventario y compras ----------
    def stock_movement(self, user: User, data: dict) -> dict:
        user.require(OWNER, WAREHOUSE)

        def body(conn, op_id, ev):
            self._active_shift(conn)
            kind = data.get("type")
            if kind not in STOCK_TYPES:
                raise ApiError("Tipo de movimiento no válido.")
            amount = qty(data.get("quantity"))
            sign = STOCK_TYPES[kind]
            if amount == 0 or (sign is not None and amount < 0):
                raise ApiError("Cantidad no válida para este movimiento.")
            delta = amount if sign is None else sign * amount
            reason = text(data.get("reason"), "motivo")
            if not reason:
                if kind != "ENTRY":
                    raise ApiError("Indica el motivo del movimiento.")
                reason = "Entrada manual de inventario"
            p = self._product(conn, data.get("productId"))
            new_stock = round(p["stock"] + delta, 4)
            if new_stock < -EPS:
                raise ApiError(f"Existencias insuficientes para {p['name']} (disponible: {p['stock']:g}).", 409)
            new_stock = max(new_stock, 0.0)
            unit = None if data.get("unitCostCents") is None else cents(data["unitCostCents"], "costo")
            cost = None
            if delta > 0 and unit is not None:
                base = max(p["stock"], 0)
                cost = round_half_up((base * p["cost_price_cents"] + delta * unit) / (base + delta))
            self._set_stock(conn, ev, p, new_stock, cost)
            self._movement(conn, p, kind, delta, p["stock"], new_stock,
                           p["cost_price_cents"] if unit is None else unit, reason, "MANUAL", None, user.username)
            return {"productId": p["id"], "stock": new_stock}
        return self._operation(user, "stock", data, body)

    def create_purchase(self, user: User, data: dict) -> dict:
        user.require(OWNER, WAREHOUSE)

        def body(conn, op_id, ev):
            pay_code = data.get("paymentMethod")
            pay = method(pay_code, ("CASH", "TRANSFER", "OWNER"))
            supplier = text(data.get("supplierName"), "proveedor", True, 200)
            shift = self._active_shift(conn, False)
            if not shift and pay_code != "OWNER":
                raise ApiError("Con el turno cerrado solo puedes registrar entradas desde Capital+.", 409)
            number = conn.execute("SELECT COALESCE(MAX(id),0)+1 FROM purchases").fetchone()[0]
            invoice = f"C-{number:08d}"
            total = 0
            items = []
            for line in _items(data):
                amount = qty(line.get("quantity"))
                if amount <= 0:
                    raise ApiError("Todas las cantidades deben ser mayores a cero.")
                unit = cents(line.get("unitCostCents"), "costo unitario")
                p = self._product(conn, line.get("productId"))
                line_total = round_half_up(unit * amount)
                total += line_total
                base = max(p["stock"], 0)
                new_stock = round(p["stock"] + amount, 4)
                self._set_stock(conn, ev, p, new_stock,
                                round_half_up((base * p["cost_price_cents"] + amount * unit) / (base + amount)))
                items.append((p, amount, unit, line_total, new_stock))
            when = data.get("purchaseDate")
            when = now_ms() if when is None else _int(when, "purchaseDate")
            paid_from_shift = 0
            if shift and pay_code != "OWNER":
                if pay_code == "CASH":
                    # Fondo central + efectivo ya entregado al cerrar sub-cajas.
                    available = self._balance(conn, shift["id"], None, (CASH,), shift["opening_cash_cents"]) \
                        + conn.execute("SELECT COALESCE(SUM(counted_cash_cents),0) FROM sub_boxes WHERE shift_id=?",
                                       (shift["id"],)).fetchone()[0]
                else:
                    # Las transferencias llegan a la cuenta del negocio: cuentan las de todo el turno.
                    available = conn.execute(
                        "SELECT COALESCE(SUM(CASE WHEN is_income THEN amount_cents ELSE -amount_cents END),0) "
                        "FROM cash_movements WHERE shift_id=? AND payment_channel IN (?,?)",
                        (shift["id"], TRANSFER, TRANSFERMOVIL)).fetchone()[0]
                paid_from_shift = max(0, min(total, available))
            label = OWNER_FUNDS if paid_from_shift == 0 and total > 0 else \
                f"{pay} + Capital+" if paid_from_shift < total else pay
            pid = conn.execute(
                "INSERT INTO purchases(invoice_number,client_operation_id,supplier_name,total_cents,payment_method,"
                "notes,performed_by,purchase_date,created_at,shift_id) VALUES(?,?,?,?,?,?,?,?,?,?)",
                (invoice, op_id, supplier, total, label, text(data.get("notes"), "notas"), user.username, when,
                 now_ms(), shift["id"] if shift else None)).lastrowid
            for p, amount, unit, line_total, new_stock in items:
                conn.execute("INSERT INTO purchase_items(purchase_id,product_id,product_code,product_name,quantity,"
                             "unit_cost_cents,line_total_cents) VALUES(?,?,?,?,?,?,?)",
                             (pid, p["id"], p["code"], p["name"], amount, unit, line_total))
                self._movement(conn, p, "PURCHASE", amount, p["stock"], new_stock, unit,
                               f"Compra {invoice} - {supplier}", "PURCHASE", pid, user.username, when)
            if paid_from_shift:
                self._cash(conn, "PURCHASE_PAYMENT", paid_from_shift, False, pay, f"Pago compra {invoice} ({supplier})",
                           "PURCHASE", pid, user.username, shift["id"], None, when)
            return {"purchaseId": pid, "invoiceNumber": invoice, "totalCents": total,
                    "ownerPortionCents": total - paid_from_shift}
        return self._operation(user, "purchase", data, body)

    # ---------- gastos ----------
    def create_expense(self, user: User, data: dict) -> dict:
        user.require(OWNER, SELLER)

        def body(conn, op_id, ev):
            shift = self._active_shift(conn)
            box = self._open_box(conn, shift["id"], user.id, required=user.role != OWNER)
            pay = method(data.get("paymentMethod"), ("CASH", "TRANSFER"))
            category = EXPENSE_CATEGORIES.get(data.get("category"))
            if not category:
                raise ApiError("Categoría de gasto no válida.")
            concept = text(data.get("concept"), "concepto", True, 300)
            amount = cents(data.get("amountCents"), "importe")
            if amount <= 0:
                raise ApiError("El importe debe ser mayor a cero.")
            box_id = box["id"] if box else None
            eid = conn.execute(
                "INSERT INTO expenses(client_operation_id,category,concept,amount_cents,payment_method,notes,"
                "performed_by,expense_date,created_at,shift_id,sub_box_id) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                (op_id, category, concept, amount, pay, text(data.get("notes"), "notas"), user.username,
                 now_ms(), now_ms(), shift["id"], box_id)).lastrowid
            self._cash(conn, "EXPENSE", amount, False, pay, f"Gasto ({category}): {concept}", "EXPENSE", eid,
                       user.username, shift["id"], box_id)
            self._event(conn, ev, "shift.changed", shiftId=shift["id"])
            return {"expenseId": eid}
        return self._operation(user, "expense", data, body)

    # ---------- cuentas de pago ----------
    def list_accounts(self, user: User) -> list[dict]:
        user.require(OWNER, SELLER)
        with self.db.read() as conn:
            return [{"id": r["id"], "holderName": r["holder_name"], "bankName": r["bank_name"],
                     "accountOrCardNumber": r["account_number"], "phoneNumber": r["phone_number"],
                     "currencyCode": r["currency_code"], "qrImageName": r["qr_image_name"],
                     "supportsTransfer": bool(r["supports_transfer"]),
                     "supportsTransfermovil": bool(r["supports_transfermovil"])}
                    for r in conn.execute("SELECT * FROM payment_accounts WHERE is_active=1 ORDER BY id")]

    def create_account(self, user: User, data: dict) -> dict:
        user.require(OWNER)

        def body(conn, ev):
            number = text(data.get("accountOrCardNumber"), "cuenta", True, 60)
            aid = conn.execute(
                "INSERT INTO payment_accounts(holder_name,bank_name,account_number,last_four,phone_number,"
                "currency_code,supports_transfer,supports_transfermovil,created_at) VALUES(?,?,?,?,?,?,?,?,?)",
                (text(data.get("holderName"), "titular", True, 120), text(data.get("bankName"), "banco", True, 80),
                 number, number.replace(" ", "")[-4:], text(data.get("phoneNumber"), "teléfono", False, 30),
                 text(data.get("currencyCode"), "moneda", False, 8) or "CUP",
                 int(data.get("supportsTransfer", True) is not False),
                 int(data.get("supportsTransfermovil", True) is not False), now_ms())).lastrowid
            self._event(conn, ev, "accounts.changed")
            return {"id": aid}
        return self._mutate(body)

    def delete_account(self, user: User, account_id: int) -> dict:
        user.require(OWNER)

        def body(conn, ev):
            if not conn.execute("UPDATE payment_accounts SET is_active=0 WHERE id=?", (account_id,)).rowcount:
                raise ApiError("Cuenta no encontrada.", 404)
            self._event(conn, ev, "accounts.changed")
            return {"id": account_id}
        return self._mutate(body)
