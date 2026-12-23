"""Exercise a local demo through its HTTP API. Each run retains one isolated tenant."""
import argparse
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
from time import monotonic, sleep
from uuid import uuid4
from urllib.parse import urlparse

import requests


def smoke(base):
    parsed = urlparse(base)
    if parsed.hostname not in ('127.0.0.1', 'localhost', '::1'):
        raise ValueError('Use a local demo endpoint')
    base = base.rstrip('/')

    def login(name):
        res = requests.post(base + '/users/login', json=dict(username=name, password='Demo2026!'),
                            timeout=15, allow_redirects=False)
        res.raise_for_status()
        return res.json()['data']['token']

    manager, staff = login('manager'), login('staff')
    prefix = ''
    outsider = 'ext' + uuid4().hex[:14]
    pwd = uuid4().hex + 'Test!'
    signup = dict(username=outsider, password=pwd, position='访客')
    requests.post(base+'/users/register', json=signup, timeout=15).raise_for_status()
    token = requests.post(base+'/users/login', json=signup, timeout=15).json()['data']['token']
    for path in ('flow/1/resources', 'materials/page', 'ai/runs'):
        denied = requests.get(base+'/'+path, headers={'Authorization':'Bearer '+token}, timeout=10)
        assert denied.status_code == 403, (path,denied.status_code,denied.text[:80])

    def call(path, body=None, token=manager, expect=(200,)):
        r = requests.request('GET' if body is None else 'POST', base + '/flow/' + prefix + path,
                             headers={'Authorization': 'Bearer ' + token}, json=body,
                             timeout=25, allow_redirects=False)
        if r.status_code not in expect:
            raise AssertionError((path, r.status_code, r.text[:300]))
        return r.json() if r.status_code == 200 else r.status_code

    assert any(t['id'] == 1 and t['role'] == 'ADMIN' for t in call('tenants'))
    assert any(t['id'] == 1 and t['role'] == 'MEMBER' for t in call('tenants', token=staff))
    tenant = call('tenants', dict(name='验收-' + uuid4().hex))['id']
    print('Flow tenant', tenant, flush=True)
    prefix = str(tenant) + '/'
    call('documents', token=staff, expect=(403,))
    call('members', dict(userId=2, role='MEMBER', org='总部'))
    call('events', token=staff, expect=(403,))
    stock = call('resources', dict(name='test-stock', kind='STOCK', total=10))['id']
    room = call('resources', dict(name='test-room', kind='ROOM', total=1))['id']

    def submit(kind, key, expect=(200,), **fields):
        return call('documents', dict(requestId=key, title='验收 ' + kind, type=kind, **fields), staff, expect)

    def act(doc, action, token=manager, expect=(200,), **fields):
        path = f"documents/{doc['id']}/actions"
        key = f"{action}-{doc['id']}-{doc['version']}"
        return call(path, dict(requestId=key, version=doc['version'], action=action, **fields), token, expect)

    def balance(total, reserved):
        item = next(r for r in call('resources') if r['id'] == stock)
        assert (item['total'], item['reserved']) == (total, reserved), item

    mine = call('documents', dict(type='TICKET', title='禁止自审', requestId='self'))
    for action in ('APPROVE', 'REJECT'):
        act(mine, action, expect=(403,))
    assert len(call(f"documents/{mine['id']}/audit")) == 1
    act(mine, 'CANCEL')

    gate = Barrier(5)

    def race(i):
        gate.wait(timeout=10)
        return submit('STOCK', str(i), (200, 409), resourceId=stock, quantity=8)

    with ThreadPoolExecutor(5) as pool:
        attempts = list(pool.map(race, range(5)))
    assert attempts.count(409) == 4, attempts
    balance(10, 8)
    winner = next(d for d in attempts if d != 409)
    act(winner, 'APPROVE', staff, (403,))
    act(winner, 'CANCEL', staff)
    balance(10, 0)
    issue = submit('STOCK', 'issue', resourceId=stock, quantity=3)
    act(act(issue, 'APPROVE'), 'COMPLETE')
    balance(7, 0)
    order = submit('PURCHASE', 'buy', resourceId=stock, quantity=12)
    assert submit('PURCHASE', 'buy', resourceId=stock, quantity=12)['id'] == order['id']
    submit('PURCHASE', 'buy', (409,), resourceId=stock, quantity=11)
    approved = act(order, 'APPROVE')
    act(order, 'CANCEL', expect=(409,))
    act(approved, 'COMPLETE')
    act(approved, 'COMPLETE')
    balance(19, 0)
    ledger = f'resources/{stock}/ledger'
    call(ledger, token=staff, expect=(403,))
    call('resources/1/ledger', expect=(404,))
    snapshot = call(ledger)
    assert [row['delta'] for row in snapshot['entries']] == [12, -3]
    b = snapshot['balance']
    assert b['opening'] == 10 and b['expected'] == b['total'] == 19
    assert b['reserved'] == b['expectedReserved'] == 0
    assert len(call(ledger + '?before=' + str(snapshot['entries'][0]['id']))['entries']) == 1
    batch = act(submit('STOCK', 'split', resourceId=stock, quantity=8), 'APPROVE')
    partial = act(batch, 'COMPLETE', quantity=3)
    assert partial['fulfilled'] == 3 and partial['status'] == 'APPROVED'
    assert act(batch, 'COMPLETE', quantity=3)['version'] == partial['version']
    act(batch, 'COMPLETE', expect=(409,), quantity=2)
    balance(16, 5)
    second = act(partial, 'COMPLETE', quantity=2)
    assert second['fulfilled'] == 5
    assert act(second, 'CANCEL', staff)['status'] == 'CANCELLED'
    balance(14, 0)
    report = call(ledger)
    assert [r['delta'] for r in report['entries']] == [-2, -3, 12, -3]
    assert report['balance']['expected'] == 14 and report['balance']['expectedReserved'] == 0
    for path in ('materials/page', 'warehouses/alerts', 'ai/runs'):
        denied = requests.get(base+'/'+path, headers={'Authorization':'Bearer '+manager,
                              'X-Tenant-Id':str(tenant)}, timeout=10)
        assert denied.status_code == 403, (path, denied.status_code)
    slot = dict(resourceId=room, startAt='2099-03-08T10:00', endAt='2099-03-08T11:00')
    meeting = submit('BOOKING', 'room1', **slot)
    submit('BOOKING', 'room2', (409,), **slot)
    act(meeting, 'REJECT')
    act(act(submit('BOOKING', 'room2', **slot), 'APPROVE'), 'COMPLETE')
    ticket = submit('TICKET', 'ticket', slaHours=2)
    assert ticket['dueAt'] and not ticket['overdue']
    assigned = act(act(ticket, 'APPROVE'), 'ASSIGN', assigneeId=2)
    assert act(assigned, 'COMPLETE', staff)['status'] == 'COMPLETED'
    path = f"documents/{ticket['id']}/audit"
    assert [x['action'] for x in call(path)] == ['CREATE', 'APPROVE', 'ASSIGN', 'COMPLETE']
    call('members', dict(userId=2, role='MANAGER', org='异地'))
    assert call('documents', token=staff) == []
    call(path, token=staff, expect=(403,))
    call('members', dict(userId=2, role='MEMBER', org='总部'))
    deadline = monotonic() + 35
    while True:
        events = call('events')
        if events and all(e['status'] == 'SENT' for e in events):
            break
        if monotonic() > deadline:
            raise AssertionError([e for e in events if e['status'] != 'SENT'])
        sleep(1)
    inbox = call('inbox')
    assert len(events) == len(set(x['eventId'] for x in inbox)) == len(inbox) == 24
    first = call('documents/page?limit=2')
    second = call('documents/page?limit=2&before='+str(first['nextBefore']))
    assert first['counts'] == second['counts']
    assert [x['id'] for x in first['items']+second['items']] == [x['id'] for x in call('documents')[:4]]
    assert call('documents/page?queue=review',token=staff)['items'] == []
    def remove(revision, expected):
        response = requests.delete(base+'/flow/'+prefix+'members/2', params={'revision':revision},
                                   headers={'Authorization':'Bearer '+manager}, timeout=15, allow_redirects=False)
        assert response.status_code == expected, response.status_code
    before = next(m['revision'] for m in call('members') if m['userId']==2)
    remove(before, 200)
    call('documents', token=staff, expect=(403,))
    call('members', dict(userId=2, role='MEMBER', org='总部'))
    remove(before, 409)
    assert [m['action'] for m in call('members/history')[:2]] == ['ADD','REMOVE']
    call('members/history', token=staff, expect=(403,))
    print('PASS tenant, organization, concurrent stock, booking, SLA, receipt, audit, inbox')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--base', default='http://127.0.0.1:25173/api')
    smoke(parser.parse_args().base)
