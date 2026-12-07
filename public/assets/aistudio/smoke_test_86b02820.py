import sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
"""Prueba de humo local: migración, login, asignación y cierre de turno."""
import os,tempfile
root=tempfile.mkdtemp(prefix='nexo-test-')
os.environ['NEXO_DB_PATH']=root+'/db.sqlite'
os.environ['APPDATA']=root
os.environ['NEXO_ADMIN_PASSWORD']='AdminTest-12345'
from fastapi.testclient import TestClient
from app.api import app
with TestClient(app) as client:
    assert client.get('/health').status_code==200
    r=client.post('/auth/login',json={'username':'daniel','password':'AdminTest-12345'})
    assert r.status_code==200,r.text
    admin=r.json()['access_token']; H={'Authorization':'Bearer '+admin}
    assert len(client.get('/products?active=false&limit=1000',headers=H).json())==522
    r=client.post('/users',headers=H,json={'username':'vendedor1','display_name':'Vendedor Uno','password':'Vendedor-123','role_code':'SELLER'})
    assert r.status_code==200,r.text
    seller_id=r.json()['id']
    legacy=client.get('/users',headers=H).json()
    diana=next(x for x in legacy if x['username']=='diana')
    assert client.put(f"/users/{diana['id']}/credentials",headers=H,json={'password':'DianaTest-123'}).status_code==200
    r=client.post('/inventory/assignments',headers=H,json={'seller_user_id':seller_id,'items':[{'product_id':1,'quantity':2}]})
    assert r.status_code==200,r.text
    assert client.get('/inventory/warehouse',headers=H).json()[0] is not None
    r=client.post('/auth/login',json={'username':'vendedor1','password':'Vendedor-123'})
    assert r.status_code==200,r.text
    sellerH={'Authorization':'Bearer '+r.json()['access_token']}
    regs=client.get('/cash/registers',headers=H).json(); rid=regs[0]['id']
    assert client.post(f'/cash/registers/{rid}/users/{seller_id}',headers=H).status_code==200
    r=client.post('/shifts/open',headers=sellerH,json={'register_id':rid,'opening_cash_cents':0})
    assert r.status_code==200,r.text
    sid=r.json()['shift_id']
    sale_payload={'client_operation_id':'test-sale-0001','items':[{'product_id':1,'quantity':1}],'payment_method':'Efectivo'}
    sale=client.post('/sales',headers=sellerH,json=sale_payload)
    assert sale.status_code==200,sale.text
    assert sale.json()['total_cents']>0
    duplicate=client.post('/sales',headers=sellerH,json=sale_payload)
    assert duplicate.status_code==200 and duplicate.json()['duplicate'] is True
    r=client.post(f'/shifts/{sid}/close',headers=sellerH,json={'counted_cash_cents':sale.json()['total_cents'],'physical_inventory':{'1':1}})
    assert r.status_code==200,r.text
    assert r.json()['inventory_remains_assigned'] is True
    assert r.json()['cash_register_balance_cents']==0
    global_result=client.post('/closings/global',headers=H,json={'counted_by_register':{str(rid):0},'treasury_counted_cents':sale.json()['total_cents']})
    assert global_result.status_code==200,global_result.text
    assert global_result.json()['difference_cents']==0,global_result.text
print('OK: migración, 522 productos, login, asignación, turno y cierre')
