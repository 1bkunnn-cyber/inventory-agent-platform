"""Procurement DAG checks against a disposable local demo only."""
import argparse
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import subprocess
import sys
import time
from urllib.parse import urlsplit
from uuid import uuid4, UUID
import requests

parser = argparse.ArgumentParser()
parser.add_argument('--base', default='http://127.0.0.1:25173/api')
parser.add_argument('--pause-replica', action='store_true')
parser.add_argument('--local-db', action='store_true')
args = parser.parse_args()
assert urlsplit(args.base).hostname in ('localhost', '127.0.0.1')
root = Path(__file__).resolve().parents[1]


def login(name):
    return requests.post(args.base+'/users/login', json=dict(username=name, password='Demo2026!'),
                         timeout=10).json()['data']['token']


manager, staff = login('manager'), login('staff')


def call(path, payload=None, token=manager, expected=200):
    r = requests.request('GET' if payload is None else 'POST', args.base+'/flow/'+path,
                         headers={'Authorization': 'Bearer '+token}, json=payload, timeout=30)
    assert r.status_code == expected, (r.status_code, path, r.text[:300])
    if expected == 200:
        return r.json()


tenant = str(int(call('tenants', dict(name='Team-'+uuid4().hex))['id']))
resource = call(tenant+'/resources', dict(name='耗材', kind='STOCK', total=4))
api = 'studio/'+tenant+'/teams'
body = dict(goal='采购耗材并核账', resourceId=resource['id'], quantity=10, unitPriceCents=100,
            budgetCents=600, requestKey=uuid4().hex)


def finish(uid):
    deadline = time.monotonic()+195
    while time.monotonic() < deadline:
        team = call(api+'/'+uid)
        if team['status'] != 'RUNNING':
            return team
        time.sleep(.4)
    raise AssertionError(team)


call(api, body, staff, 403)
call(api, dict(body, quantity=0), expected=400)
missing = finish(call(api, body)['id'])
assert missing['status'] == 'NEEDS_REVIEW' and 'draft' not in missing, missing
if all(n.get('result', {}).get('mode', 'offline') == 'offline' for n in missing['tasks']):
    assert missing['replans'] == 1 and missing['tasks'][-1]['id'] == 'review2'
call('studio/'+tenant+'/documents', dict(title='采购制度', restricted=False,
                                      body='采购制度要求提交采购申请，填写数量和预算并由主管审批。'))
assert call(api) == []
call(api+'/'+missing['id'], expected=404)
body['requestKey'] = uuid4().hex
with ThreadPoolExecutor(2) as pool:
    a, b = pool.map(lambda _: call(api, body), range(2))
assert a['id'] == b['id']
uid = str(UUID(a['id']))
path = api+'/'+uid
call(api, dict(body, quantity=9), expected=409)
team = finish(uid)
assert team['status'] == 'WAITING_CONFIRMATION' and team['draft']['quantity'] == 6, team
seen = set()
for node in team['tasks']:
    assert set(node['after']) <= seen and node['status'] == 'COMPLETED' and node['worker']
    seen.add(node['id'])
assert {'ledger', 'risk', 'review'} <= seen
assert any(m['type'] == 'EVIDENCE' and m['to'] == 'risk' for m in team['messages'])
call(tenant+'/members', dict(userId=2, role='MEMBER', org='总部'))
assert call(api, token=staff) == []
call(path, token=staff, expected=404)
call(path+'/confirm', {}, staff, 404)
over = finish(call(api, dict(body, requestKey=uuid4().hex, budgetCents=599))['id'])
assert over['status'] == 'NEEDS_REVIEW' and 'draft' not in over
call(api+'/'+over['id']+'/confirm', {}, expected=409)
cancel = api+'/'+call(api, dict(body, requestKey=uuid4().hex))['id']+'/cancel'
assert call(cancel, {})['status'] == call(cancel, {})['status'] == 'CANCELLED'
assert call(tenant+'/documents') == []

mysql = ['docker', 'compose', 'exec', '-T', 'db', 'sh', '-c',
         'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -BN --unbuffered -h127.0.0.1 -umms "$MYSQL_DATABASE"']


def sql(statement):
    if args.local_db:
        sys.path.insert(0, str(root/'demo'))
        from db import query
        return query(statement)
    return subprocess.run(mysql, cwd=root, check=True, input=statement.encode(), stdout=subprocess.PIPE,
                          timeout=20).stdout.decode().strip()


def seed(target, expired):
    # Copy the committed plan, replay independent experts, hold inventory for takeover.
    state = "'RUNNING'" if expired else "'READY'"
    sql(f"""
    START TRANSACTION;
    INSERT INTO fm_team(uid,tenant_id,actor,request_key,visibility,input_json,status,created_ms,deadline)
    SELECT '{target}',tenant_id,actor,'{uuid4().hex}',visibility,input_json,'RUNNING',created_ms,NOW(6)+INTERVAL 180 SECOND
    FROM fm_team WHERE uid='{uid}' AND tenant_id={tenant};
    INSERT INTO fm_team_task(team_id,node_id,position_no,node_json,status,epoch,owner_id,result_json)
    SELECT '{target}',node_id,position_no,node_json,
      CASE WHEN node_id='planner' THEN 'COMPLETED' WHEN node_id='inventory' THEN {state}
        WHEN node_id IN ('policy','inbound','consumption') THEN 'READY' ELSE 'BLOCKED' END,
      IF(node_id='planner' OR (node_id='inventory' AND {int(expired)}),1,0),
      IF(node_id='planner' OR (node_id='inventory' AND {int(expired)}),owner_id,NULL),
      IF(node_id='planner',result_json,NULL)
    FROM fm_team_task WHERE team_id='{uid}' AND node_id NOT LIKE '%2';
    COMMIT;
    """)


if args.local_db:
    target = str(uuid4())
    seed(target, True)
    taken = finish(target)
    assert taken['status'] == 'WAITING_CONFIRMATION'
    assert any(m['type'] == 'TAKEOVER' for m in taken['messages'])


if args.pause_replica:
    assert not args.local_db

    def docker(*argv):
        return subprocess.run(['docker', *argv], cwd=root, check=True, text=True,
                              stdout=subprocess.PIPE, timeout=15).stdout.strip()

    first, standby = docker('compose', '-f', 'compose.yaml', '-f', 'compose.nacos.yaml',
                            'ps', '--status', 'running', '-q', 'material').splitlines()
    target = str(uuid4())
    paused = set()
    try:
        docker('pause', standby)
        paused.add(standby)
        with subprocess.Popen(mysql, cwd=root, stdin=subprocess.PIPE, stdout=subprocess.PIPE) as lock:
            lock.stdin.write(b"LOCK TABLES flow_resource WRITE; SELECT 1;\n")
            lock.stdin.flush()
            assert lock.stdout.readline().strip() == b'1'
            seed(target, False)
            deadline = time.monotonic()+20
            while time.monotonic() < deadline:
                owner = sql(f"""SELECT owner_id FROM fm_team_task WHERE team_id='{target}'
                                AND node_id='inventory' AND epoch=1 AND status='RUNNING'""")
                if owner:
                    break
                time.sleep(.2)
            assert owner
            docker('pause', first)
            paused.add(first)
            lock.communicate(b"UNLOCK TABLES;\n", timeout=10)
        docker('unpause', standby)
        paused.remove(standby)
        deadline = time.monotonic()+110
        while time.monotonic() < deadline:
            if sql(f"SELECT status FROM fm_team WHERE uid='{target}'") == 'WAITING_CONFIRMATION':
                break
            time.sleep(1)
        else:
            raise AssertionError('Standby missed team takeover')
        snapshot = f"""SELECT node_id,epoch,owner_id,status,HEX(result_json) FROM fm_team_task
                        WHERE team_id='{target}' ORDER BY position_no;
                        SELECT seq,kind FROM fm_team_message WHERE team_id='{target}' ORDER BY seq;"""
        before = sql(snapshot)
        assert 'TAKEOVER' in before
    finally:
        for replica in paused:
            docker('unpause', replica)
    time.sleep(5)
    assert sql(snapshot) == before
    assert sql(f"""SELECT COUNT(*) FROM fm_team_task WHERE team_id='{target}' AND node_id='inventory'
                   AND epoch=2 AND owner_id<>'{owner}' AND status='COMPLETED'""") == '1'
    print('Standby took inventory lease and fenced paused expert')

stale = finish(call(api, dict(body, requestKey=uuid4().hex))['id'])
assert stale['status'] == 'WAITING_CONFIRMATION'
with ThreadPoolExecutor(2) as pool:
    first, replay = pool.map(lambda _: call(path+'/confirm', {}), range(2))
assert first['orderId'] == replay['orderId'] and first['status'] == 'CONFIRMED'
call(api+'/'+stale['id']+'/confirm', {}, expected=409)
assert len(call(tenant+'/documents')) == 1
print('Team DAG, replanning, visibility, budget, cancellation and atomic confirmation passed')

# Read-only teams share the scheduler but may never turn into purchase orders.
for scenario, goal, fields, required_tools in [
    ('DISCOVERY', '核查库存、领用和工单积压', {'resourceId': resource['id']}, {'inventory', 'consumption', 'backlog'}),
    ('INVENTORY_AUDIT', '核对库存和流水', {'resourceId': resource['id']}, {'inventory', 'audit'}),
    ('TICKET_REVIEW', '核查工单积压', {}, {'tickets', 'backlog'}),
]:
    payload = dict(fields, scenario=scenario, goal=goal, requestKey=uuid4().hex)
    item = finish(call(api, payload)['id'])
    assert item['scenario'] == scenario and item['status'] in ('COMPLETED', 'NEEDS_REVIEW'), item
    assert required_tools <= {task['tool'] for task in item['tasks']}, item
    assert 'draft' not in item and 'orderId' not in item
    assert call(api, payload)['id'] == item['id']
    call(api+'/'+item['id']+'/confirm', {}, expected=409)
assert len(call(tenant+'/documents')) == 1
print('Read-only audit and ticket DAG isolation passed')
