"""Provision a private Grafana organization per local observability tenant."""
from base64 import b64encode
from copy import deepcopy
import json
import re
import secrets
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, ProxyHandler, build_opener

LOCAL=build_opener(ProxyHandler({}))


def api(base, path, account=None, payload=None, method=None, headers=None, expected=(200,)):
    if not re.fullmatch(r'http://127\.0\.0\.1:\d+',base):
        raise ValueError('Only local Grafana is supported')
    h={'Content-Type':'application/json','Accept':'application/json', **(headers or {})}
    if account:
        h['Authorization']='Basic '+b64encode(':'.join(account).encode()).decode()
    req=Request(base+'/api/'+path, headers=h, method=method,
                data=None if payload is None else json.dumps(payload).encode())
    for attempt in range(3):
        try:
            response=LOCAL.open(req,timeout=15)
            break
        except HTTPError as exc:
            response=exc
            break
        except ConnectionResetError:
            if (req.get_method()!='GET' and '/using/' not in path) or attempt==2:
                raise
            time.sleep(.3)
    with response:
        if response.status not in expected:
            raise RuntimeError(f'Grafana {req.get_method()} {path.split("?")[0]} returned {response.status}')
        if response.status>=400:
            return None
        return json.loads(response.read() or b'{}')


def provision(base, password, tenants, sources, boards, root):
    if len(tenants)!=2 or tenants[0]==tenants[1] or not all(re.fullmatch(r'fm-[0-9]+',t) for t in tenants):
        raise ValueError('Expected two different FlowMind monitoring tenants')
    admin=('admin',password)
    accounts=[]
    datasets=[]
    providers=[]
    for tenant in tenants:
        org=api(base,'orgs',admin,{'name':tenant})['orgId']
        viewer=('viewer-'+tenant,secrets.token_hex(24))
        uid=api(base,'admin/users',admin,dict(name=viewer[0],login=viewer[0],email=viewer[0]+'@example.invalid',
                                             password=viewer[1],OrgId=org))['id']
        memberships=api(base,f'users/{uid}/orgs',admin)
        if not any(m['orgId']==org for m in memberships):
            api(base,f'orgs/{org}/users',admin,dict(loginOrEmail=viewer[0],role='Viewer'))
        for m in memberships:
            if m['orgId']!=org:
                api(base,f'orgs/{m["orgId"]}/users/{uid}',admin,method='DELETE')
        api(base,f'users/{uid}/using/{org}',admin,{})
        memberships=api(base,'user/orgs',viewer)
        if [(m['orgId'],m['role']) for m in memberships]!=[(org,'Viewer')]:
            raise RuntimeError('Unexpected viewer membership or permissions')
        accounts.append(viewer)
        for source in deepcopy(sources['datasources']):
            source['orgId']=org
            source['jsonData']['httpHeaderName1']='X-Scope-OrgID'
            source['secureJsonData']={'httpHeaderValue1':tenant}
            datasets.append(source)
        folder=root/'boards'/tenant
        folder.mkdir()
        for board in boards:
            (folder/(board['uid']+'.json')).write_text(json.dumps(board),encoding='utf8')
        providers.append(dict(name='FlowMind-'+tenant,orgId=org,type='file',disableDeletion=True,
                              options=dict(path=str(folder))))
    for section,key,items in [('datasources','datasources',datasets),('dashboards','providers',providers)]:
        (root/'provisioning'/section/'flow.yaml').write_text(json.dumps({'apiVersion':1,key:items}),encoding='utf8')
    return accounts

def check_boards(base,accounts,boards):
    for viewer in accounts:
        for board in boards:
            for attempt in range(40):
                try:
                    info=api(base,'dashboards/uid/'+board['uid'],viewer)
                    break
                except (RuntimeError,URLError,ConnectionResetError):
                    if attempt==39:
                        raise
                    time.sleep(.35)
            if len(info['dashboard']['panels'])!=2 or info['meta']['canEdit']:
                raise RuntimeError('Incomplete dashboard or writable viewer dashboard')
    return accounts


def verify_acl(base,accounts,trace_id):
    if not re.fullmatch('[a-f0-9]{32}',trace_id):
        raise ValueError('Expected trace ID')
    first,second=accounts
    org=api(base,'org',first)
    trace='datasources/proxy/uid/tempo/api/traces/'+trace_id
    logs='datasources/proxy/uid/loki/loki/api/v1/query_range?'+urlencode({
        'query':'{job="flowmind"} |= "'+trace_id+'"','since':'30m'})
    for path in (trace,logs,'dashboards/uid/flow-debug'):
        api(base,path,expected=(401,403))
    if not api(base,trace,first).get('batches') or not api(base,logs,first)['data']['result']:
        raise RuntimeError('Missing first tenant observability evidence')
    api(base,'user/using/'+str(org['id']),second,{},expected=(401,403,404))
    for forged in ({},{'X-Scope-OrgID':org['name']}):
        api(base,trace,second,headers=forged,expected=(404,))
        if api(base,logs,second,headers=forged)['data']['result']:
            raise RuntimeError('Cross-tenant logs visible')
    print('GRAFANA_ACL_PASS isolated_orgs=2 viewer_only anonymous_denied forged_header_denied tempo=404 loki=empty',flush=True)
