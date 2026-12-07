from fastapi import FastAPI, Depends, HTTPException, Header
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field
from typing import Optional, Any
import secrets, hashlib, time, json, uuid
from .db import connect, transaction, initialize, now_ms, hash_password, verify_password

app=FastAPI(title='Nexo Contable Pro Server API',version='0.1.0',description='API central para Nexo Contable Pro. Documentación interactiva en /docs')
app.add_middleware(CORSMiddleware,allow_origins=['*'],allow_credentials=False,allow_methods=['*'],allow_headers=['*'])
@app.on_event('startup')
def startup(): initialize()

def fail(status,detail): raise HTTPException(status_code=status,detail=detail)
def current_user(authorization: str|None=Header(default=None)):
    if not authorization or not authorization.startswith('Bearer '): fail(401,'Falta token Bearer')
    token=authorization[7:].strip(); th=hashlib.sha256(token.encode()).hexdigest(); now=now_ms()
    c=connect()
    try:
        row=c.execute('''SELECT u.id,u.username,u.display_name,u.active,r.code role FROM auth_sessions s JOIN server_users u ON u.id=s.user_id JOIN server_roles r ON r.id=u.role_id WHERE s.token_hash=? AND s.expires_at>?''',(th,now)).fetchone()
        if not row or not row['active']: fail(401,'Sesión inválida o vencida')
        perms=[x['permission_code'] for x in c.execute('SELECT permission_code FROM server_role_permissions rp JOIN server_users u ON u.role_id=rp.role_id WHERE u.id=?',(row['id'],))]
        return {**dict(row),'permissions':perms}
    finally:c.close()
def need(permission):
    def dep(user=Depends(current_user)):
        if permission not in user['permissions'] and 'business.admin' not in user['permissions']: fail(403,'Permiso insuficiente: '+permission)
        return user
    return dep
class Login(BaseModel): username:str; password:str; device_name:str='Android'
class UserCreate(BaseModel): username:str; display_name:str; password:str=Field(min_length=8); role_code:str
class RoleCreate(BaseModel): code:str; name:str; description:str=''; permissions:list[str]=[]
class AssignmentItem(BaseModel): product_id:int; quantity:float=Field(gt=0)
class ProductCreate(BaseModel): code:str; name:str; description:str=''; category:str='General'; cost_price_cents:int=Field(ge=0); sale_price_cents:int=Field(ge=0); min_stock:float=0; initial_quantity:float=Field(default=0,ge=0)
class WarehouseReceipt(BaseModel): operation_id:str=Field(default_factory=lambda:str(uuid.uuid4())); items:list[AssignmentItem]; reason:str='Entrada de mercancía'
class AssignmentCreate(BaseModel): operation_id:str=Field(default_factory=lambda:str(uuid.uuid4())); seller_user_id:int; items:list[AssignmentItem]; notes:str=''
class ShiftOpen(BaseModel): register_id:int; opening_cash_cents:int=0; notes:str=''
class ShiftClose(BaseModel): counted_cash_cents:int=Field(ge=0); physical_inventory:dict[int,float]; notes:str=''; denomination_breakdown:dict[str,int]={}
class RegisterCreate(BaseModel): name:str; location:str=''; opening_float_cents:int=0
class GlobalClose(BaseModel): counted_by_register:dict[int,int]; treasury_counted_cents:int=Field(default=0,ge=0); notes:str=''
class SaleLine(BaseModel): product_id:int; quantity:float=Field(gt=0)
class SaleCreate(BaseModel): client_operation_id:str=Field(default_factory=lambda:str(uuid.uuid4())); customer_name:str=''; items:list[SaleLine]; payment_method:str='Efectivo'; amount_paid_cents:Optional[int]=None; discount_cents:int=0; notes:str=''; payment_account_id:Optional[int]=None
class ExpenseCreate(BaseModel): client_operation_id:str=Field(default_factory=lambda:str(uuid.uuid4())); category:str='Otros gastos'; concept:str; amount_cents:int=Field(gt=0); payment_method:str='Efectivo'; notes:str=''
class SyncItem(BaseModel): operation_id:str; operation_type:str; payload:dict[str,Any]
class SyncPush(BaseModel): device_id:str; operations:list[SyncItem]

@app.get('/health')
def health():
    c=connect()
    try:return {'status':'ok','service':'nexo-contable-pro-server','database':'ok','timestamp':now_ms(),'products':c.execute('select count(*) n from products').fetchone()['n']}
    finally:c.close()
@app.post('/auth/login')
def login(body:Login):
    c=connect()
    try:
        u=c.execute('SELECT * FROM server_users WHERE username=? AND active=1',(body.username,)).fetchone()
        if not u or not verify_password(body.password,u['password_hash'],u['password_salt']): fail(401,'Usuario o contraseña incorrectos')
        token=secrets.token_urlsafe(40); expires=now_ms()+24*3600*1000; th=hashlib.sha256(token.encode()).hexdigest()
        c.execute('INSERT INTO auth_sessions(token_hash,user_id,expires_at,created_at) VALUES(?,?,?,?)',(th,u['id'],expires,now_ms()))
        c.execute("INSERT INTO audit_log(actor_user_id,action,entity_type,entity_id,details_json,created_at) VALUES(?,?,?,?,?,?)",(u['id'],'LOGIN','SESSION',None,json.dumps({'device_name':body.device_name}),now_ms()))
        return {'access_token':token,'token_type':'bearer','expires_at':expires,'user':{'id':u['id'],'username':u['username'],'display_name':u['display_name']}}
    finally:c.close()
@app.get('/auth/me')
def me(u=Depends(current_user)): return u
@app.post('/auth/change-password')
def change_password(body:dict,u=Depends(current_user)):
    old=body.get('current_password',''); new=body.get('new_password','')
    if len(new)<8: fail(422,'La nueva contraseña debe tener al menos 8 caracteres')
    with transaction() as c:
        row=c.execute('SELECT * FROM server_users WHERE id=?',(u['id'],)).fetchone()
        if not verify_password(old,row['password_hash'],row['password_salt']): fail(400,'Contraseña actual incorrecta')
        ph,ps=hash_password(new); c.execute('UPDATE server_users SET password_hash=?,password_salt=? WHERE id=?',(ph,ps,u['id']))
        c.execute('DELETE FROM auth_sessions WHERE user_id=? AND token_hash<>?',(u['id'],hashlib.sha256(body.get('_current_token','').encode()).hexdigest()))
    return {'ok':True}
@app.get('/users')
def users(u=Depends(need('users.manage'))):
    c=connect()
    try:return [dict(x) for x in c.execute('SELECT u.id,u.username,u.display_name,r.code role,u.active,u.created_at FROM server_users u JOIN server_roles r ON r.id=u.role_id ORDER BY u.id')]
    finally:c.close()
@app.post('/users')
def create_user(b:UserCreate,u=Depends(need('users.manage'))):
    with transaction() as c:
        role=c.execute('SELECT id FROM server_roles WHERE code=?',(b.role_code.upper(),)).fetchone()
        if not role: fail(404,'Rol no encontrado')
        ph,ps=hash_password(b.password)
        try:
            cur=c.execute('INSERT INTO server_users(username,display_name,role_id,password_hash,password_salt,created_at) VALUES(?,?,?,?,?,?)',(b.username.lower(),b.display_name,role['id'],ph,ps,now_ms()))
        except Exception: fail(409,'El usuario ya existe')
        return {'id':cur.lastrowid,'username':b.username.lower(),'role':b.role_code.upper()}
@app.put('/users/{user_id}/credentials')
def reset_user_credentials(user_id:int,body:dict,u=Depends(need('users.manage'))):
    password=body.get('password','')
    if len(password)<8: fail(422,'La contraseña debe tener al menos 8 caracteres')
    with transaction() as c:
        row=c.execute('SELECT id FROM server_users WHERE id=?',(user_id,)).fetchone()
        if not row:fail(404,'Usuario no encontrado')
        ph,ps=hash_password(password); c.execute('UPDATE server_users SET password_hash=?,password_salt=?,active=1 WHERE id=?',(ph,ps,user_id))
        c.execute('DELETE FROM auth_sessions WHERE user_id=?',(user_id,))
    return {'ok':True,'active':True,'sessions_revoked':True}
@app.get('/roles')
def roles(u=Depends(need('roles.manage'))):
    c=connect()
    try:
        out=[]
        for r in c.execute('SELECT * FROM server_roles ORDER BY id'):
            perms=[x['permission_code'] for x in c.execute('SELECT permission_code FROM server_role_permissions WHERE role_id=?',(r['id'],))]
            out.append({**dict(r),'permissions':perms})
        return out
    finally:c.close()
@app.post('/roles')
def create_role(b:RoleCreate,u=Depends(need('roles.manage'))):
    with transaction() as c:
        unknown=[p for p in b.permissions if not c.execute('SELECT 1 FROM server_permissions WHERE code=?',(p,)).fetchone()]
        if unknown: fail(422,{'unknown_permissions':unknown})
        cur=c.execute('INSERT INTO server_roles(code,name,description,created_at) VALUES(?,?,?,?)',(b.code.upper(),b.name,b.description,now_ms()))
        for p in b.permissions:c.execute('INSERT INTO server_role_permissions(role_id,permission_code) VALUES(?,?)',(cur.lastrowid,p))
        return {'id':cur.lastrowid,'code':b.code.upper()}
@app.put('/roles/{role_id}/permissions')
def update_role_permissions(role_id:int,body:dict,u=Depends(need('roles.manage'))):
    permissions=body.get('permissions',[])
    with transaction() as c:
        if not c.execute('SELECT 1 FROM server_roles WHERE id=?',(role_id,)).fetchone():fail(404,'Rol no encontrado')
        unknown=[p for p in permissions if not c.execute('SELECT 1 FROM server_permissions WHERE code=?',(p,)).fetchone()]
        if unknown:fail(422,{'unknown_permissions':unknown})
        c.execute('DELETE FROM server_role_permissions WHERE role_id=?',(role_id,))
        for p in permissions:c.execute('INSERT INTO server_role_permissions(role_id,permission_code) VALUES(?,?)',(role_id,p))
    return {'role_id':role_id,'permissions':permissions}
@app.patch('/users/{user_id}/role')
def change_user_role(user_id:int,body:dict,u=Depends(need('users.manage'))):
    role_code=body.get('role_code','').upper()
    with transaction() as c:
        role=c.execute('SELECT id FROM server_roles WHERE code=?',(role_code,)).fetchone()
        if not role:fail(404,'Rol no encontrado')
        c.execute('UPDATE server_users SET role_id=? WHERE id=?',(role['id'],user_id))
        if c.total_changes==0:fail(404,'Usuario no encontrado')
    return {'user_id':user_id,'role_code':role_code}
@app.get('/permissions')
def permissions(u=Depends(need('roles.manage'))):
    c=connect()
    try:return [dict(x) for x in c.execute('SELECT * FROM server_permissions ORDER BY code')]
    finally:c.close()
@app.get('/products')
def products(active:bool=True,limit:int=500,offset:int=0,u=Depends(need('catalog.read'))):
    c=connect()
    try:
        return [dict(x) for x in c.execute('SELECT id,code,name,description,category,costPriceCents,salePriceCents,stock,minStock,isActive,updatedAt FROM products WHERE (?=0 OR isActive=1) ORDER BY name LIMIT ? OFFSET ?',(0 if not active else 1, min(max(limit,1),1000),max(offset,0)))]
    finally:c.close()
@app.post('/products')
def create_product(b:ProductCreate,u=Depends(need('catalog.write'))):
    with transaction() as c:
        now=now_ms()
        try:
            cur=c.execute('INSERT INTO products(code,name,description,category,costPriceCents,salePriceCents,stock,minStock,isActive,createdAt,updatedAt) VALUES(?,?,?,?,?,?,?,?,1,?,?)',(b.code,b.name,b.description,b.category,b.cost_price_cents,b.sale_price_cents,b.initial_quantity,b.min_stock,now,now))
        except Exception:fail(409,'El código de producto ya existe')
        wid=c.execute('SELECT id FROM warehouses WHERE is_default=1').fetchone()['id']
        c.execute('INSERT INTO warehouse_inventory(warehouse_id,product_id,quantity,updated_at) VALUES(?,?,?,?)',(wid,cur.lastrowid,b.initial_quantity,now))
        if b.initial_quantity:
            c.execute('INSERT INTO warehouse_movements(operation_id,warehouse_id,product_id,quantity_delta,movement_type,reason,performed_by,created_at) VALUES(?,?,?,?,?,?,?,?)',(str(uuid.uuid4()),wid,cur.lastrowid,b.initial_quantity,'INITIAL', 'Existencia inicial',u['id'],now))
        return {'product_id':cur.lastrowid,'stock_general':b.initial_quantity}
@app.post('/inventory/warehouse/receipts')
def warehouse_receipt(b:WarehouseReceipt,u=Depends(need('warehouse.write'))):
    if not b.items:fail(422,'La entrada debe incluir productos')
    with transaction() as c:
        if c.execute('SELECT 1 FROM warehouse_movements WHERE operation_id=? OR operation_id LIKE ? LIMIT 1',(b.operation_id,b.operation_id+':%')).fetchone():return {'operation_id':b.operation_id,'duplicate':True}
        wid=c.execute('SELECT id FROM warehouses WHERE is_default=1').fetchone()['id']; now=now_ms()
        for item in b.items:
            row=c.execute('SELECT quantity FROM warehouse_inventory WHERE warehouse_id=? AND product_id=?',(wid,item.product_id)).fetchone()
            if not row:fail(404,f'Producto {item.product_id} no encontrado')
            c.execute('UPDATE warehouse_inventory SET quantity=quantity+?,updated_at=? WHERE warehouse_id=? AND product_id=?',(item.quantity,now,wid,item.product_id))
            c.execute('UPDATE products SET stock=stock+?,updatedAt=? WHERE id=?',(item.quantity,now,item.product_id))
            c.execute('INSERT INTO warehouse_movements(operation_id,warehouse_id,product_id,quantity_delta,movement_type,reason,performed_by,created_at) VALUES(?,?,?,?,?,?,?,?)',(f'{b.operation_id}:{item.product_id}',wid,item.product_id,item.quantity,'RECEIPT',b.reason,u['id'],now))
        return {'operation_id':b.operation_id,'status':'POSTED','duplicate':False}
@app.get('/inventory/warehouse')
def warehouse_stock(u=Depends(need('warehouse.read'))):
    c=connect()
    try:return [dict(x) for x in c.execute('SELECT p.id product_id,p.code,p.name,w.name warehouse,wi.quantity FROM warehouse_inventory wi JOIN products p ON p.id=wi.product_id JOIN warehouses w ON w.id=wi.warehouse_id ORDER BY p.name')]
    finally:c.close()
@app.get('/inventory/mine')
def my_stock(u=Depends(need('catalog.read'))):
    c=connect()
    try:return [dict(x) for x in c.execute('SELECT p.id product_id,p.code,p.name,p.salePriceCents,COALESCE(si.quantity,0) quantity FROM products p LEFT JOIN seller_inventory si ON si.product_id=p.id AND si.user_id=? WHERE p.isActive=1 ORDER BY p.name',(u['id'],))]
    finally:c.close()
@app.post('/inventory/assignments')
def assign(b:AssignmentCreate,u=Depends(need('inventory.assign'))):
    if not b.items: fail(422,'La asignación debe incluir productos')
    with transaction() as c:
        old=c.execute('SELECT id FROM inventory_assignments WHERE operation_id=?',(b.operation_id,)).fetchone()
        if old:return {'id':old['id'],'duplicate':True}
        seller=c.execute('SELECT id FROM server_users WHERE id=? AND active=1',(b.seller_user_id,)).fetchone()
        if not seller: fail(404,'Vendedor no encontrado')
        wid=c.execute('SELECT id FROM warehouses WHERE is_default=1').fetchone()['id']; now=now_ms()
        cur=c.execute('INSERT INTO inventory_assignments(operation_id,warehouse_id,seller_user_id,assigned_by,notes,created_at) VALUES(?,?,?,?,?,?)',(b.operation_id,wid,b.seller_user_id,u['id'],b.notes,now)); aid=cur.lastrowid
        for item in b.items:
            row=c.execute('SELECT quantity FROM warehouse_inventory WHERE warehouse_id=? AND product_id=?',(wid,item.product_id)).fetchone()
            if not row or row['quantity']+1e-9<item.quantity: fail(409,f'Stock insuficiente para producto {item.product_id}')
            c.execute('UPDATE warehouse_inventory SET quantity=quantity-?,updated_at=? WHERE warehouse_id=? AND product_id=?',(item.quantity,now,wid,item.product_id))
            c.execute('UPDATE products SET stock=(SELECT quantity FROM warehouse_inventory WHERE warehouse_id=? AND product_id=?),updatedAt=? WHERE id=?',(wid,item.product_id,now,item.product_id))
            c.execute('INSERT INTO inventory_assignment_items(assignment_id,product_id,quantity) VALUES(?,?,?)',(aid,item.product_id,item.quantity))
            c.execute('INSERT INTO seller_inventory(user_id,product_id,quantity,updated_at) VALUES(?,?,?,?) ON CONFLICT(user_id,product_id) DO UPDATE SET quantity=quantity+excluded.quantity,updated_at=excluded.updated_at',(b.seller_user_id,item.product_id,item.quantity,now))
            c.execute('INSERT INTO seller_inventory_movements(operation_id,user_id,product_id,quantity_delta,movement_type,reference_type,reference_id,performed_by,created_at) VALUES(?,?,?,?,?,?,?,?,?)',(f'{b.operation_id}:{item.product_id}',b.seller_user_id,item.product_id,item.quantity,'ASSIGNMENT','ASSIGNMENT',aid,u['id'],now))
        c.execute('INSERT INTO audit_log(actor_user_id,action,entity_type,entity_id,details_json,created_at) VALUES(?,?,?,?,?,?)',(u['id'],'INVENTORY_ASSIGNMENT','ASSIGNMENT',str(aid),json.dumps(b.model_dump()),now))
        return {'id':aid,'operation_id':b.operation_id,'status':'POSTED'}
@app.get('/inventory/assignments')
def assignments(seller_user_id:Optional[int]=None,u=Depends(need('inventory.assign'))):
    c=connect()
    try:
        q='SELECT a.*,u.username seller,byu.username assigned_by_name FROM inventory_assignments a JOIN server_users u ON u.id=a.seller_user_id JOIN server_users byu ON byu.id=a.assigned_by'
        args=()
        if seller_user_id:q+=' WHERE a.seller_user_id=?';args=(seller_user_id,)
        return [dict(x) for x in c.execute(q+' ORDER BY a.id DESC LIMIT 200',args)]
    finally:c.close()
@app.post('/sales')
def create_sale(b:SaleCreate,u=Depends(need('sales.create'))):
    if not b.items: fail(422,'La venta debe incluir productos')
    with transaction() as c:
        prior=c.execute('SELECT id,receiptNumber,totalCents FROM sales WHERE clientOperationId=?',(b.client_operation_id,)).fetchone()
        if prior:return {'sale_id':prior['id'],'receipt_number':prior['receiptNumber'],'total_cents':prior['totalCents'],'duplicate':True}
        shift=c.execute('SELECT s.id,e.register_id FROM work_shifts s JOIN shift_extensions e ON e.shift_id=s.id WHERE s.username=? AND s.closedAt IS NULL ORDER BY s.id DESC LIMIT 1',(u['username'],)).fetchone()
        if not shift:fail(409,'Debes abrir un turno antes de vender')
        subtotal=0; cost_total=0; lines=[]
        for line in b.items:
            p=c.execute('SELECT id,code,name,costPriceCents,salePriceCents FROM products WHERE id=? AND isActive=1',(line.product_id,)).fetchone()
            stock=c.execute('SELECT quantity FROM seller_inventory WHERE user_id=? AND product_id=?',(u['id'],line.product_id)).fetchone()
            if not p:fail(404,f'Producto {line.product_id} no existe o está inactivo')
            if not stock or stock['quantity']+1e-9<line.quantity:fail(409,f'Stock insuficiente: {p["name"]}')
            line_total=round(line.quantity*p['salePriceCents']); line_cost=round(line.quantity*p['costPriceCents'])
            subtotal+=line_total; cost_total+=line_cost; lines.append((line,p,line_total,line_cost))
        if b.discount_cents<0 or b.discount_cents>subtotal:fail(422,'Descuento inválido')
        total=subtotal-b.discount_cents; paid=total if b.amount_paid_cents is None else b.amount_paid_cents
        if paid<total:fail(422,'El importe recibido no cubre el total')
        change=paid-total; cfg=c.execute('SELECT currencyCode,currencySymbol FROM business_config ORDER BY id LIMIT 1').fetchone(); now=now_ms()
        receipt='V-'+secrets.token_hex(4).upper(); cash_method=b.payment_method.strip().lower() in ('efectivo','cash')
        sql="INSERT INTO sales(receiptNumber,clientOperationId,customerName,currencyCode,currencySymbol,subtotalCents,discountCents,totalCents,totalCostCents,grossProfitCents,paymentMethod,paymentAccountId,paymentAccountLabel,amountPaidCents,changeCents,notes,performedBy,timestamp,shiftId,returnedCents,returnedCostCents,returnNotes) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
        cur=c.execute(sql,(receipt,b.client_operation_id,b.customer_name,cfg['currencyCode'],cfg['currencySymbol'],subtotal,b.discount_cents,total,cost_total,total-cost_total,b.payment_method,b.payment_account_id,'',paid,change,b.notes,u['username'],now,shift['id'],0,0,''))
        sale_id=cur.lastrowid
        for line,p,line_total,line_cost in lines:
            c.execute('INSERT INTO sale_items(saleId,productId,productCodeSnapshot,productNameSnapshot,quantity,unitPriceCents,unitCostCents,lineTotalCents,lineCostCents,returnedQuantity) VALUES(?,?,?,?,?,?,?,?,?,0)',(sale_id,p['id'],p['code'],p['name'],line.quantity,p['salePriceCents'],p['costPriceCents'],line_total,line_cost))
            c.execute('UPDATE seller_inventory SET quantity=quantity-?,updated_at=? WHERE user_id=? AND product_id=?',(line.quantity,now,u['id'],p['id']))
            c.execute('INSERT INTO seller_inventory_movements(operation_id,user_id,product_id,quantity_delta,movement_type,reference_type,reference_id,performed_by,created_at) VALUES(?,?,?,?,?,?,?,?,?)',(f'{b.client_operation_id}:{p["id"]}',u['id'],p['id'],-line.quantity,'SALE','SALE',sale_id,u['id'],now))
        if cash_method:
            c.execute('INSERT INTO cash_movements(type,amountCents,isIncome,paymentChannel,description,referenceType,referenceId,performedBy,timestamp,shiftId) VALUES(?,?,?,?,?,?,?,?,?,?)',('SALE_INCOME',total,1,b.payment_method,'Cobro venta '+receipt,'SALE',sale_id,u['username'],now,shift['id']))
            c.execute('UPDATE cash_registers SET current_balance_cents=current_balance_cents+? WHERE id=?',(total,shift['register_id']))
        c.execute('INSERT INTO audit_log(actor_user_id,action,entity_type,entity_id,details_json,created_at) VALUES(?,?,?,?,?,?)',(u['id'],'SALE_CREATED','SALE',str(sale_id),json.dumps({'client_operation_id':b.client_operation_id,'total_cents':total}),now))
        return {'sale_id':sale_id,'receipt_number':receipt,'subtotal_cents':subtotal,'discount_cents':b.discount_cents,'total_cents':total,'change_cents':change,'currency_code':cfg['currencyCode'],'duplicate':False}
@app.get('/sales')
def list_sales(limit:int=100,u=Depends(need('reports.read.own'))):
    c=connect()
    try:
        if 'reports.read.all' in u['permissions'] or 'business.admin' in u['permissions']: rows=c.execute('SELECT * FROM sales ORDER BY timestamp DESC LIMIT ?',(min(max(limit,1),500),))
        else: rows=c.execute('SELECT * FROM sales WHERE performedBy=? ORDER BY timestamp DESC LIMIT ?',(u['username'],min(max(limit,1),500)))
        return [dict(x) for x in rows]
    finally:c.close()
@app.post('/expenses')
def create_expense(b:ExpenseCreate,u=Depends(need('expenses.create'))):
    with transaction() as c:
        old=c.execute('SELECT id FROM expenses WHERE clientOperationId=?',(b.client_operation_id,)).fetchone()
        if old:return {'expense_id':old['id'],'duplicate':True}
        shift=c.execute('SELECT s.id,e.register_id FROM work_shifts s JOIN shift_extensions e ON e.shift_id=s.id WHERE s.username=? AND s.closedAt IS NULL ORDER BY s.id DESC LIMIT 1',(u['username'],)).fetchone()
        if not shift:fail(409,'Debes abrir un turno antes de registrar gastos')
        cash=b.payment_method.strip().lower() in ('efectivo','cash')
        if cash:
            register=c.execute('SELECT current_balance_cents FROM cash_registers WHERE id=?',(shift['register_id'],)).fetchone()
            if register and register['current_balance_cents']<b.amount_cents:fail(409,'Saldo de caja insuficiente para este gasto')
        now=now_ms(); cur=c.execute('INSERT INTO expenses(clientOperationId,category,concept,amountCents,paymentMethod,notes,performedBy,expenseDate,createdAt,shiftId) VALUES(?,?,?,?,?,?,?,?,?,?)',(b.client_operation_id,b.category,b.concept,b.amount_cents,b.payment_method,b.notes,u['username'],now,now,shift['id']))
        if cash:
            c.execute('INSERT INTO cash_movements(type,amountCents,isIncome,paymentChannel,description,referenceType,referenceId,performedBy,timestamp,shiftId) VALUES(?,?,?,?,?,?,?,?,?,?)',('EXPENSE',b.amount_cents,0,b.payment_method,b.concept,'EXPENSE',cur.lastrowid,u['username'],now,shift['id']))
            c.execute('UPDATE cash_registers SET current_balance_cents=current_balance_cents-? WHERE id=?',(b.amount_cents,shift['register_id']))
        c.execute('INSERT INTO audit_log(actor_user_id,action,entity_type,entity_id,details_json,created_at) VALUES(?,?,?,?,?,?)',(u['id'],'EXPENSE_CREATED','EXPENSE',str(cur.lastrowid),json.dumps({'client_operation_id':b.client_operation_id,'amount_cents':b.amount_cents}),now))
        return {'expense_id':cur.lastrowid,'duplicate':False}
@app.get('/cash/registers')
def registers(u=Depends(need('cash.operate'))):
    c=connect()
    try:return [dict(x) for x in c.execute('SELECT * FROM cash_registers WHERE active=1 ORDER BY id')]
    finally:c.close()
@app.post('/cash/registers')
def create_register(b:RegisterCreate,u=Depends(need('cash.close'))):
    with transaction() as c:
        cur=c.execute('INSERT INTO cash_registers(name,location,opening_float_cents,current_balance_cents,created_at) VALUES(?,?,?,?,?)',(b.name,b.location,b.opening_float_cents,b.opening_float_cents,now_ms()))
        return {'id':cur.lastrowid,'name':b.name}
@app.post('/cash/registers/{register_id}/users/{user_id}')
def add_register_user(register_id:int,user_id:int,u=Depends(need('cash.close'))):
    with transaction() as c:
        c.execute('INSERT INTO cash_register_users(register_id,user_id) VALUES(?,?) ON CONFLICT(register_id,user_id) DO UPDATE SET active=1',(register_id,user_id))
    return {'ok':True}
@app.post('/shifts/open')
def open_shift(b:ShiftOpen,u=Depends(need('cash.operate'))):
    with transaction() as c:
        if c.execute("SELECT 1 FROM work_shifts WHERE username=? AND closedAt IS NULL",(u['username'],)).fetchone(): fail(409,'El usuario ya tiene un turno abierto')
        allowed=c.execute('SELECT 1 FROM cash_register_users WHERE register_id=? AND user_id=? AND active=1',(b.register_id,u['id'])).fetchone()
        if not allowed: fail(403,'No está autorizado para esta caja')
        inv={str(x['product_id']):x['quantity'] for x in c.execute('SELECT product_id,quantity FROM seller_inventory WHERE user_id=?',(u['id'],))}
        cur=c.execute('INSERT INTO work_shifts(openedAt,username,openingCashCents,notes,summaryJson,denominationBreakdownJson) VALUES(?,?,?,?,?,?)',(now_ms(),u['username'],b.opening_cash_cents,b.notes,'{}','[]'))
        c.execute('INSERT INTO shift_extensions(shift_id,user_id,register_id,opening_inventory_json) VALUES(?,?,?,?)',(cur.lastrowid,u['id'],b.register_id,json.dumps(inv)))
        return {'shift_id':cur.lastrowid,'opening_inventory':inv,'register_id':b.register_id}
@app.post('/shifts/{shift_id}/close')
def close_shift(shift_id:int,b:ShiftClose,u=Depends(need('shifts.close.self'))):
    with transaction() as c:
        sh=c.execute('SELECT s.*,e.user_id,e.register_id,e.closing_status FROM work_shifts s JOIN shift_extensions e ON e.shift_id=s.id WHERE s.id=?',(shift_id,)).fetchone()
        if not sh:fail(404,'Turno no encontrado')
        if sh['user_id']!=u['id'] and 'business.admin' not in u['permissions']:fail(403,'No puedes cerrar este turno')
        if sh['closedAt'] is not None:fail(409,'El turno ya está cerrado')
        now=now_ms(); expected=sh['openingCashCents']
        for x in c.execute("SELECT amountPaidCents-changeCents amount FROM sales WHERE shiftId=? AND lower(paymentMethod) LIKE '%efectivo%'",(shift_id,)): expected+=x['amount']
        expected-=sum(x['amountCents'] for x in c.execute("SELECT amountCents FROM expenses WHERE shiftId=? AND lower(paymentMethod) LIKE '%efectivo%'",(shift_id,)))
        expected-=sum(x['amountCents'] for x in c.execute("SELECT amountCents FROM cash_movements WHERE shiftId=? AND isIncome=0 AND type NOT LIKE 'EXPENSE%'",(shift_id,)))
        opening=json.loads(c.execute('SELECT opening_inventory_json FROM shift_extensions WHERE shift_id=?',(shift_id,)).fetchone()['opening_inventory_json'])
        current={str(x['product_id']):x['quantity'] for x in c.execute('SELECT product_id,quantity FROM seller_inventory WHERE user_id=?',(sh['user_id'],))}
        # El conteo físico se guarda; no se fuerza un ajuste automático ni se borra el faltante.
        for pid,qty in b.physical_inventory.items():
            c.execute('INSERT INTO seller_inventory(user_id,product_id,quantity,updated_at) VALUES(?,?,?,?) ON CONFLICT(user_id,product_id) DO UPDATE SET quantity=excluded.quantity,updated_at=excluded.updated_at',(sh['user_id'],int(pid),qty,now))
        summary={'opening_inventory':opening,'expected_inventory_before_count':current,'physical_inventory':b.physical_inventory,'inventory_differences':{pid:float(b.physical_inventory.get(int(pid),b.physical_inventory.get(pid,0)))-float(qty) for pid,qty in current.items()},'cash_expected_cents':expected,'cash_counted_cents':b.counted_cash_cents,'cash_difference_cents':b.counted_cash_cents-expected,'cash_delivered_cents':b.counted_cash_cents,'cash_after_close_cents':0,'notes':b.notes}
        c.execute('UPDATE work_shifts SET closedAt=?,expectedCashCents=?,countedCashCents=?,differenceCents=?,summaryJson=?,denominationBreakdownJson=? WHERE id=?',(now,expected,b.counted_cash_cents,b.counted_cash_cents-expected,json.dumps(summary),json.dumps(b.denomination_breakdown),shift_id))
        c.execute('UPDATE shift_extensions SET closing_inventory_json=?,cash_delivered_cents=?,closing_status="CLOSED" WHERE shift_id=?',(json.dumps(b.physical_inventory),b.counted_cash_cents,shift_id))
        if sh['register_id']:
            c.execute('UPDATE cash_registers SET current_balance_cents=MAX(0,current_balance_cents-?) WHERE id=?',(b.counted_cash_cents,sh['register_id']))
        c.execute('INSERT INTO cash_deliveries(shift_id,user_id,register_id,amount_cents,created_at) VALUES(?,?,?,?,?)',(shift_id,sh['user_id'],sh['register_id'],b.counted_cash_cents,now))
        c.execute('INSERT INTO audit_log(actor_user_id,action,entity_type,entity_id,details_json,created_at) VALUES(?,?,?,?,?,?)',(u['id'],'SHIFT_CLOSED','SHIFT',str(shift_id),json.dumps(summary),now))
        return {'shift_id':shift_id,'summary':summary,'inventory_remains_assigned':True,'cash_register_balance_cents':0}
@app.post('/closings/global')
def global_close(b:GlobalClose,u=Depends(need('cash.close'))):
    with transaction() as c:
        regs=list(c.execute('SELECT id,current_balance_cents FROM cash_registers WHERE active=1'))
        deliveries=list(c.execute('SELECT id,amount_cents FROM cash_deliveries WHERE global_closing_id IS NULL'))
        pending=sum(x['amount_cents'] for x in deliveries)
        expected=sum(x['current_balance_cents'] for x in regs)+pending
        register_count=sum(b.counted_by_register.get(x['id'],0) for x in regs)
        counted=register_count+b.treasury_counted_cents
        cur=c.execute('INSERT INTO global_closings(closing_date,performed_by,total_cash_expected_cents,total_cash_counted_cents,difference_cents,notes,created_at) VALUES(?,?,?,?,?,?,?)',(now_ms(),u['id'],expected,counted,counted-expected,b.notes,now_ms()))
        for r in regs:
            cnt=b.counted_by_register.get(r['id'],0)
            c.execute('INSERT INTO global_closing_registers(closing_id,register_id,expected_cents,counted_cents,difference_cents) VALUES(?,?,?,?,?)',(cur.lastrowid,r['id'],r['current_balance_cents'],cnt,cnt-r['current_balance_cents']))
        for d in deliveries:
            c.execute('INSERT INTO global_closing_deliveries(closing_id,delivery_id,amount_cents) VALUES(?,?,?)',(cur.lastrowid,d['id'],d['amount_cents']))
            c.execute('UPDATE cash_deliveries SET global_closing_id=? WHERE id=?',(cur.lastrowid,d['id']))
        c.execute('UPDATE cash_registers SET current_balance_cents=0 WHERE active=1')
        return {'closing_id':cur.lastrowid,'registers_expected_cents':sum(x['current_balance_cents'] for x in regs),'seller_deliveries_expected_cents':pending,'expected_cents':expected,'counted_cents':counted,'difference_cents':counted-expected,'registers_reset_to_zero':True}
@app.post('/sync/push')
def sync_push(b:SyncPush,u=Depends(need('sync.use'))):
    results=[]
    with transaction() as c:
        if not c.execute('SELECT 1 FROM devices WHERE id=? AND user_id=? AND active=1',(b.device_id,u['id'])).fetchone():
            # Enrolment first time; device identity bound to authenticated account.
            c.execute('INSERT INTO devices(id,user_id,device_name,device_secret_hash,created_at) VALUES(?,?,?,?,?)',(b.device_id,u['id'],'Android device',hashlib.sha256(secrets.token_bytes(32)).hexdigest(),now_ms()))
        for op in b.operations:
            old=c.execute('SELECT status,result_json,error FROM sync_operations WHERE operation_id=?',(op.operation_id,)).fetchone()
            if old:
                results.append({'operation_id':op.operation_id,'status':old['status'],'result':json.loads(old['result_json']) if old['result_json'] else None,'duplicate':True}); continue
            c.execute('INSERT INTO sync_operations(operation_id,device_id,user_id,operation_type,payload_json,received_at) VALUES(?,?,?,?,?,?)',(op.operation_id,b.device_id,u['id'],op.operation_type,json.dumps(op.payload),now_ms()))
            # v0.1 recibe y conserva la cola con idempotencia; los procesadores comerciales
            # se habilitan por contrato de operación para no inventar campos de la APK.
            result={'accepted':True,'queued':True,'message':'Operación recibida; pendiente de procesador compatible'}
            c.execute("UPDATE sync_operations SET status='QUEUED',result_json=?,processed_at=? WHERE operation_id=?",(json.dumps(result),now_ms(),op.operation_id))
            results.append({'operation_id':op.operation_id,'status':'QUEUED','result':result,'duplicate':False})
        c.execute('UPDATE devices SET last_seen_at=? WHERE id=?',(now_ms(),b.device_id))
    return {'device_id':b.device_id,'results':results}
@app.get('/sync/pull')
def sync_pull(since:int=0,u=Depends(need('sync.use'))):
    c=connect()
    try:
        # Catálogo y saldo de inventario asignado; el cliente mantiene el cursor por updatedAt.
        prods=[dict(x) for x in c.execute('SELECT id,code,name,description,category,costPriceCents,salePriceCents,isActive,updatedAt FROM products WHERE updatedAt>? ORDER BY updatedAt',(since,))]
        stock=[dict(x) for x in c.execute('SELECT product_id,quantity,updated_at FROM seller_inventory WHERE user_id=? AND updated_at>? ORDER BY updated_at',(u['id'],since))]
        assignments=[]
        for a in c.execute('SELECT id,operation_id,status,notes,created_at FROM inventory_assignments WHERE seller_user_id=? AND created_at>? ORDER BY created_at',(u['id'],since)):
            item_rows=[dict(x) for x in c.execute('SELECT product_id,quantity FROM inventory_assignment_items WHERE assignment_id=?',(a['id'],))]
            assignments.append({**dict(a),'items':item_rows})
        return {'server_time':now_ms(),'products':prods,'seller_inventory':stock,'assignments':assignments}
    finally:c.close()
@app.get('/reports/overview')
def overview(u=Depends(need('reports.read.all'))):
    c=connect()
    try:
        return {'products':c.execute('SELECT count(*) n FROM products WHERE isActive=1').fetchone()['n'],'warehouse_units':c.execute('SELECT COALESCE(sum(quantity),0) n FROM warehouse_inventory').fetchone()['n'],'seller_units':c.execute('SELECT COALESCE(sum(quantity),0) n FROM seller_inventory').fetchone()['n'],'active_sellers':c.execute("SELECT count(*) n FROM server_users u JOIN server_roles r ON r.id=u.role_id WHERE u.active=1 AND r.code='SELLER'").fetchone()['n'],'open_shifts':c.execute('SELECT count(*) n FROM work_shifts WHERE closedAt IS NULL').fetchone()['n'],'active_registers':c.execute('SELECT count(*) n FROM cash_registers WHERE active=1').fetchone()['n']}
    finally:c.close()
@app.get('/')
def root(): return {'name':'Nexo Contable Pro Server','version':'0.1.0','docs':'/docs','health':'/health','api_base':'/'}
@app.get('/connect')
def connect_info(): return {'service':'Nexo Contable Pro Server','api_version':'0.1.0','login_endpoint':'/auth/login','docs':'/docs','requires_individual_login':True}

@app.get('/expenses')
def list_expenses(limit:int=100,u=Depends(need('reports.read.own'))):
    c=connect()
    try:
        if 'reports.read.all' in u['permissions'] or 'business.admin' in u['permissions']:
            rows=c.execute('SELECT * FROM expenses ORDER BY expenseDate DESC LIMIT ?',(min(max(limit,1),500),))
        else:
            rows=c.execute('SELECT * FROM expenses WHERE performedBy=? ORDER BY expenseDate DESC LIMIT ?',(u['username'],min(max(limit,1),500)))
        return [dict(x) for x in rows]
    finally:c.close()
