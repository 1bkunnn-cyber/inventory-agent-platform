"""Async DAG and seeded lease takeover. Use only on an isolated synthetic demo."""
import argparse
import json
from pathlib import Path
import subprocess
import sys
import time
from urllib.parse import urlsplit
from uuid import uuid4, UUID

import requests

parser = argparse.ArgumentParser()
parser.add_argument('--base', default='http://127.0.0.1:25173/api')
parser.add_argument('--local-db', action='store_true')
parser.add_argument('--pause-replica', action='store_true')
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
token = session.post(args.base + '/users/login', json=dict(username='manager', password='Demo2026!'),
                     timeout=10).json()['data']['token']
session.headers['Authorization'] = 'Bearer ' + token


def call(path, payload=None):
    r = session.request('GET' if payload is None else 'POST', args.base + '/flow/' + path,
                        json=payload, timeout=15)
    r.raise_for_status()
    return r.json()


tenant = int(call('tenants', dict(name='Worker-' + uuid4().hex))['id'])
api = f'studio/{tenant}/runs'


def finish(uid):
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        run = call(api + '/' + uid)
        if run['status'] not in ('QUEUED', 'RUNNING'):
            return run
        time.sleep(.25)
    raise AssertionError(run)


body = dict(requestKey=uuid4().hex, workflowId='analysis', message='analysis')
queued = call(api + '?async=true', body)
uid = str(UUID(queued['id']))
assert queued['status'] == 'QUEUED'
assert call(api + '?async=true', body)['id'] == uid
run = finish(uid)
assert run['status'] == 'COMPLETED' and run['worker'] and run['attempt'] == 1
assert [s['wave'] for s in run['steps']] == [1, 1, 1, 2]

# Missing policy evidence must block every downstream draft, including after replay.
investigate = dict(id="research",tool="investigate",after=[])
draft = dict(id="submit",tool="draft",after=["research"])
review_flow = call(f"studio/{tenant}/workflows",dict(name="Evidence gate",nodes=[investigate,draft]))
check = call(api+"?async=true",dict(requestKey=uuid4().hex,workflowId=review_flow["id"],message="核对报销制度"))
review = finish(check["id"])
assert review["status"] == "NEEDS_REVIEW" and "draft" not in review, review
assert review["investigation"]["trace"][-1]["agent"] == "reviewer"
assert len(review["steps"]) == 1 and review["steps"][0]["tool"] == "investigate"
assert call(f"{tenant}/documents")==[]

# Seed a separate abandoned job after one committed policy step.
other = str(uuid4())
dead = str(uuid4())
graph = [dict(id='policy', tool='policy', after=[]),
         dict(id='orders', tool='orders', after=['policy'])]
data = json.dumps(dict(body=body, nodes=graph)).encode().hex()
sql(f"""
START TRANSACTION;
INSERT INTO fm_execution
SELECT '{other}',tenant_id,actor,'{uuid4().hex}',fingerprint,
 JSON_SET(payload,'$.id','{other}','$.status','RUNNING','$.worker','{dead}',
 '$.steps',JSON_ARRAY(JSON_EXTRACT(payload,'$.steps[0]'))),created_ms
 FROM fm_execution WHERE uid='{uid}' AND tenant_id={tenant};
INSERT INTO fm_worker_job(uid,input_json,checkpoint_json,owner_id,epoch,ready_at)
 VALUES('{other}',UNHEX('{data}'),'{{"wave":1}}','{dead}',1,NOW(6)-INTERVAL 1 SECOND);
COMMIT;
""")
resumed = finish(other)
assert resumed['status'] == 'COMPLETED' and resumed['attempt'] == 2 and resumed['worker'] != dead
assert resumed['steps'][0] == run['steps'][0]
assert [(s['node'], s['attempt']) for s in resumed['steps']] == [('policy', 1), ('orders', 2)]
assert sql(f"SELECT COUNT(*) FROM fm_worker_job WHERE uid IN ('{other}','{uid}')") == '0'
bad = call(api + '?async=true', dict(body, workflowId='purchase', requestKey=uuid4().hex))
failed = finish(bad['id'])
assert failed['status'] == 'FAILED' and failed['attempt'] == 1
assert failed['lastFailure']['code'] == 'VALIDATION' and failed['lastFailure']['retryDelaySeconds'] == 0

# Future leases keep cancellation deterministic even with several active workers.
for status, epoch in [('QUEUED', 0), ('RUNNING', 1), ('RUNNING', 3)]:
    target = str(uuid4())
    expiry = '-' if epoch == 3 else '+'
    sql(f"""
    START TRANSACTION;
    INSERT INTO fm_execution
    SELECT '{target}',tenant_id,actor,'{uuid4().hex}',fingerprint,
      JSON_SET(payload,'$.id','{target}','$.status','{status}','$.attempt',{epoch},
               '$.steps',JSON_ARRAY()),created_ms
      FROM fm_execution WHERE uid='{uid}' AND tenant_id={tenant};
    INSERT INTO fm_worker_job(uid,input_json,checkpoint_json,owner_id,epoch,ready_at)
      VALUES('{target}',UNHEX('{data}'),'{{}}','{dead}',{epoch},NOW(6){expiry}INTERVAL 1 MINUTE);
    COMMIT;
    """)
    if epoch == 3:
        exhausted = finish(target)
        assert exhausted['status'] == 'FAILED' and exhausted['lastFailure']['code'] == 'LEASE_EXPIRED'
        assert exhausted['attempt'] == exhausted['maxAttempts'] == 3 and exhausted['steps'] == []
    else:
        path = f'{api}/{target}/cancel'
        cancelled = call(path, {})
        assert cancelled['status'] == 'CANCELLED' and call(path, {}) == cancelled
        assert finish(target) == cancelled
    assert sql(f"SELECT COUNT(*) FROM fm_worker_job WHERE uid='{target}'") == '0'
print('Queued and running cancellation, idempotence and exhausted leases passed')
print('Async DAG, replay, expired lease takeover, checkpoint and validation failure passed')

if args.pause_replica:
    assert not args.local_db

    def docker(*args):
        return subprocess.run(['docker', *args], cwd=root, check=True, text=True,
                              stdout=subprocess.PIPE, timeout=15).stdout.strip()

    first, standby = docker('compose', '-f', 'compose.yaml', '-f', 'compose.nacos.yaml',
                            'ps', '--status', 'running', '-q', 'material').splitlines()
    target = str(uuid4())
    graph = [dict(id='orders', tool='orders', after=[]),
             dict(id='availability', tool='availability', after=['orders'])]
    data = json.dumps(dict(body=body, nodes=graph)).encode().hex()
    paused = set()
    try:
        docker('pause', standby)
        paused.add(standby)
        # Block only wave two, outside the queue transaction.
        with subprocess.Popen(
                ['docker', 'compose', 'exec', '-T', 'db', 'sh', '-c',
                 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -BN --unbuffered -h127.0.0.1 -umms "$MYSQL_DATABASE"'],
                cwd=root, stdin=subprocess.PIPE, stdout=subprocess.PIPE) as lock:
            lock.stdin.write(b"LOCK TABLES flow_resource WRITE; SELECT 1;\n")
            lock.stdin.flush()
            assert lock.stdout.readline().strip() == b'1'
            sql(f"""
            START TRANSACTION;
            INSERT INTO fm_execution
            SELECT '{target}',tenant_id,actor,'{uuid4().hex}',fingerprint,
             JSON_SET(payload,'$.id','{target}','$.status','QUEUED','$.steps',JSON_ARRAY()),created_ms
             FROM fm_execution WHERE uid='{uid}' AND tenant_id={tenant};
            INSERT INTO fm_worker_job(uid,input_json,checkpoint_json)
              VALUES('{target}',UNHEX('{data}'),'{{}}');
            COMMIT;
            """)
            deadline = time.monotonic() + 15
            while time.monotonic() < deadline:
                owner = sql(f"""SELECT owner_id FROM fm_worker_job WHERE uid='{target}'
                                AND epoch=1 AND JSON_EXTRACT(checkpoint_json,'$.wave')=1""")
                if owner:
                    break
                time.sleep(.2)
            assert owner
            docker('pause', first)
            paused.add(first)
            lock.communicate(b"UNLOCK TABLES;\n", timeout=10)
        docker('unpause', standby)
        paused.remove(standby)
        deadline = time.monotonic() + 70
        while time.monotonic() < deadline:
            if sql(f"SELECT COUNT(*) FROM fm_worker_job WHERE uid='{target}'") == '0':
                break
            time.sleep(1)
        else:
            raise AssertionError('Standby missed takeover')
        before = sql(f"SELECT payload FROM fm_execution WHERE uid='{target}'")
        taken = json.loads(before)
        assert taken['status'] == 'COMPLETED' and taken['worker'] != owner and taken['attempt'] == 2
        assert [s['attempt'] for s in taken['steps']] == [1, 2]
    finally:
        for replica in paused:
            docker('unpause', replica)
    time.sleep(4)
    assert sql(f"SELECT payload FROM fm_execution WHERE uid='{target}'") == before
    print('Paused owner fenced after standby resumed committed wave')
