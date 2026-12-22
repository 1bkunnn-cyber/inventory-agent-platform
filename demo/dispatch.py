"""Exercise a real fleet race on a newly seeded vehicle in -Verify only."""
from verify import login,call,query,API,ThreadPoolExecutor,Barrier
from pathlib import Path
import requests,uuid,time
manager=login('manager')
auth={'Authorization':'Bearer '+manager}
mark=uuid.uuid4().hex[:10]
query(f"INSERT INTO vehicles(vehicle_id,license_plate,brand,model,status,create_time) VALUES ('{mark}','{mark}','QA','test','可用',NOW())")
vehicle=int(query(f"SELECT id FROM vehicles WHERE vehicle_id='{mark}'"))
assert any(v['id']==vehicle and v['licensePlate']==mark for v in call(manager,'GET','vehicles'))
gate=Barrier(8)
def compete(i):
    gate.wait()
    return requests.post(API+'transportations',headers=auth,json=dict(vehicleId=vehicle,destination='qa-'+str(i)),timeout=15)
with ThreadPoolExecutor(8) as pool:
    responses=list(pool.map(compete,range(8)))
print('dispatch',sorted(x.status_code for x in responses),flush=True)
assert sorted(x.status_code for x in responses)==[200]+[400]*7
first=next(x.json()['data']['id'] for x in responses if x.ok)
query(f'UPDATE transportations SET expected_finish_time=NOW()-INTERVAL 2 MINUTE WHERE id={first}')
for _ in range(75):
    if query(f'SELECT completed+0 FROM transportations WHERE id={first}')=='1':break
    time.sleep(1)
else:raise AssertionError('scheduler did not release')
second=call(manager,'POST','transportations',dict(vehicleId=vehicle,destination='new'))['id']
call(manager,'DELETE',f'transportations/{first}')
assert query(f'SELECT current_transportation_id FROM vehicles WHERE id={vehicle}')==str(second)
print('expired owner released; deletion of old trip preserved current assignment',flush=True)
img=(Path(__file__).resolve().parents[1]/'docs/workspace.png').read_bytes()
res=requests.post(API+'file',files={'file':('example.png',img,'image/png')},headers=auth,timeout=10)
res.raise_for_status()
url=res.json()['data']['url']
assert url.startswith('/api/file/')
assert requests.get('http://127.0.0.1:19999'+url,timeout=5).content==img
print('PNG round trip passed')
