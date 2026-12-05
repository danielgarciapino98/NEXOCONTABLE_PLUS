"""SQLite en modo WAL. Una conexión por operación; las escrituras usan BEGIN IMMEDIATE."""
from __future__ import annotations

import sqlite3
import uuid
from contextlib import contextmanager
from pathlib import Path

from .util import now_ms

SCHEMA = """
CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS users(
  id INTEGER PRIMARY KEY AUTOINCREMENT, username TEXT NOT NULL UNIQUE COLLATE NOCASE,
  display_name TEXT NOT NULL, role TEXT NOT NULL CHECK(role IN ('OWNER','SELLER','WAREHOUSE')),
  password_hash TEXT NOT NULL, password_salt TEXT NOT NULL,
  is_active INTEGER NOT NULL DEFAULT 1, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS sessions(
  token_hash TEXT PRIMARY KEY, user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS products(
  id INTEGER PRIMARY KEY AUTOINCREMENT, code TEXT NOT NULL UNIQUE, name TEXT NOT NULL,
  description TEXT NOT NULL DEFAULT '', category TEXT NOT NULL DEFAULT 'General',
  cost_price_cents INTEGER NOT NULL DEFAULT 0, sale_price_cents INTEGER NOT NULL DEFAULT 0,
  stock REAL NOT NULL DEFAULT 0, min_stock REAL NOT NULL DEFAULT 0, image_name TEXT,
  is_active INTEGER NOT NULL DEFAULT 1, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
  rev INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS ix_products_rev ON products(rev);
CREATE TABLE IF NOT EXISTS payment_accounts(
  id INTEGER PRIMARY KEY AUTOINCREMENT, holder_name TEXT NOT NULL, bank_name TEXT NOT NULL,
  account_number TEXT NOT NULL, last_four TEXT NOT NULL, phone_number TEXT NOT NULL DEFAULT '',
  currency_code TEXT NOT NULL DEFAULT 'CUP', qr_image_name TEXT,
  supports_transfer INTEGER NOT NULL DEFAULT 1, supports_transfermovil INTEGER NOT NULL DEFAULT 1,
  is_active INTEGER NOT NULL DEFAULT 1, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS shifts(
  id INTEGER PRIMARY KEY AUTOINCREMENT, opened_at INTEGER NOT NULL, closed_at INTEGER,
  opened_by TEXT NOT NULL, closed_by TEXT, opening_cash_cents INTEGER NOT NULL DEFAULT 0,
  expected_cash_cents INTEGER, counted_cash_cents INTEGER, difference_cents INTEGER,
  notes TEXT NOT NULL DEFAULT '');
CREATE UNIQUE INDEX IF NOT EXISTS ux_one_open_shift ON shifts((closed_at IS NULL)) WHERE closed_at IS NULL;
CREATE TABLE IF NOT EXISTS sub_boxes(
  id INTEGER PRIMARY KEY AUTOINCREMENT, shift_id INTEGER NOT NULL REFERENCES shifts(id),
  user_id INTEGER NOT NULL REFERENCES users(id), opened_at INTEGER NOT NULL, closed_at INTEGER,
  opening_cash_cents INTEGER NOT NULL DEFAULT 0, expected_cash_cents INTEGER,
  counted_cash_cents INTEGER, difference_cents INTEGER, notes TEXT NOT NULL DEFAULT '');
CREATE UNIQUE INDEX IF NOT EXISTS ux_one_open_box ON sub_boxes(shift_id, user_id) WHERE closed_at IS NULL;
CREATE TABLE IF NOT EXISTS sales(
  id INTEGER PRIMARY KEY AUTOINCREMENT, receipt_number TEXT NOT NULL, client_operation_id TEXT NOT NULL UNIQUE,
  customer_name TEXT NOT NULL DEFAULT '', subtotal_cents INTEGER NOT NULL, discount_cents INTEGER NOT NULL,
  total_cents INTEGER NOT NULL, total_cost_cents INTEGER NOT NULL, payment_method TEXT NOT NULL,
  payment_account_id INTEGER, payment_account_label TEXT NOT NULL DEFAULT '',
  amount_paid_cents INTEGER NOT NULL, change_cents INTEGER NOT NULL, notes TEXT NOT NULL DEFAULT '',
  performed_by TEXT NOT NULL, timestamp INTEGER NOT NULL, shift_id INTEGER, sub_box_id INTEGER,
  returned_cents INTEGER NOT NULL DEFAULT 0, returned_cost_cents INTEGER NOT NULL DEFAULT 0,
  return_notes TEXT NOT NULL DEFAULT '');
CREATE INDEX IF NOT EXISTS ix_sales_time ON sales(timestamp);
CREATE TABLE IF NOT EXISTS sale_items(
  id INTEGER PRIMARY KEY AUTOINCREMENT, sale_id INTEGER NOT NULL REFERENCES sales(id) ON DELETE CASCADE,
  product_id INTEGER NOT NULL, product_code TEXT NOT NULL, product_name TEXT NOT NULL,
  quantity REAL NOT NULL, unit_price_cents INTEGER NOT NULL, unit_cost_cents INTEGER NOT NULL,
  line_total_cents INTEGER NOT NULL, line_cost_cents INTEGER NOT NULL, returned_quantity REAL NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS ix_sale_items_sale ON sale_items(sale_id);
CREATE TABLE IF NOT EXISTS purchases(
  id INTEGER PRIMARY KEY AUTOINCREMENT, invoice_number TEXT NOT NULL, client_operation_id TEXT NOT NULL UNIQUE,
  supplier_name TEXT NOT NULL, total_cents INTEGER NOT NULL, payment_method TEXT NOT NULL,
  is_paid INTEGER NOT NULL DEFAULT 1, notes TEXT NOT NULL DEFAULT '', performed_by TEXT NOT NULL,
  purchase_date INTEGER NOT NULL, created_at INTEGER NOT NULL, shift_id INTEGER);
CREATE TABLE IF NOT EXISTS purchase_items(
  id INTEGER PRIMARY KEY AUTOINCREMENT, purchase_id INTEGER NOT NULL REFERENCES purchases(id) ON DELETE CASCADE,
  product_id INTEGER NOT NULL, product_code TEXT NOT NULL, product_name TEXT NOT NULL,
  quantity REAL NOT NULL, unit_cost_cents INTEGER NOT NULL, line_total_cents INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS expenses(
  id INTEGER PRIMARY KEY AUTOINCREMENT, client_operation_id TEXT NOT NULL UNIQUE, category TEXT NOT NULL,
  concept TEXT NOT NULL, amount_cents INTEGER NOT NULL, payment_method TEXT NOT NULL,
  notes TEXT NOT NULL DEFAULT '', performed_by TEXT NOT NULL, expense_date INTEGER NOT NULL,
  created_at INTEGER NOT NULL, shift_id INTEGER, sub_box_id INTEGER);
CREATE TABLE IF NOT EXISTS cash_movements(
  id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT NOT NULL, amount_cents INTEGER NOT NULL,
  is_income INTEGER NOT NULL, payment_channel TEXT NOT NULL, description TEXT NOT NULL,
  reference_type TEXT, reference_id INTEGER, performed_by TEXT NOT NULL, timestamp INTEGER NOT NULL,
  shift_id INTEGER, sub_box_id INTEGER);
CREATE INDEX IF NOT EXISTS ix_cash_shift ON cash_movements(shift_id, sub_box_id);
CREATE TABLE IF NOT EXISTS inventory_movements(
  id INTEGER PRIMARY KEY AUTOINCREMENT, product_id INTEGER NOT NULL, product_code TEXT NOT NULL,
  product_name TEXT NOT NULL, type TEXT NOT NULL, quantity_delta REAL NOT NULL,
  previous_stock REAL NOT NULL, new_stock REAL NOT NULL, unit_cost_cents INTEGER NOT NULL,
  reason TEXT NOT NULL, reference_type TEXT, reference_id INTEGER, performed_by TEXT NOT NULL,
  timestamp INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS ix_inv_product ON inventory_movements(product_id);
CREATE TABLE IF NOT EXISTS operations(
  client_operation_id TEXT PRIMARY KEY, op_type TEXT NOT NULL, user_id INTEGER NOT NULL,
  request_hash TEXT NOT NULL, response_json TEXT NOT NULL, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS consumed_license_tokens(
  token_hash TEXT PRIMARY KEY, license_id TEXT NOT NULL UNIQUE, activated_at INTEGER NOT NULL);
-- Datos de la versión clásica que el servidor aún no gestiona (auditorías, denominaciones...).
CREATE TABLE IF NOT EXISTS legacy_records(
  id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, payload_json TEXT NOT NULL);
"""


class Database:
    def __init__(self, data_dir: Path | str):
        self.data_dir = Path(data_dir)
        self.media_dir = self.data_dir / "media"
        self.media_dir.mkdir(parents=True, exist_ok=True)
        self.path = self.data_dir / "nexo_pro.db"
        conn = self._connect()
        try:
            conn.execute("PRAGMA journal_mode=WAL")
            conn.executescript(SCHEMA)
            for key, value in (("server_id", str(uuid.uuid4())), ("trial_started_at", str(now_ms())),
                               ("revision", "0"), ("max_seen_ms", "0")):
                conn.execute("INSERT OR IGNORE INTO meta VALUES(?,?)", (key, value))
        finally:
            conn.close()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(self.path, timeout=15, isolation_level=None)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA foreign_keys=ON")
        conn.execute("PRAGMA synchronous=FULL")
        return conn

    @contextmanager
    def read(self):
        conn = self._connect()
        try:
            conn.execute("BEGIN")
            yield conn
        finally:
            conn.close()  # cerrar descarta la transacción de lectura

    @contextmanager
    def write(self):
        conn = self._connect()
        try:
            conn.execute("BEGIN IMMEDIATE")
            try:
                yield conn
            except BaseException:
                conn.execute("ROLLBACK")
                raise
            conn.execute("COMMIT")
        finally:
            conn.close()


def get_meta(conn, key: str, default: str | None = None) -> str | None:
    row = conn.execute("SELECT value FROM meta WHERE key=?", (key,)).fetchone()
    return row[0] if row else default


def set_meta(conn, key: str, value) -> None:
    conn.execute("INSERT INTO meta VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                 (key, str(value)))


def next_revision(conn) -> int:
    rev = int(get_meta(conn, "revision", "0")) + 1
    set_meta(conn, "revision", rev)
    return rev
