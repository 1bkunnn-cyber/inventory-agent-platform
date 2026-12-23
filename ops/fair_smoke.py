"""Use only with an isolated synthetic demo. Seed a full queue and simultaneous ready tasks."""
import argparse
from pathlib import Path
import subprocess
import sys
import time
from urllib.parse import urlsplit
from uuid import UUID, uuid4
import requests

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--base', default='http://127.0.0.1:25173/api')
parser.add_argument('--local-db', action='store_true')
args = parser.parse_args()
assert urlsplit(args.base).hostname in ('localhost', '127.0.0.1')
root = Path(__file__).resolve().parents[1]


def sql(statement):
    if args.local_db:
        sys.path.insert(0, str(root / 'demo'))
        from db import query
        return query(statement)
    return subprocess.run(
        ['docker', 'compose', 'exec', '-T', 'db', 'sh', '-c',
         'MYSQL_PWD="$MYSQL_PASSWORD" mysql -BN -h127.0.0.1 -umms "$MYSQL_DATABASE"'],
        cwd=root, check=True, input=statement.encode(), stdout=subprocess.PIPE,
        timeout=20).stdout.decode().strip()


session = requests.Session()
session.trust_env = False
token = session.post(args.base+'/users/login', json=dict(username='manager', password='Demo2026!'),
                     timeout=10).json()['data']['token']
session.headers['Authorization'] = 'Bearer '+token


def call(path, body=None, status=200):
    r = session.request('GET' if body is None else 'POST', args.base+'/flow/'+path,
                        json=body, timeout=15)
    assert r.status_code == status, (path, r.status_code, r.text[:256])
    if status == 429:
        assert r.headers['Retry-After'] == '1' and r.json()['code'] == 'TEAM_QUEUE_FULL'
    if status == 200:
        return r.json()


def finish(path):
    end = time.monotonic()+60
    while time.monotonic() < end:
        state = call(path)['status']
        if state != 'RUNNING':
            assert state in ('NEEDS_REVIEW', 'COMPLETED'), state
            return
        time.sleep(.25)
    raise AssertionError(path)


a, b = [int(call('tenants', dict(name='Fair-'+uuid4().hex))['id']) for _ in range(2)]
api, other = [f'studio/{t}/teams' for t in (a, b)]
body = dict(goal='检查工单积压', scenario='TICKET_REVIEW', requestKey=uuid4().hex)
uid = str(UUID(call(api, body)['id']))
finish(api+'/'+uid)
limit = int(call(api+'/queue')['limit'])
assert 1 <= limit <= 1000
prefix = uuid4().hex
sql(f"""
INSERT INTO fm_team(uid,tenant_id,actor,request_key,visibility,input_json,status,created_ms,deadline)
WITH RECURSIVE slots(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM slots WHERE i<{limit})
SELECT UUID(),tenant_id,actor,CONCAT('{prefix}',i),visibility,input_json,'RUNNING',created_ms,
 NOW(6)+INTERVAL 180 SECOND FROM fm_team CROSS JOIN slots WHERE uid='{uid}';
""")
fresh = dict(body, requestKey=uuid4().hex)
try:
    assert call(api+'/queue')['running'] == limit
    call(api, fresh, 429)
    assert call(api, body)['id'] == uid
    call(api, dict(body, goal='changed'), 409)
    second = str(UUID(call(other, body)['id']))
    assert sql(f"SELECT COUNT(*) FROM fm_team WHERE tenant_id={a} AND request_key='{fresh['requestKey']}'") == '0'
finally:
    sql(f"UPDATE fm_team SET status='CANCELLED' WHERE tenant_id={a} AND request_key LIKE '{prefix}%'")
finish(other+'/'+second)
finish(api+'/'+call(api, fresh)['id'])

# Commit both backlogs together. A has earlier deadlines, so global EDF would give A every turn.
batch = ['START TRANSACTION;']
ids = []
for tenant, source, seconds in [(a, uid, 150), (b, second, 180)]:
    for _ in range(3):
        target = str(uuid4())
        ids.append("'"+target+"'")
        batch.append(f"""
        INSERT INTO fm_team(uid,tenant_id,actor,request_key,visibility,input_json,status,created_ms,deadline)
        SELECT '{target}',tenant_id,actor,'{uuid4().hex}',visibility,input_json,'RUNNING',created_ms,
          NOW(6)+INTERVAL {seconds} SECOND FROM fm_team WHERE uid='{source}' AND tenant_id={tenant};
        INSERT INTO fm_team_task(team_id,node_id,position_no,node_json,status)
        SELECT '{target}',node_id,position_no,node_json,'READY' FROM fm_team_task
          WHERE team_id='{source}' AND node_id='planner';
        """)
sql(''.join(batch)+'COMMIT;')
end = time.monotonic()+60
while time.monotonic() < end:
    turns = sql(f"""SELECT tenant_id FROM fm_team_message m JOIN fm_team t ON t.uid=m.team_id
                    WHERE m.team_id IN ({','.join(ids)}) AND m.kind='CLAIM'
                    ORDER BY m.seq LIMIT 6""").splitlines()
    if len(turns) == 6:
        break
    time.sleep(.25)
assert turns in ([str(a), str(b)]*3, [str(b), str(a)]*3), turns
print('Tenant cap, replay, conflict, recovery and alternating claims passed', turns)
