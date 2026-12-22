from verify import API,login,call,query,ThreadPoolExecutor,Barrier,uuid4,requests
from collections import Counter
import time
key=uuid4().hex
auth={'Idempotency-Key':key,'Authorization':'Bearer '+login('staff')}
marker=query("SELECT material_number FROM materials WHERE material_number LIKE 'CHECK-%' ORDER BY id DESC LIMIT 1")
assert marker and any(m['materialNumber']==marker for m in call(login('manager'),'GET','materials'))
body=dict(materialId=1,quantity=1,applyReason=key,urgency='普通')
gate=Barrier(20)
def post(i):
    gate.wait()
    return requests.post(API+'material-applications',json=body,headers=auth,timeout=20)
with ThreadPoolExecutor(20) as pool:
    rows=list(pool.map(post,range(20)))
print('submission status',Counter(r.status_code for r in rows))
assert all(r.ok for r in rows)
assert len({r.json()['data']['id'] for r in rows})==1
assert query(f"SELECT count(*) FROM material_applications WHERE apply_reason='{key}'")=='1'
assert requests.post(API+'material-applications',json=dict(body,quantity=2),headers=auth,timeout=10).status_code==409
print('one request, one application, different content rejected')
if __import__('os').getenv('CHECK_LIMIT')=='1':
    # Only run on the isolated local process launched with -MaterialQps 80.
    def read(i):
        r=requests.get(API+'materials/page?size=1',headers=auth,timeout=12)
        if r.status_code==429: assert r.json()['code']==429
        return r.status_code
    time.sleep(1.2)
    with ThreadPoolExecutor(12) as pool:
        codes=Counter(pool.map(read,range(200)))
    print('bounded read burst',codes)
    assert codes[429] and codes[200] and set(codes)=={429,200}
    time.sleep(2)
    assert read(0)==200
