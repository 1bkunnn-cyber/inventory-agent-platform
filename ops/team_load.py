"""Bounded local HTTP procurement load."""
import argparse
import json
import re
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from threading import Lock, local
from time import monotonic, sleep
from uuid import uuid4

import requests
from team_bench import percentile


def latency(values):
    return {f'p{i}': percentile(values, i/100) for i in (50, 95, 99)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base', default='http://127.0.0.1:25173/api')
    parser.add_argument('--count', type=int, default=12)
    parser.add_argument('--stages', default='2,4')
    parser.add_argument('--timeout', type=int, default=150)
    args = parser.parse_args()
    match = re.fullmatch(r'http://(?:localhost|127\.0\.0\.1)(?::([0-9]{1,5}))?/api/?', args.base)
    if not match or not 1 <= int(match[1] or 80) <= 65535:
        parser.error('expected loopback HTTP URL ending in /api')
    if not re.fullmatch(r'[0-9]{1,2}(,[0-9]{1,2}){0,7}', args.stages):
        parser.error('expected comma-separated concurrency levels')
    stages = list(map(int, args.stages.split(',')))
    if stages != sorted(set(stages)) or min(stages) < 1 or max(stages) > 64:
        parser.error('use increasing concurrency levels within 1..64')
    if not sum(stages) <= args.count <= 1000 or not 1 <= args.timeout <= 1800:
        parser.error('require sum(stages) <= count <= 1000 and timeout within 1..1800 seconds')

    deadline = monotonic() + args.timeout
    client = local()
    headers = {}
    counts = Counter()
    lock = Lock()
    report = dict(target=args.count, stages=[], passed=False)

    def call(path, body=None):
        remaining = deadline - monotonic()
        if remaining <= 0:
            raise RuntimeError('DEADLINE')
        if not hasattr(client, 'session'):
            client.session = requests.Session()
            client.session.trust_env = False
        method = 'GET' if body is None else 'POST'
        with lock:
            counts[method] += 1
        response = client.session.request(method, args.base.rstrip('/') + path, headers=headers,
                                          json=body, timeout=min(15, remaining), allow_redirects=False)
        if response.status_code != 200:
            raise RuntimeError(f'HTTP_{response.status_code}')
        return response.json()

    failures = (RuntimeError, requests.RequestException, LookupError, TypeError, ValueError)

    def run(_):
        start = monotonic()
        submit = uid = None
        try:
            body = dict(goal='采购测试采集卡', requestKey=uuid4().hex, resourceId=resource,
                        quantity=10, unitPriceCents=100, budgetCents=600)
            uid = call(api, body)['id']
            submit = (monotonic()-start)*1000
            team = call(api, body)
            if not uid or team['id'] != uid:
                raise RuntimeError('REPLAY_MISMATCH')
            while team['status'] == 'RUNNING':
                if monotonic()-start >= 195:
                    raise RuntimeError('TASK_TIMEOUT')
                sleep(.5)
                team = call(api+'/'+uid)
            modes = [t['result']['mode'] for t in team['tasks'] if 'mode' in t.get('result', {})]
            if not modes or set(modes) != {'offline'} or team['tokens'] != 0:
                raise RuntimeError('OFFLINE_UNVERIFIED')
            if team['status'] != 'WAITING_CONFIRMATION':
                raise RuntimeError('STATUS_'+team['status'])
            draft = team['draft']
            if team['id'] != uid or (draft['resourceId'], draft['quantity'], draft['type']) != (resource, 6, 'PURCHASE'):
                raise RuntimeError('WRONG_DRAFT')
            if monotonic() > deadline:
                raise RuntimeError('DEADLINE')
            return uid, submit, (monotonic()-start)*1000, None
        except failures as exc:
            return uid, submit, None, str(exc) if isinstance(exc, RuntimeError) else type(exc).__name__

    seen = set()
    try:
        headers['Authorization'] = 'Bearer ' + call('/users/login', dict(username='manager', password='Demo2026!'))['data']['token']
        tenant = report['tenant'] = int(call('/flow/tenants', dict(name='Load-'+uuid4().hex))['id'])
        resource = call(f'/flow/{tenant}/resources', dict(name='测试采集卡', kind='STOCK', total=4))['id']
        root = f'/flow/studio/{tenant}/'
        call(root+'documents', dict(title='采购制度', body='采购制度要求提交采购申请，填写数量和预算并由主管审批。', restricted=False))
        api = root+'teams'
        probe, _, _, error = run(0)
        if error:
            raise RuntimeError('PROBE_'+error)
        seen.add(probe)
        extra, remainder = divmod(args.count-sum(stages), len(stages))
        for i, workers in enumerate(stages):
            size = workers + extra + int(i < remainder)
            before = counts.copy()
            start = monotonic()
            with ThreadPoolExecutor(workers) as pool:
                rows = list(pool.map(run, range(size)))
            elapsed = monotonic()-start
            errors = Counter()
            valid = []
            for uid, _, duration, error in rows:
                if error:
                    errors[error] += 1
                elif uid in seen:
                    errors['DUPLICATE_ID'] += 1
                else:
                    seen.add(uid)
                    valid.append(duration)
            http = counts-before
            report['stages'].append(dict(concurrency=workers, count=size, valid=len(valid),
                errors=errors, http=http, seconds=round(elapsed, 3),
                http_per_second=round(sum(http.values())/elapsed, 2),
                drafts_per_second=round(len(valid)/elapsed, 2),
                submit_ms=latency([r[1] for r in rows if r[1] is not None]),
                end_to_end_ms=latency(valid)))
            if errors:
                break
        report['passed'] = len(seen)-1 == args.count
    except failures as exc:
        report['error'] = str(exc) if isinstance(exc, RuntimeError) else type(exc).__name__
    report['http_total'] = counts
    print(json.dumps(report, indent=2))
    return 0 if report['passed'] else 1


if __name__ == '__main__':
    raise SystemExit(main())
