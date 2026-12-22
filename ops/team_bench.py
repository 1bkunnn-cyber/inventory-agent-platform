"""Small local procurement benchmark. Writes an isolated tenant, never confirms an order."""
import argparse
import json
import math
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from time import perf_counter, sleep
from urllib.parse import urlsplit
from uuid import uuid4

import requests


def percentile(values, p):
    return round(sorted(values)[math.ceil(len(values) * p) - 1], 1) if values else None


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--base', default='http://127.0.0.1:25173/api')
    parser.add_argument('--count', type=int, default=4, choices=range(1, 21))
    parser.add_argument('--workers', type=int, default=2, choices=range(1, 9))
    parser.add_argument('--price-per-million', type=float, help='optional blended price per million tokens')
    args = parser.parse_args()
    base = args.base.rstrip('/')
    url = urlsplit(base)
    if (url.scheme != 'http' or url.hostname not in ('127.0.0.1', 'localhost')
            or url.username is not None or url.query or url.fragment or url.path != '/api'):
        parser.error('use a loopback HTTP URL ending in /api')
    if args.price_per_million is not None and not (0 <= args.price_per_million < math.inf):
        parser.error('invalid price')
    headers = {}

    def call(path, body=None):
        response = requests.request('GET' if body is None else 'POST', base + path, json=body,
                                    headers=headers, timeout=20, allow_redirects=False)
        if response.status_code != 200:
            raise RuntimeError(f'HTTP {response.status_code}')
        return response.json()

    token = call('/users/login', dict(username='manager', password='Demo2026!'))['data']['token']
    headers['Authorization'] = 'Bearer ' + token
    tenant = call('/flow/tenants', dict(name='TeamBench-' + uuid4().hex))['id']
    root = f'/flow/studio/{tenant}/'
    resource = call(f'/flow/{tenant}/resources', dict(name='测试采集卡', kind='STOCK', total=4))['id']
    call(root + 'documents', dict(title='采购制度', body='采购制度要求提交采购申请，填写数量和预算并由主管审批。', restricted=False))

    def submit(_):
        started = perf_counter()
        row = {}
        try:
            run = call(root + 'teams', dict(goal='采购测试采集卡', requestKey=uuid4().hex,
                                             resourceId=resource, quantity=10, unitPriceCents=100, budgetCents=600))
            row.update(id=run['id'], submit_ms=(perf_counter() - started) * 1000)
            while run['status'] == 'RUNNING' and perf_counter() - started < 195:
                sleep(.25)
                run = call(root + 'teams/' + row['id'])
            status = run['status']
            if status == 'RUNNING':
                status = 'CLIENT_TIMEOUT'
            if status == 'WAITING_CONFIRMATION':
                draft = run.get('draft', {})
                if (draft.get('resourceId'), draft.get('quantity'), draft.get('type')) != (resource, 6, 'PURCHASE'):
                    status = 'WRONG_DRAFT'
            modes = [task['result']['mode'] for task in run['tasks'] if 'mode' in task.get('result', {})]
            row.update(status=status, tokens=run['tokens'], modes=modes, replans=run['replans'])
        except (requests.RequestException, RuntimeError, ValueError, KeyError) as exc:
            row.update(status='ERROR', error=str(exc) if type(exc) is RuntimeError else type(exc).__name__)
        row['elapsed_ms'] = (perf_counter() - started) * 1000
        return row

    start = perf_counter()
    with ThreadPoolExecutor(args.workers) as pool:
        rows = list(pool.map(submit, range(args.count)))
    elapsed = perf_counter() - start
    good = [r for r in rows if r['status'] == 'WAITING_CONFIRMATION']
    tokens = sum(r.get('tokens', 0) for r in rows)
    result = dict(tenant=tenant, requests=len(rows), concurrency=min(args.workers, len(rows)),
                  statuses=Counter(r['status'] for r in rows), elapsed_s=round(elapsed, 3),
                  drafts_per_second=round(len(good) / elapsed, 4),
                  modes=Counter(mode for r in rows for mode in r.get('modes', [])),
                  reported_tokens=tokens, tokens_per_valid_draft=round(tokens / len(good), 2) if good else None,
                  replans=sum(r.get('replans', 0) for r in rows))
    for stage, values in [('submit', [r['submit_ms'] for r in rows if 'submit_ms' in r]),
                          ('draft', [r['elapsed_ms'] for r in good])]:
        for p in (50, 95):
            result[f'{stage}_p{p}_ms'] = percentile(values, p / 100)
    if args.price_per_million is not None:
        result.update(price_per_million=args.price_per_million, estimated_cost=tokens * args.price_per_million / 1e6)
    result['runs'] = rows
    print(json.dumps(result, indent=2))
    return int(len(good) != len(rows))


if __name__ == '__main__':
    raise SystemExit(main())
