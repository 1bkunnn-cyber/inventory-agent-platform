"""Trace-level acceptance against a disposable local API. No model-as-judge."""
import argparse
import json
import uuid
from urllib.parse import urlsplit
import requests

parser = argparse.ArgumentParser()
parser.add_argument('--base',default='http://127.0.0.1:25173/api')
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
cases=[
 ('检查采集卡库存',{'availability'},4),
 ('核对库存和订单',{'availability','orders'},4),
 ('检查会议室',{'rooms'},4),
 ('列出逾期工单',{'overdue','orders'},4),
 ('检查缺货和库存',{'availability','shortages'},4),
 ('采集卡领用制度',{'policy'},4),
 ('检查库存和订单',{'availability','orders'},1),
 ('核查年假制度',{'policy'},3)]
passed=approved=used=tokens=covered=0
for goal,required,limit in cases:
    task=dict(goal=goal,maxSteps=limit,requestKey=uuid.uuid4().hex)
    result=call(root+'plan',task)
    assert call(root+'plan',task)==result
    trace=result['trace']
    assert trace[-1]['agent']=='reviewer'
    observations=[s for s in trace if s['source']=='tenant']
    actions=[s['action'] for s in observations]
    assert len(actions)==result['steps']==len(set(actions))<=limit
    assert set(actions)<={'policy','availability','orders','shortages','overdue','rooms'}
    assert result['tokens']==sum(s['tokens'] for s in trace)
    assert result['modelCalls']<=limit+2
    for evidence in result['evidence']:
        assert any(s['action']==evidence['tool'] and s['observation']==evidence['content'] for s in observations)
        assert '['+evidence['id']+'] '+evidence['content'] in result['answer']
    sufficient=required<={e['tool'] for e in result['evidence']}
    if not sufficient or limit==1 or '年假' in goal:
        assert result['status']=='needs_review'
    covered+=int(sufficient)
    approved+=int(result['status']=='approved')
    if args.require_model:
        assert result['mode']=='openai',result['mode']
    used+=result['modelCalls']
    tokens+=result['tokens']
    passed+=1
assert call(f'flow/{tenant}/documents')==[]
assert covered>=4,covered
print(json.dumps(dict(invariants=passed,evidenceCoverage=covered,approved=approved,modelSelections=used,tokens=tokens)))
