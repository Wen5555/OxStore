"""AG-007/008 self-test: real HTTP + fresh schema.sql on a disposable MySQL 8 server.

Requires the mysql client and a packaged backend/target/shop-0.1.0.jar. Creates only a new
oxstore_test_ag007_<random> database; never touches existing databases. Credentials come
from MYSQL_PWD, never command-line arguments or output. Keep the test database for inspection.
This is a developer check, not the independent AG-052/G2 acceptance.
"""
import argparse
import concurrent.futures as cf
import json
import os
from pathlib import Path
import secrets
import subprocess
import time
import urllib.request
import urllib.error
import uuid

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--mysql-client',default='mysql')
parser.add_argument('--host',default='127.0.0.1')
parser.add_argument('--port',type=int,default=3399)
parser.add_argument('--user',default='root')
parser.add_argument('--app-port',type=int,default=18117)
parser.add_argument('--output-dir',type=Path,required=True)
args=parser.parse_args()
root = Path(__file__).resolve().parent.parent
out = args.output_dir.resolve()
out.mkdir(parents=True,exist_ok=True)
database = 'oxstore_test_ag007_' + uuid.uuid4().hex[:10]
command = [args.mysql_client, '--no-defaults', '-h'+args.host, '-P'+str(args.port), '-u'+args.user, '--default-character-set=utf8mb4', '-N', '-B']
env = dict(os.environ)
def sql(statement, use=True):
    result = subprocess.run(command + ([database] if use else []), input=statement.encode('utf-8'), capture_output=True, env=env)
    if result.returncode:
        raise RuntimeError(result.stderr.decode('utf-8', errors='replace'))
    return result.stdout.decode('utf-8').strip()

sql('CREATE DATABASE ' + database + ' CHARACTER SET utf8mb4;', False)
sql((root/'backend/src/main/resources/db/schema.sql').read_text(encoding='utf-8'))
sql("""INSERT INTO category(id,name) VALUES(1,'test-parent');
INSERT INTO category(id,name,parent_id) VALUES(2,'test-child',1);
INSERT INTO product(id,name,description,price,stock,category2_id,status,published_at,requires_customization) VALUES
(1,'test-product','d',12.34,'999999999999999999999999999999',2,'ONLINE',NOW(6),0),
(2,'second-product','d',5.00,'2',2,'ONLINE',NOW(6),0),
(3,'custom-product','d',5.00,'2',2,'ONLINE',NOW(6),1);""")
merchant_key = secrets.token_hex(32)
env.update(DB_HOST=args.host, DB_PORT=str(args.port), DB_NAME=database, DB_USERNAME=args.user, DB_PASSWORD=env.get('MYSQL_PWD',''),
           JWT_SECRET=secrets.token_hex(32), ADMIN_INITIAL_PASSWORD='Cart-Smok3-' + secrets.token_hex(8),
           AGENT_MERCHANT_API_KEY=merchant_key, AGENT_MERCHANT_ID='smoke-merchant',
           PLATFORM_BASE_URL='https://shop.example.com', AGENT_RELEASE_STAGE='1')
log = (out/'ag007-008-mysql-app.log').open('wb')
app = subprocess.Popen(['java', '-jar', str(root/'backend/target/shop-0.1.0.jar'), '--server.port='+str(args.app_port)],
                       cwd=root, env=env, stdout=log, stderr=subprocess.STDOUT)
checks=[]
def check(name, value):
    assert value, name
    checks.append(name)
def request(method, path, data=None, key=None, public=False):
    headers={} if public else {'Authorization':'Bearer '+merchant_key,'API-Version':'2026-11-19'}
    if method=='POST' and not public: headers['Idempotency-Key']=key or str(uuid.uuid4())
    if data is not None: headers['Content-Type']='application/json'
    req=urllib.request.Request('http://127.0.0.1:'+str(args.app_port)+path, json.dumps(data).encode() if data is not None else None, headers, method=method)
    try: response=urllib.request.urlopen(req, timeout=40)
    except urllib.error.HTTPError as err: response=err
    raw=response.read()
    return response.status, json.loads(raw) if raw else None, dict(response.headers)
def lines(product=1, qty=2): return {'line_items':[{'id':str(product),'quantity':qty}]}
try:
    for _ in range(120):
        try:
            if request('GET','/api/categories/tree',public=True)[0]==200: break
        except (OSError, urllib.error.URLError): pass
        if app.poll() is not None: raise RuntimeError('App exited; inspect smoke app log')
        time.sleep(0.5)
    else: raise RuntimeError('App startup timeout')
    key=str(uuid.uuid4()); status,cart,_=request('POST','/carts',lines(),key)
    check('create 201 under production schema',status==201)
    cart_id=cart['id']; path='/carts/'+cart_id
    check('exact estimate and continuation URL',cart['totals'][1]['amount']==2468 and cart['continue_url']=='https://shop.example.com/cart/'+cart_id)
    replay=request('POST','/carts',lines(),key)
    check('create replay same snapshot',replay[0]==201 and replay[1]==cart and replay[2].get('Idempotent-Replayed')=='true')
    check('same key conflict',request('POST','/carts',lines(1,1),key)[0]==400)
    before=sql('SELECT COUNT(*) FROM agent_cart')
    check('custom product rejected without cart write',request('POST','/carts',lines(3,1))[0]==400 and sql('SELECT COUNT(*) FROM agent_cart')==before)
    bad={'line_items':[{'id':'1','quantity':1},{'id':'2','quantity':3}]}
    rejected=request('PUT',path,bad)
    check('invalid second line preserves original cart',rejected[0]==409 and rejected[1]['param']=='$.line_items[1].quantity' and request('GET',path)[1]==cart)
    sql('UPDATE product SET price=20.00 WHERE id=1')
    check('GET reads current price',request('GET',path)[1]['totals'][1]['amount']==4000)
    replaced=request('PUT',path,dict(lines(2,1),buyer={'phone':'13812345678','email':'private@example.com'}))
    check('full replacement succeeds with V13 triggers',replaced[0]==200 and len(replaced[1]['line_items'])==1 and replaced[1]['totals'][1]['amount']==500)
    public=request('GET','/api/cart-previews/'+cart_id,public=True)
    check('public preview contains no buyer',public[0]==200 and set(public[1]['data'])=={'id','line_items','totals','currency','expires_at'} and '13812345678' not in json.dumps(public[1]))
    check('PUT omission retains buyer',request('PUT',path,lines(2,1))[1]['buyer']==replaced[1]['buyer'])
    check('clear cart',request('PUT',path,{'line_items':[]})[1]['totals'][1]['amount']==0)
    request('PUT',path,lines(1,2)); sql('UPDATE product SET price=25.00 WHERE id=1')
    final=request('GET',path)[1]; cancel_key=str(uuid.uuid4())
    canceled=request('POST',path+'/cancel',key=cancel_key)
    check('cancel returns final live snapshot',canceled[0]==200 and canceled[1]==final and canceled[1]['totals'][1]['amount']==5000)
    check('cancel snapshot persisted before trigger freezes cart',sql("SELECT c.status,i.unit_price_cents FROM agent_cart c JOIN agent_cart_item i ON i.cart_id=c.id WHERE c.public_id='"+cart_id+"'")=='CANCELED\t2500')
    check('canceled cart inaccessible',request('GET',path)[0]==404 and request('PUT',path,lines())[0]==404 and request('POST',path+'/cancel')[0]==404)
    check('cancel idempotent replay',request('POST',path+'/cancel',key=cancel_key)[1]==final)
    check('canceled public preview unavailable',request('GET','/api/cart-previews/'+cart_id,public=True)[0]==404)
    expired=request('POST','/carts',lines())[1]['id']
    sql("UPDATE agent_cart SET expires_at=DATE_SUB(NOW(6),INTERVAL 1 SECOND) WHERE public_id='"+expired+"'")
    check('expired cart unavailable',request('GET','/carts/'+expired)[0]==404)
    huge=123456789012345678901234
    large=request('POST','/carts',lines(1,huge))
    check('arbitrary precision quantity and amounts',large[0]==201 and large[1]['totals'][1]['amount']==2500*huge)
    before=int(sql('SELECT COUNT(*) FROM agent_cart')); race_key=str(uuid.uuid4())
    with cf.ThreadPoolExecutor(max_workers=10) as pool:
        raced=list(pool.map(lambda _: request('POST','/carts',lines(2,1),race_key),range(10)))
    check('10 concurrent same-key creates all succeed',all(r[0]==201 for r in raced))
    check('10 concurrent creates leave one cart',int(sql('SELECT COUNT(*) FROM agent_cart'))==before+1 and len({r[1]['id'] for r in raced})==1)
    race_path='/carts/'+raced[0][1]['id']
    with cf.ThreadPoolExecutor(max_workers=6) as pool:
        updates=list(pool.map(lambda i: request('PUT',race_path,lines(1 if i%2==0 else 2,1)),range(6)))
    check('6 concurrent replacements keep complete single-line carts',all(r[0]==200 and len(r[1]['line_items'])==1 for r in updates))
    final_race=request('GET',race_path)[1]
    with cf.ThreadPoolExecutor(max_workers=6) as pool:
        cancellations=list(pool.map(lambda _: request('POST',race_path+'/cancel'),range(6)))
    check('6 concurrent cancels have exactly one winner',sum(r[0]==200 for r in cancellations)==1 and sum(r[0]==404 for r in cancellations)==5)
    check('cancel race returns consistent final snapshot',next(r[1] for r in cancellations if r[0]==200)==final_race)
    check('stock not deducted and no orders or payments',sql('SELECT stock FROM product WHERE id=1')=='999999999999999999999999999999' and sql('SELECT COUNT(*) FROM shop_order')=='0' and sql('SELECT COUNT(*) FROM payment_attempt')=='0')
    report={'database':database,'mysql':sql('SELECT VERSION()'),'passed':len(checks),'checks':checks}
    (out/'mysql-cart-checks.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps(report,ensure_ascii=False))
finally:
    # Some Windows Java launchers spawn another java.exe; stop our whole process tree to release the JAR.
    if os.name=='nt':
        subprocess.run(['taskkill','/PID',str(app.pid),'/T','/F'],capture_output=True)
    else:
        app.terminate()
    try: app.wait(timeout=15)
    except subprocess.TimeoutExpired: app.kill(); app.wait()
    log.close()
