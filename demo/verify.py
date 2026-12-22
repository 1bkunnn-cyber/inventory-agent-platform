"""End-to-end checks against the isolated demo only. Creates one new batch per run."""
from concurrent.futures import ThreadPoolExecutor
from collections import Counter
from threading import Barrier
from time import perf_counter
from uuid import uuid4
import requests
import os
os.environ['MMS_VERIFY']='1'
from db import query

API='http://127.0.0.1:19999/api/'
def call(token,method,path,body=None,*,reject=False):
    response=requests.request(method,API+path,json=body,timeout=25,
                              headers={'Authorization':'Bearer '+token} if token else {})
    if reject:
        assert response.status_code in (400,401,403,409), (path,response.status_code)
        return response.status_code
    if not response.ok:
        raise RuntimeError((path,response.status_code,response.text[:180]))
    return response.json()['data']

def login(name):
    return call('', 'POST','users/login',dict(username=name,password='Demo2026!'))['token']

def race(ids):
    gate=Barrier(len(ids))
    def submit(order):
        gate.wait()
        response=requests.put(API+'material-applications/review',headers={'Authorization':'Bearer '+manager},
              json=dict(id=order,status='通过',reviewComments='并发验收'),timeout=40)
        if response.status_code not in (200,400,409):
            raise RuntimeError((response.status_code,response.text[:150]))
        return response.status_code
    start=perf_counter()
    with ThreadPoolExecutor(len(ids)) as pool:
        results=Counter(pool.map(submit,ids))
    print('HTTP',dict(results),'elapsed',round(perf_counter()-start,3),'s')
    return results

if __name__=='__main__':
    manager,staff=login('manager'),login('staff')
    batch='CHECK-'+uuid4().hex[:8]
    query(f"""INSERT INTO materials(material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES ('{batch}','验收批次 {batch}',20,'AVAILABLE',1,1,NOW());
    INSERT INTO opening_balance SELECT id,quantity FROM materials WHERE material_number='{batch}';""")
    mid=int(query(f"SELECT id FROM materials WHERE material_number='{batch}'"))
    # Refuse to write to a showcase server or a different local deployment.
    assert call(manager,'GET',f'materials/{mid}')['materialNumber']==batch
    def apply(q):
        return call(staff,'POST','material-applications',dict(materialId=mid,quantity=q,applyReason=batch,urgency='普通'))['id']
    def check(expected,entries):
        actual=query(f"SELECT actual,expected FROM stock_reconciliation WHERE id={mid}")
        assert actual==f'{expected}\t{expected}',actual
        for table in ['stock_outs','stock_movement']:
            count=int(query(f'SELECT COUNT(*) FROM {table} WHERE material_id={mid}'))
            assert count==entries,(table,count)
        print(batch,'balance',expected,'orders = movements =',entries)
    print('no session',call('','GET','materials',reject=True))
    print('invalid quantity',call(staff,'POST','material-applications',dict(materialId=mid,quantity=-1),reject=True))
    order=apply(6)
    print('staff review',call(staff,'PUT','material-applications/review',dict(id=order,status='通过'),reject=True))
    check(20,0)
    assert race([order]*20)[200]==20
    check(14,1)
    result=race([apply(2) for _ in range(10)])
    assert result[200]==7,result
    check(0,8)
    rows=call(manager,'GET','materials/reconciliation')
    assert all(row['actual']==row['expected'] for row in rows)
    assert len(call(manager,'GET',f'materials/ledger?materialId={mid}'))==8
    assert call(staff,'GET','materials/ledger',reject=True)==403
    print('PASS')
