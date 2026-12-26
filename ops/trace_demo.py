"""Replay the sanitized OTLP evidence into a fresh loopback-only observability stack."""
import json
import os
from pathlib import Path
import subprocess
import tempfile
import time
from urllib.request import Request, build_opener, ProxyHandler
from urllib.parse import urlencode
from urllib.error import URLError
from trace_storage import storage
from trace_collector import collector
from trace_grafana import grafana

ROOT=Path(__file__).resolve().parents[1]
LOCAL=build_opener(ProxyHandler({}))

def send(endpoint,kind,body):
    req=Request(endpoint+'/v1/'+kind,json.dumps(body).encode(),{'Content-Type':'application/json'})
    with LOCAL.open(req,timeout=10) as r:
        result=json.load(r)
        if any(result.get('partialSuccess',{}).values()):
            raise RuntimeError('Collector partially rejected '+kind)

def resource(name):
    return {'attributes':[{'key':'service.name','value':{'stringValue':name}}]}

def publish(endpoint,data):
    groups={}
    times={}
    for s in data['spans']:
        groups.setdefault(s['service'],[]).append(dict(traceId=s['trace'],spanId=s['id'],
            parentSpanId=s['parent'],name=s['name'],kind=s['kind'],status={'code':s['status']},
            startTimeUnixNano=str(s['start']),endTimeUnixNano=str(s['end'])))
        if s['service']=='flow-material' and s['kind']==2:
            times[s['trace']]=s
    send(endpoint,'traces',dict(resourceSpans=[dict(resource=resource(k),scopeSpans=[dict(spans=v)])
                                               for k,v in groups.items()]))
    records=[]
    for event in data['events']:
        span=times[event['trace_id']]
        records.append(dict(timeUnixNano=str(span['end']),traceId=span['trace'],spanId=span['id'],
            severityText='ERROR' if event['outcome']=='rollback' else 'INFO',
            body={'stringValue':json.dumps(event,separators=(',',':'))}))
    send(endpoint,'logs',dict(resourceLogs=[dict(resource=resource('flow-material'),scopeLogs=[dict(logRecords=records)])]))

def query(url,tenant):
    with LOCAL.open(Request(url,headers={'Accept':'application/json','X-Scope-OrgID':tenant}),timeout=5) as response:
        return json.load(response)

def validate(tempo,loki,data,tenant):
    for e in data['events']:
        trace=e['trace_id']
        url=loki+'/loki/api/v1/query_range?'+urlencode({'query':'{job="flowmind"} |= "'+trace+'"','since':'30m'})
        for _ in range(40):
            try:
                rows=query(url,tenant)['data']['result']
                logs=[json.loads(v[1]) for row in rows for v in row['values']]
                tree=query(tempo+'/api/traces/'+trace,tenant)
                stored=[s for b in tree['batches'] for scope in b['scopeSpans'] for s in scope['spans']]
                if e in logs and len(stored)==sum(s['trace']==trace for s in data['spans']):
                    print('STORAGE_PASS',e['outcome'],trace,len(stored),flush=True)
                    break
            except URLError:
                pass
            time.sleep(.5)
        else:
            raise RuntimeError('Missing trace or log '+trace)

def demo():
    data=json.loads((ROOT/'logs/trace-evidence.json').read_text())
    with tempfile.TemporaryDirectory(prefix='flow-trace-') as folder:
        tmp=Path(folder)
        with storage(tmp) as (tempo,loki,otlp), collector(tmp,otlp,loki,'fm-1') as endpoint:
            publish(endpoint,data)
            validate(tempo,loki,data,'fm-1')
            show(tmp,tempo,loki,data,'fm-1')

def show(tmp,tempo,loki,data,tenant):
            from trace_acl import verify_acl
            with grafana(tmp,tempo,loki,[tenant,'fm-2' if tenant!='fm-2' else 'fm-3']) as (base,accounts):
                print('DASHBOARD',base+'/d/flow-debug/flowmind?kiosk',flush=True)
                ids=[next(e['trace_id'] for e in data['events'] if e['outcome']==k) for k in ('rollback','approved')]
                verify_acl(base,accounts,ids[0])
                subprocess.run(['node','tests/trace.mjs',base,*ids],cwd=ROOT/'material-management-system-vue',
                               input=json.dumps(accounts[0]).encode(),check=True,timeout=120)
                from trace_report import render
                render(data)
                time.sleep(min(1800,max(0,int(os.getenv('FLOW_DEMO_SECONDS','0')))))

if __name__=='__main__':
    demo()
