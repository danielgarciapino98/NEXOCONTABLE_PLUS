import sqlite3, json, secrets, hashlib, base64, os
from contextlib import contextmanager
from pathlib import Path
from .config import DB_PATH, app_root, data_root

SCHEMA = r'''
CREATE TABLE IF NOT EXISTS server_roles(
 id INTEGER PRIMARY KEY AUTOINCREMENT, code TEXT NOT NULL UNIQUE, name TEXT NOT NULL,
 description TEXT NOT NULL DEFAULT '', is_system INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS server_permissions(
 code TEXT PRIMARY KEY, description TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS server_role_permissions(
 role_id INTEGER NOT NULL REFERENCES server_roles(id), permission_code TEXT NOT NULL REFERENCES server_permissions(code),
 PRIMARY KEY(role_id,permission_code));
CREATE TABLE IF NOT EXISTS server_users(
 id INTEGER PRIMARY KEY AUTOINCREMENT, username TEXT NOT NULL UNIQUE, display_name TEXT NOT NULL,
 role_id INTEGER NOT NULL REFERENCES server_roles(id), password_hash TEXT NOT NULL, password_salt TEXT NOT NULL,
 active INTEGER NOT NULL DEFAULT 1, legacy_user_id INTEGER, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS devices(
 id TEXT PRIMARY KEY, user_id INTEGER NOT NULL REFERENCES server_users(id), device_name TEXT NOT NULL,
 device_secret_hash TEXT NOT NULL, active INTEGER NOT NULL DEFAULT 1, last_seen_at INTEGER, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS auth_sessions(
 token_hash TEXT PRIMARY KEY, user_id INTEGER NOT NULL REFERENCES server_users(id), device_id TEXT,
 expires_at INTEGER NOT NULL, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS warehouses(
 id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE, is_default INTEGER NOT NULL DEFAULT 0,
 active INTEGER NOT NULL DEFAULT 1, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS warehouse_inventory(
 warehouse_id INTEGER NOT NULL REFERENCES warehouses(id), product_id INTEGER NOT NULL REFERENCES products(id),
 quantity REAL NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL, PRIMARY KEY(warehouse_id,product_id));
CREATE TABLE IF NOT EXISTS warehouse_movements(
 id INTEGER PRIMARY KEY AUTOINCREMENT, operation_id TEXT NOT NULL UNIQUE, warehouse_id INTEGER NOT NULL REFERENCES warehouses(id),
 product_id INTEGER NOT NULL REFERENCES products(id), quantity_delta REAL NOT NULL, movement_type TEXT NOT NULL,
 reason TEXT NOT NULL DEFAULT '', performed_by INTEGER NOT NULL REFERENCES server_users(id), created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS seller_inventory(
 user_id INTEGER NOT NULL REFERENCES server_users(id), product_id INTEGER NOT NULL REFERENCES products(id),
 quantity REAL NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL, PRIMARY KEY(user_id,product_id));
CREATE TABLE IF NOT EXISTS inventory_assignments(
 id INTEGER PRIMARY KEY AUTOINCREMENT, operation_id TEXT NOT NULL UNIQUE, warehouse_id INTEGER NOT NULL REFERENCES warehouses(id),
 seller_user_id INTEGER NOT NULL REFERENCES server_users(id), assigned_by INTEGER NOT NULL REFERENCES server_users(id),
 status TEXT NOT NULL DEFAULT 'POSTED', notes TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL, synced_at INTEGER);
CREATE TABLE IF NOT EXISTS inventory_assignment_items(
 id INTEGER PRIMARY KEY AUTOINCREMENT, assignment_id INTEGER NOT NULL REFERENCES inventory_assignments(id),
 product_id INTEGER NOT NULL REFERENCES products(id), quantity REAL NOT NULL CHECK(quantity>0));
CREATE TABLE IF NOT EXISTS cash_registers(
 id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE, location TEXT NOT NULL DEFAULT '',
 opening_float_cents INTEGER NOT NULL DEFAULT 0, current_balance_cents INTEGER NOT NULL DEFAULT 0,
 active INTEGER NOT NULL DEFAULT 1, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS cash_register_users(
 register_id INTEGER NOT NULL REFERENCES cash_registers(id), user_id INTEGER NOT NULL REFERENCES server_users(id),
 active INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(register_id,user_id));
CREATE TABLE IF NOT EXISTS shift_extensions(
 shift_id INTEGER PRIMARY KEY REFERENCES work_shifts(id), user_id INTEGER NOT NULL REFERENCES server_users(id),
 register_id INTEGER REFERENCES cash_registers(id), opening_inventory_json TEXT NOT NULL DEFAULT '{}',
 closing_inventory_json TEXT, cash_delivered_cents INTEGER NOT NULL DEFAULT 0, closing_status TEXT NOT NULL DEFAULT 'OPEN');
CREATE TABLE IF NOT EXISTS seller_inventory_movements(
 id INTEGER PRIMARY KEY AUTOINCREMENT, operation_id TEXT NOT NULL UNIQUE, user_id INTEGER NOT NULL REFERENCES server_users(id),
 product_id INTEGER NOT NULL REFERENCES products(id), quantity_delta REAL NOT NULL, movement_type TEXT NOT NULL,
 reference_type TEXT, reference_id INTEGER, performed_by INTEGER NOT NULL REFERENCES server_users(id), created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS cash_deliveries(
 id INTEGER PRIMARY KEY AUTOINCREMENT, shift_id INTEGER NOT NULL UNIQUE REFERENCES work_shifts(id), user_id INTEGER NOT NULL REFERENCES server_users(id),
 register_id INTEGER REFERENCES cash_registers(id), amount_cents INTEGER NOT NULL, created_at INTEGER NOT NULL, global_closing_id INTEGER);
CREATE TABLE IF NOT EXISTS global_closings(
 id INTEGER PRIMARY KEY AUTOINCREMENT, closing_date INTEGER NOT NULL, performed_by INTEGER NOT NULL REFERENCES server_users(id),
 total_cash_expected_cents INTEGER NOT NULL, total_cash_counted_cents INTEGER NOT NULL, difference_cents INTEGER NOT NULL,
 notes TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS global_closing_deliveries(
 closing_id INTEGER NOT NULL REFERENCES global_closings(id), delivery_id INTEGER NOT NULL REFERENCES cash_deliveries(id), amount_cents INTEGER NOT NULL, PRIMARY KEY(closing_id,delivery_id));
CREATE TABLE IF NOT EXISTS global_closing_registers(
 closing_id INTEGER NOT NULL REFERENCES global_closings(id), register_id INTEGER NOT NULL REFERENCES cash_registers(id),
 expected_cents INTEGER NOT NULL, counted_cents INTEGER NOT NULL, difference_cents INTEGER NOT NULL,
 PRIMARY KEY(closing_id,register_id));
CREATE TABLE IF NOT EXISTS sync_operations(
 operation_id TEXT PRIMARY KEY, device_id TEXT NOT NULL, user_id INTEGER NOT NULL REFERENCES server_users(id),
 operation_type TEXT NOT NULL, payload_json TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'RECEIVED',
 result_json TEXT, error TEXT, received_at INTEGER NOT NULL, processed_at INTEGER);
CREATE TABLE IF NOT EXISTS audit_log(
 id INTEGER PRIMARY KEY AUTOINCREMENT, actor_user_id INTEGER, device_id TEXT, action TEXT NOT NULL,
 entity_type TEXT NOT NULL, entity_id TEXT, details_json TEXT NOT NULL DEFAULT '{}', created_at INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS idx_sync_user_status ON sync_operations(user_id,status);
CREATE INDEX IF NOT EXISTS idx_seller_inventory_user ON seller_inventory(user_id);
CREATE INDEX IF NOT EXISTS idx_seller_movements_user_date ON seller_inventory_movements(user_id,created_at);
CREATE INDEX IF NOT EXISTS idx_audit_created ON audit_log(created_at);
'''
PERMISSIONS = {
 'users.manage':'Administrar usuarios y dispositivos','roles.manage':'Administrar roles y permisos',
 'catalog.read':'Consultar catálogo','catalog.write':'Crear y modificar productos',
 'warehouse.read':'Consultar almacén','warehouse.write':'Administrar existencias generales',
 'inventory.assign':'Asignar y recibir mercancía','sales.create':'Registrar ventas',
 'expenses.create':'Registrar gastos','expenses.approve':'Autorizar gastos',
 'cash.operate':'Operar cajas','cash.close':'Cerrar cajas','shifts.close.self':'Cerrar turno propio',
 'reports.read.own':'Consultar reportes propios','reports.read.all':'Consultar reportes globales',
 'sync.use':'Sincronizar dispositivo','business.admin':'Administración completa'}
ROLE_PERMS = {
 'OWNER': list(PERMISSIONS),
 'ADMIN': list(PERMISSIONS),
 'WAREHOUSE': ['catalog.read','warehouse.read','warehouse.write','inventory.assign','reports.read.all','sync.use'],
 'SELLER': ['catalog.read','warehouse.read','sales.create','expenses.create','cash.operate','shifts.close.self','reports.read.own','sync.use'],
 'CASHIER': ['catalog.read','cash.operate','cash.close','reports.read.own','sync.use']}

def connect():
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    c=sqlite3.connect(DB_PATH, timeout=30, isolation_level=None)
    c.row_factory=sqlite3.Row
    c.execute('PRAGMA foreign_keys=ON')
    c.execute('PRAGMA journal_mode=WAL')
    c.execute('PRAGMA busy_timeout=30000')
    return c
@contextmanager
def transaction():
    c=connect(); c.execute('BEGIN IMMEDIATE')
    try:
        yield c; c.commit()
    except Exception:
        c.rollback(); raise
    finally: c.close()
def now_ms():
    import time
    return int(time.time()*1000)
def hash_password(password: str, salt: bytes|None=None):
    salt=salt or secrets.token_bytes(16)
    digest=hashlib.pbkdf2_hmac('sha256',password.encode(),salt,310000)
    return base64.b64encode(digest).decode(),base64.b64encode(salt).decode()
def verify_password(password, encoded_hash, encoded_salt):
    try:
        salt=base64.b64decode(encoded_salt); expected=base64.b64decode(encoded_hash)
        actual=hashlib.pbkdf2_hmac('sha256',password.encode(),salt,310000)
        import hmac
        return hmac.compare_digest(actual,expected)
    except Exception: return False

def initialize():
    if not DB_PATH.exists():
        source=app_root()/'data'/'nexo_contable.db'
        if source.exists():
            import shutil; shutil.copy2(source,DB_PATH)
        else:
            raise RuntimeError(f'No existe base inicial: {source}')
    c=connect()
    try:
        c.executescript(SCHEMA)
        now=now_ms()
        for code,desc in PERMISSIONS.items(): c.execute('INSERT OR IGNORE INTO server_permissions(code,description) VALUES(?,?)',(code,desc))
        for code,name in [('OWNER','Dueño'),('ADMIN','Administrador'),('WAREHOUSE','Almacenero'),('SELLER','Vendedor'),('CASHIER','Cajero')]:
            c.execute('INSERT OR IGNORE INTO server_roles(code,name,is_system,created_at) VALUES(?,?,1,?)',(code,name,now))
        for role,perms in ROLE_PERMS.items():
            rid=c.execute('SELECT id FROM server_roles WHERE code=?',(role,)).fetchone()['id']
            for perm in perms: c.execute('INSERT OR IGNORE INTO server_role_permissions(role_id,permission_code) VALUES(?,?)',(rid,perm))
        # Migración inicial: el stock legado de products se interpreta como almacén general.
        c.execute("INSERT OR IGNORE INTO warehouses(name,is_default,created_at) VALUES('Almacén general',1,?)",(now,))
        wid=c.execute("SELECT id FROM warehouses WHERE is_default=1").fetchone()['id']
        c.execute('INSERT OR IGNORE INTO warehouse_inventory(warehouse_id,product_id,quantity,updated_at) SELECT ?,id,stock,? FROM products',(wid,now))
        # Mantener roles y cuentas Room originales sin alterar sus hashes ni credenciales.
        # Las credenciales del servidor se inicializan aparte para no adivinar el algoritmo Android.
        legacy=list(c.execute('SELECT id,username,displayName,role,isActive FROM user_accounts'))
        for u in legacy:
            role='ADMIN' if u['role']=='ADMIN' else 'SELLER'
            rid=c.execute('SELECT id FROM server_roles WHERE code=?',(role,)).fetchone()['id']
            existing=c.execute('SELECT id FROM server_users WHERE username=?',(u['username'],)).fetchone()
            if not existing:
                tmp=secrets.token_urlsafe(32); ph,ps=hash_password(tmp)
                c.execute('INSERT INTO server_users(username,display_name,role_id,password_hash,password_salt,active,legacy_user_id,created_at) VALUES(?,?,?,?,?,?,?,?)',
                    (u['username'],u['displayName'],rid,ph,ps,0,u['id'],now))
        # Generate first access credential once; only initial ADMIN becomes active.
        admins=list(c.execute("SELECT id,username FROM server_users WHERE legacy_user_id IS NOT NULL AND username=(SELECT username FROM user_accounts WHERE role='ADMIN' ORDER BY id LIMIT 1)"))
        if admins and not c.execute('SELECT 1 FROM server_users WHERE active=1 LIMIT 1').fetchone():
            user=admins[0]; password=os.environ.get('NEXO_ADMIN_PASSWORD') or secrets.token_urlsafe(12)
            ph,ps=hash_password(password)
            c.execute('UPDATE server_users SET password_hash=?,password_salt=?,active=1 WHERE id=?',(ph,ps,user['id']))
            first=data_root()/'PRIMER_ACCESO.txt'
            if not first.exists(): first.write_text(f'Nexo Contable Pro Server\nUsuario: {user["username"]}\nContraseña temporal: {password}\n\nCambia esta contraseña después del primer acceso.\n',encoding='utf-8')
        # Migrar roles legacy a las nuevas extensiones sin cambiar turnos históricos.
        c.execute("INSERT OR IGNORE INTO cash_registers(name,location,opening_float_cents,current_balance_cents,created_at) VALUES('Caja principal','',0,0,?)",(now,))
        reg=c.execute("SELECT id FROM cash_registers WHERE name='Caja principal'").fetchone()['id']
        for u in c.execute('SELECT id,legacy_user_id FROM server_users WHERE legacy_user_id IS NOT NULL'):
            legacy_row=c.execute('SELECT username FROM user_accounts WHERE id=?',(u['legacy_user_id'],)).fetchone()
            if legacy_row:
                c.execute('INSERT OR IGNORE INTO cash_register_users(register_id,user_id) VALUES(?,?)',(reg,u['id']))
        c.commit()
    finally: c.close()
