"""Run only against the disposable local verification database."""
from concurrent.futures import ThreadPoolExecutor
from time import perf_counter
from uuid import uuid4
import json
import requests

base = 'http://127.0.0.1:19999/api'
def call(path, body=None):
    response = requests.request('GET' if body is None else 'POST', base + path,
                                headers=headers, json=body, timeout=30, allow_redirects=False)
    response.raise_for_status()
    return response.json()

headers = {}
token = call('/users/login', dict(username='manager', password='Demo2026!'))['data']['token']
headers['Authorization'] = 'Bearer ' + token
tenant = call('/flow/tenants', dict(name='load-' + uuid4().hex))['id']
prefix = f'/flow/{tenant}/'
stock = call(prefix+'resources', dict(name='争抢测试', kind='STOCK', total=40))['id']

def reserve(i):
    start = perf_counter()
    response = requests.post(base+prefix+'documents', headers=headers, timeout=30, allow_redirects=False,
                             json=dict(title='并发冻结', type='STOCK', quantity=1, resourceId=stock, requestId=str(i)))
    assert response.status_code in (200, 409), (response.status_code, response.text[:120])
    return response.status_code, (perf_counter()-start)*1000

start = perf_counter()
with ThreadPoolExecutor(16) as pool:
    rows = list(pool.map(reserve, range(160)))
elapsed = perf_counter()-start
ms = sorted(t for _, t in rows)
ok = sum(code == 200 for code, _ in rows)
resource = next(x for x in call(prefix+'resources') if x['id']==stock)
assert ok == resource['reserved'] == resource['total'] == len(call(prefix+'documents')) == 40
print(json.dumps(dict(concurrency=16, requests=len(rows), accepted=ok, conflicts=len(rows)-ok,
                      p95_ms=round(ms[151], 1), requests_per_sec=round(len(rows)/elapsed, 1))))
