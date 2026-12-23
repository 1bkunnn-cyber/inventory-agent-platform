"""Versioned team tools against a disposable local FlowMind demo."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import time
from urllib.parse import urlsplit
from uuid import uuid4
import requests

parser = argparse.ArgumentParser()
parser.add_argument('--base', default='http://127.0.0.1:25173/api')
base = parser.parse_args().base.rstrip('/')
assert urlsplit(base).hostname in ('localhost', '127.0.0.1')


def login(name):
    return requests.post(base+'/users/login', json=dict(username=name, password='Demo2026!'),
                         timeout=10).json()['data']['token']


manager, staff = login('manager'), login('staff')


def call(path, payload=None, token=manager, expected=200):
    r = requests.request('GET' if payload is None else 'POST', base+'/flow/'+path,
                         headers={'Authorization': 'Bearer '+token}, json=payload, timeout=30)
    assert r.status_code == expected, (r.status_code, path, r.text[:300])
    if expected == 200:
        return r.json()


def tenant():
    return str(int(call('tenants', dict(name='Registry-'+uuid4().hex))['id']))


t = tenant()
call(t+'/members', dict(userId=2, role='MEMBER', org='总部'))
stock = call(t+'/resources', dict(name='耗材', kind='STOCK', total=4))
api = 'studio/'+t+'/teams'
reg = api+'/registry'
tool = 'custom_demo2'
definition = dict(tool=tool, requires=['inventory', 'backlog'])
call(reg, definition, staff, 403)
call(reg, dict(definition, requires=['risk']), expected=400)
call(reg, dict(definition, url='https://example.org'), expected=400)
assert call(reg, definition)['version'] == 1
assert any(c['tool'] == tool for c in call(api+'/capabilities', token=staff))
body = dict(goal='组合查询', scenario='DISCOVERY', resourceId=stock['id'], tool=tool,
            version=1, requestKey=uuid4().hex)
call('studio/'+tenant()+'/teams', body, expected=404)
call(api, dict(body, requires=['audit']), staff, 400)
uid = call(api, body, staff)['id']
with ThreadPoolExecutor(2) as pool:
    published = list(pool.map(lambda dep: call(reg, dict(definition, requires=[dep])), ['audit', 'ledger']))
assert sorted(p['version'] for p in published) == [2, 3]
assert [r['version'] for r in call(reg) if r['active']] == [3]
call(api, dict(body, requestKey=uuid4().hex), staff, 409)
call(api, dict(body, version=3, requestKey=uuid4().hex), staff, 403)
disable = reg+'/'+tool+'/3/disable'
call(disable, {}, staff, 403)
assert not call(disable, {})['active']
assert not any(r['active'] for r in call(reg))
call(api, dict(body, version=3, requestKey=uuid4().hex), expected=409)
assert call(api, body, staff)['id'] == uid
call(api, dict(body, goal='其他'), staff, 409)
deadline = time.monotonic()+195
while time.monotonic() < deadline:
    team = call(api+'/'+uid, token=staff)
    if team['status'] != 'RUNNING':
        break
    time.sleep(.5)
assert team['status'] == 'COMPLETED' and 'draft' not in team, team
assert team['version'] == 1 and team['requires'] == definition['requires']
nodes = {node['id']: node for node in team['tasks']}
assert nodes[tool]['after'] == definition['requires']
assert nodes[tool]['result']['summary'] == nodes['review']['result']['summary']
print('Registry smoke passed')
