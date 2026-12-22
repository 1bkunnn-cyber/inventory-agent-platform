"""Trace-level acceptance against a disposable local API. No model-as-judge."""
import argparse
import json
import uuid
from urllib.parse import urlsplit
import requests
from plan_quality import CASES, score
from copy import deepcopy

parser = argparse.ArgumentParser()
parser.add_argument('--base',default='http://127.0.0.1:25173/api')
parser.add_argument('--output')
parser.add_argument('--require-model',action='store_true')
args = parser.parse_args()
assert urlsplit(args.base).hostname in ('127.0.0.1','localhost')
client = requests.Session()
def call(path,body=None):
    response=client.request('GET' if body is None else 'POST',args.base+'/'+path,json=body,timeout=100)
    response.raise_for_status()
    return response.json()

token=call('users/login',dict(username='manager',password='Demo2026!'))['data']['token']
client.headers['Authorization']='Bearer '+token
tenant=call('flow/tenants',dict(name='Trace-'+uuid.uuid4().hex))['id']
root=f'flow/studio/{tenant}/'
call(f'flow/{tenant}/resources',dict(name='采集卡',kind='STOCK',total=0))
call(f'flow/{tenant}/resources',dict(name='讨论室',kind='ROOM',total=1))
call(root+'documents',dict(title='采集卡领用制度',body='采集卡领用制度要求提交申请并由主管复核。',restricted=False))
results = {}
passed=approved=used=tokens=covered=0
for goal,required,limit,_ in CASES:
    task=dict(goal=goal,maxSteps=limit,requestKey=uuid.uuid4().hex)
    result=call(root+'plan',task)
    assert call(root+'plan',task)==result
    results[goal]=result
    trace=result['trace']
    assert trace[-1]['agent']=='reviewer'
    observations=[s for s in trace if s['source']=='tenant']
    actions=[s['action'] for s in observations]
    assert len(actions)==result['steps']<=limit
    seen=set()
    repeatable=set()
    for step in trace:
        if step['source']=='guard' and step['action']=='replan':
            repeatable.update(seen)
        if step['source']=='tenant':
            action=step['action']
            if action in seen:
                assert action in repeatable, (goal, 'repeat without a replan', action)
                repeatable.remove(action)
            seen.add(action)
    assert trace[-1]['action']==('approve' if result['status']=='approved' else 'escalate')
    assert set(actions)<={'policy','availability','orders','shortages','overdue','rooms'}
    assert result['tokens']==sum(s['tokens'] for s in trace)
    assert result['modelCalls']<=limit+2
    for evidence in result['evidence']:
        assert any(s['action']==evidence['tool'] and s['observation']==evidence['content'] for s in observations)
        assert '['+evidence['id']+'] '+evidence['content'] in result['answer']
    sufficient=required<={e['tool'] for e in result['evidence']}
    covered+=int(sufficient)
    approved+=int(result['status']=='approved')
    if args.require_model:
        assert result['mode']=='openai',result['mode']
    used+=result['modelCalls']
    tokens+=result['tokens']
    passed+=1
assert call(f'flow/{tenant}/documents')==[]
quality=score(results)
if args.output:
    with open(args.output,'w',encoding='utf8') as output:
        json.dump(dict(quality=quality,results=results),output,ensure_ascii=False,indent=2)
print(json.dumps(quality,ensure_ascii=False))
if not quality['passed']:
    raise SystemExit("Planning quality gate failed")
# Mutation checks verify that the quality gate itself rejects degenerate policies.
for decision in ('approved','needs_review'):
    altered={g:dict(r,status=decision) for g,r in results.items()}
    assert not score(altered)['passed'],decision
altered=deepcopy(results)
item=altered[CASES[0][0]]
item['evidence'][0]['content']='库存共 1 项 采集卡 #1 可用 999'
item['answer']='[E1] '+item['evidence'][0]['content']
assert not score(altered)['passed']
print(json.dumps(dict(invariants=passed,evidenceCoverage=covered,approved=approved,modelSelections=used,tokens=tokens)))
