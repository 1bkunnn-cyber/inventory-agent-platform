"""Stream the isolated tenant's review events and spans while requests are running."""
import re
import time
import json
import os
from threading import Thread, Event
from trace_demo import send,resource,validate,show
from trace_collector import collector
from trace_storage import storage

REVIEW=re.compile(r'^trace_id=([a-f0-9]{32}) (?:INFO|ERROR) org\.mms\.flow\.FlowController stock_count_review tenant=(\d+) count=(\d+) outcome=(approved|rollback) duration_ms=(\d+)$')

class Live:
    def __init__(self,tmp,stack,spans,lock,url):
        self.tmp,self.stack,self.spans,self.lock,self.url=tmp,stack,spans,lock,url
        self.failed=set()
        self.stop=Event()
        self.error=None
        self.events={}
        self.sent=set()
        self.expires={}

    def start(self,team):
        from trace_alert import alerts
        self.tenant='fm-'+str(team)
        self.tempo,self.loki,otlp=self.stack.enter_context(storage(self.tmp))
        self.endpoint=self.stack.enter_context(collector(self.tmp,otlp,self.loki,self.tenant))
        self.observer=self.stack.enter_context(alerts(self.tmp,self.url+'/metrics'))
        worker=Thread(target=self.follow,daemon=True)
        worker.start()
        self.stack.callback(worker.join,12)
        self.stack.callback(self.stop.set)

    def follow(self):
        try:
            path=self.tmp/'mms-material-service.log'
            checkpoint=self.tmp/(self.tenant+'.cursor')
            persistent=getattr(self,'persistent',False)
            state=json.loads(checkpoint.read_text()) if persistent and checkpoint.exists() else {}
            self.failed.update(state.get('failed',[]))
            offset=state.get('offset',0)
            inode=state.get('inode')
            while not self.stop.wait(.1):
                with path.open('rb') as f:
                    stat=os.fstat(f.fileno())
                    if inode!=stat.st_ino or stat.st_size<offset:
                        offset=0
                    inode=stat.st_ino
                    f.seek(offset)
                    block=f.read(1048576)
                end=block.rfind(b'\n')+1
                if not end and len(block)==1048576:
                    raise ValueError('Oversized log line')
                for line in block[:end].decode('utf8','replace').splitlines():
                    m=REVIEW.fullmatch(line.strip())
                    if m and 'fm-'+m[2]==self.tenant:
                        self.record(m)
                self.flush()
                offset+=end
                if persistent and end:
                    part=checkpoint.with_suffix('.part')
                    part.write_text(json.dumps(dict(inode=inode,offset=offset,failed=sorted(self.failed))))
                    part.replace(checkpoint)
        except Exception as e:
            self.error=e

    def record(self,m):
        trace,_,count,outcome,duration=m.groups()
        event=dict(trace_id=trace,service='flow-material',operation='stock_count_review',
                   outcome=outcome,duration_ms=int(duration))
        if outcome=='rollback':
            self.failed.add(count)
        else:
            self.failed.discard(count)
        record=dict(timeUnixNano=str(time.time_ns()),traceId=trace,
                    severityText='ERROR' if outcome=='rollback' else 'INFO',
                    body={'stringValue':json.dumps(event,separators=(',',':'))})
        send(self.endpoint,'logs',dict(resourceLogs=[dict(resource=resource('flow-material'),
             scopeLogs=[dict(logRecords=[record])])]))
        self.events[trace]=event
        self.expires[trace]=time.monotonic()+120

    def flush(self):
        expired={k for k,t in self.expires.items() if t<time.monotonic()}
        if expired:
            for key in expired:
                self.events.pop(key,None)
                self.expires.pop(key,None)
            self.sent={pair for pair in self.sent if pair[0] not in expired}
        with self.lock:
            batch=[s for s in self.spans if s['trace'] in self.events and (s['trace'],s['id']) not in self.sent]
        if not batch:
            return
        groups={}
        for s in batch:
            groups.setdefault(s['service'],[]).append(dict(traceId=s['trace'],spanId=s['id'],
                parentSpanId=s['parent'],name=s['name'],kind=s['kind'],status={'code':s['status']},
                startTimeUnixNano=str(s['start']),endTimeUnixNano=str(s['end'])))
        send(self.endpoint,'traces',dict(resourceSpans=[dict(resource=resource(k),scopeSpans=[dict(spans=v)])
                                                      for k,v in groups.items()]))
        self.sent.update((s['trace'],s['id']) for s in batch)

    def wait(self,state):
        self.observer.wait(state)
        outcome='rollback' if state=='firing' else 'approved'
        for _ in range(80):
            if self.error:
                raise self.error
            for event in list(self.events.values()):
                if event['outcome']!=outcome:
                    continue
                trace=event['trace_id']
                with self.lock:
                    group=[s for s in self.spans if s['trace']==trace]
                if any(s['name']=='UPDATE flow_stock_count' for s in group) and any(
                        s['service']=='flow-gateway' and s['kind']==2 for s in group):
                    validate(self.tempo,self.loki,dict(events=[event],spans=group),self.tenant)
                    print('LIVE_PASS',state,trace,flush=True)
                    return
            time.sleep(.1)
        raise RuntimeError('Missing live evidence '+state)

    def display(self,data):
        validate(self.tempo,self.loki,data,self.tenant)
        show(self.tmp,self.tempo,self.loki,data,self.tenant)
