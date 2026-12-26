"""Local OTLP receiver for the isolated count drill. Never persist raw telemetry."""
from contextlib import contextmanager, ExitStack
from http.server import BaseHTTPRequestHandler, HTTPServer
from threading import Thread, Lock
from pathlib import Path
import hashlib
import time
import json
import re
import os

from opentelemetry.proto.collector.trace.v1.trace_service_pb2 import ExportTraceServiceRequest
from trace_gateway import gateway

DIGEST='d94e9fc648cab37e540571352937acc06b8014182ddbd2d93a6c08641c84e48e'
ROOT=Path(__file__).resolve().parents[1]

def safe_name(span):
    for text in [span.name]+[a.value.string_value for a in span.attributes
                             if a.key in ('db.statement','db.query.text')]:
        match=re.match(r'(?i)^\s*(UPDATE|INSERT|SELECT|DELETE)\b.{0,200}?\b(flow_stock_count|flow_resource|flow_adjustment)\b',text)
        if match:
            return match[1].upper()+' '+match[2].lower()
    if span.name.startswith('POST'):
        return 'POST'
    return 'internal'

def receiver(spans,lock,get_live):
    class Receiver(BaseHTTPRequestHandler):
        def do_GET(self):
            live=get_live()
            if self.path!='/metrics' or live is None:
                return self.send_error(404)
            if live.error:
                return self.send_error(503)
            self.send_response(200)
            self.send_header('Content-Type','text/plain; version=0.0.4')
            self.end_headers()
            self.wfile.write(f'flow_count_review_failed {int(bool(live.failed))}\n'.encode())
        def log_message(self,*args):
            pass
        def do_POST(self):
            size=int(self.headers.get('Content-Length','0'))
            if self.path!='/v1/traces' or not 0<size<=4194304:
                return self.send_error(400)
            data=ExportTraceServiceRequest.FromString(self.rfile.read(size))
            for rs in data.resource_spans:
                name=next((a.value.string_value for a in rs.resource.attributes if a.key=='service.name'),'')
                if name not in ('flow-material','flow-gateway'):
                    continue
                for scope in rs.scope_spans:
                    for s in scope.spans:
                        with lock:
                            if s.end_time_unix_nano>=s.start_time_unix_nano:
                                spans.append(dict(service=name,name=safe_name(s),trace=s.trace_id.hex(),
                                    id=s.span_id.hex(),parent=s.parent_span_id.hex(),kind=s.kind,status=s.status.code,
                                    start=s.start_time_unix_nano,end=s.end_time_unix_nano,
                                    ms=round((s.end_time_unix_nano-s.start_time_unix_nano)/1e6,3)))
            self.send_response(200)
            self.send_header('Content-Type','application/x-protobuf')
            self.end_headers()
    return Receiver

@contextmanager
def traced(tmp,env,service):
    from collections import deque
    jar=ROOT/'logs/tools/otel/agent.jar'
    if hashlib.sha256(jar.read_bytes()).hexdigest()!=DIGEST:
        raise ValueError('Unexpected agent digest')
    spans=deque(maxlen=20000)
    lock=Lock()
    live=None
    Receiver=receiver(spans,lock,lambda:live)
    child={k:v for k,v in env.items() if not k.startswith('OTEL_')}
    visual=os.getenv('FLOW_TEMPO_CHECK')=='1'
    if visual:
        child['LOGGING_PATTERN_CONSOLE']='trace_id=%X{trace_id} %level %logger %msg%n'
    with HTTPServer(('127.0.0.1',0),Receiver) as server, ExitStack() as stack:
        live=None
        if visual:
            from trace_live import Live
            live=Live(tmp,stack,spans,lock,'http://127.0.0.1:'+str(server.server_port))
        def args(name):
            return ['-javaagent:'+str(jar),'-Dotel.service.name=flow-'+name,
                    '-Dotel.exporter.otlp.endpoint=http://127.0.0.1:'+str(server.server_port),
                    '-Dotel.exporter.otlp.protocol=http/protobuf','-Dotel.metrics.exporter=none',
                    '-Dotel.logs.exporter=none','-Dotel.bsp.schedule.delay=250',
                    '-Dotel.traces.exporter=otlp','-Dotel.propagators=tracecontext']
        worker=Thread(target=server.serve_forever,daemon=True)
        worker.start()
        try:
            with service('mms-material-service',tmp,child,args('material')) as api:
                with gateway(tmp,child,api,args('gateway')) as proxy:
                    yield proxy,live
                    time.sleep(2)
                    with lock:
                        report=verify(list(spans))
                    if visual:
                        live.display(save_evidence(tmp,report,spans))
        finally:
            server.shutdown()
            worker.join()

def save_evidence(tmp,report,spans):
    lines=(tmp/'mms-material-service.log').read_text(encoding='utf8',errors='replace')
    events=[]
    for outcome,chain in report.items():
        trace=chain[0]['trace']
        match=re.search(r'trace_id='+trace+r' (?:INFO|ERROR) [\w.]+ stock_count_review tenant=\d+ count=\d+ outcome='+outcome+r' duration_ms=(\d+)',lines)
        if not match:
            raise RuntimeError('No matching application log for '+outcome)
        events.append(dict(trace_id=trace,service='flow-material',operation='stock_count_review',
                           outcome=outcome,duration_ms=int(match[1])))
    ids={e['trace_id'] for e in events}
    evidence=dict(events=events,spans=[s for s in spans if s['trace'] in ids])
    (ROOT/'logs/trace-evidence.json').write_text(json.dumps(evidence,indent=2),encoding='utf8')
    print('LOG_MATCH_PASS',len(events),flush=True)
    return evidence

def verify(spans):
    traces={}
    for s in spans:
        traces.setdefault(s['trace'],{})[s['id']]=s
    report={}
    for trace,group in traces.items():
        for s in group.values():
            if s['name']!='UPDATE flow_stock_count':
                continue
            chain=[s]
            while chain[-1]['parent'] in group and len(chain)<64:
                chain.append(group[chain[-1]['parent']])
            servers=[x for x in chain if x['kind']==2]
            if [x['service'] for x in servers]!=['flow-material','flow-gateway']:
                continue
            if s['status']==2 and all(x['status']==2 for x in servers):
                report['rollback']=list(reversed(chain))
            elif s['status']!=2 and all(x['status']!=2 for x in servers) and any(
                    x['name']=='INSERT flow_adjustment' for x in group.values()):
                report['approved']=list(reversed(chain))
    if len(report)!=2:
        from collections import Counter
        print('TRACE_INCOMPLETE',Counter((s['service'],s['kind'],s['name'],s['status']) for s in spans).most_common(30))
        raise RuntimeError('Missing connected approval or rollback trace')
    path=ROOT/'logs'/'trace-count.json'
    path.write_text(json.dumps(report,indent=2),encoding='utf8')
    for name,chain in report.items():
        print('TRACE_PASS',name,chain[0]['trace'],chain[0]['ms'],chain[-1]['name'],flush=True)
    return report
