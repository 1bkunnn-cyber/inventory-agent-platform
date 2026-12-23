"""Run only against a synthetic FlowMind instance."""
import argparse, uuid, requests
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import urlsplit

base=argparse.ArgumentParser()
base.add_argument('--base',default='http://127.0.0.1:25173/api')
root=base.parse_args().base
assert urlsplit(root).hostname in ('localhost','127.0.0.1')
def login(name):
    return requests.post(root+'/users/login',json=dict(username=name,password='Demo2026!'),timeout=10).json()['data']['token']
m,s=login('manager'),login('staff')
def call(path,b=None,who=m,code=200):
    r=requests.request('GET' if b is None else 'POST',root+'/flow/'+path,json=b,
        headers={'Authorization':'Bearer '+who},timeout=35)
    assert r.status_code==code,(path,r.status_code,r.text[:200])
    return r.json() if code==200 else None
def key():return uuid.uuid4().hex
tid=str(call('tenants',dict(name='Studio-'+key()))['id'])
api='studio/'+tid+'/'
call(api+'runs',who=s,code=403)
call(tid+'/members',dict(userId=2,role='MEMBER',org='总部'))
resource=call(tid+'/resources',dict(name='办公终端',total=4,kind='STOCK'))['id']
assert not call(api+'search?q=库存预警',who=s)
entry=dict(title='绿云机房交接',body='绿云机房交接需登记资产标签并核对双签。',restricted=True)
d=call(api+'documents',entry)
assert not call(api+'documents',who=s)
assert not any('双签' in h['text'] for h in call(api+'search?q=绿云机房交接',who=s))
entry.update(id=d['id'],revision=1,restricted=False)
assert call(api+'documents',entry)['revision']==2
call(api+'documents',entry,code=409)
assert '双签' in call(api+'search?q=绿云机房交接',who=s)[0]['text']
a=dict(id='a',tool='policy',after=[])
b=dict(id='b',tool='draft',after=['a'])
call(api+'workflows',dict(name='cycle',nodes=[dict(a,after=['b']),b]),code=400)
w=call(api+'workflows',dict(name='服务申请',nodes=[b,a]))
assert w['nodes'][0]['id']=='a'
assert call(api+'workflows',dict(w,name='更新版'))['version']==2
assert call(api+'workflows/'+w['id']+'/rollback',dict(version=1))['version']==3
payload=dict(workflowId=w['id'],requestKey=key(),message='绿云机房交接',kind='TICKET')
run=call(api+'runs',payload,s)
assert run['version']==3 and run['status']=='WAITING_CONFIRMATION'
assert call(api+'runs',payload,s)['id']==run['id']
call(api+'runs',dict(payload,message='其他'),s,409)
url=api+'runs/'+run['id']+'/confirm'
call(url,{},m,404)
with ThreadPoolExecutor(6) as pool:
    ids=list(pool.map(lambda _:call(url,{},s)['orderId'],range(6)))
assert len(set(ids))==1 and len(call(tid+'/documents',who=s))==1
buy=call(api+'runs',dict(workflowId='purchase',resourceId=resource,quantity=7,message='采购办公终端',requestKey=key()),s)
assert any('即时缺口 3' in step['result'] for step in buy['steps'])
assert call(api+'runs/'+buy['id']+'/cancel',{},s)['status']=='CANCELLED'
assert call(api+'runs',dict(workflowId='analysis',message='运营分析',requestKey=key()))['status']=='COMPLETED'
auto=call(api+'runs',dict(workflowId='support',message='电脑故障，创建维修工单',requestKey=key()),s)
assert auto['draft']['type']=='TICKET'
assert call(api+'runs',who=s)
entry.update(revision=2,restricted=True)
assert call(api+'documents',entry)['revision']==3
assert not call(api+'runs',who=s)
assert not call(api+'search?q=绿云机房交接',who=s)
assert call(api+'search?q=绿云机房交接',who=m)
deleted=requests.delete(root+'/flow/'+api+'documents/'+d['id'],params={'revision':3},
                        headers={'Authorization':'Bearer '+m},timeout=10)
assert deleted.ok,deleted.text[:150]
assert not call(api+'search?q=绿云机房交接',who=m)
payload.update(requestKey=key())
run=call(api+'runs',payload,s)
url=api+'runs/'+run['id']+'/confirm'
transfer=dict(userId=2,role='MEMBER',org='分部')
call(tid+'/members',transfer,m,409)
ticket,=call(tid+'/documents',who=s)
assert ticket['id']==ids[0]
closed=call(f"{tid}/documents/{ticket['id']}/actions",
            dict(requestId=key(),version=ticket['version'],action='CANCEL'),s)
assert closed['status']=='CANCELLED'
call(tid+'/members',transfer)
assert not call(api+'runs',who=s)
call(api+'runs',payload,s,403)
call(url,{},s,403)
print('PASS Studio: ACL, revisions, cycle, rollback, six confirmations, purchase, analysis, support',auto['mode'],auto['tokens'])
