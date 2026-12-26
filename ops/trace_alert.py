"""Real Prometheus and Alertmanager with a disposable, local-only webhook."""
from contextlib import ExitStack, contextmanager
from hashlib import sha256
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import os
from pathlib import Path
import queue
import secrets
import socket
import subprocess
from threading import Thread
import time
from urllib.parse import urlsplit
from urllib.request import build_opener, ProxyHandler

TOOLS = Path(__file__).resolve().parents[1]/'logs/tools/trace-stack'
DIGESTS = {
    'prometheus': '972d8b0085b18226c8438cd6c577dabc3311b6196114a561723d8148e92436a1',
    'alertmanager': '68413610018ce770b9b888cf3558fb3f138a1532f2dd158324856cd92beb5aa5',
}
LOCAL = build_opener(ProxyHandler({}))


class Observer:
    def __init__(self):
        self.events = queue.Queue()
        self.active = None

    def wait(self, state, timeout=35):
        if state != ('resolved' if self.active else 'firing'):
            raise ValueError('Expect firing followed by resolved')
        end = time.monotonic()+timeout
        while time.monotonic()<end:
            try:
                status, key = self.events.get(timeout=max(0,end-time.monotonic()))
            except queue.Empty:
                break
            if state != status:
                continue
            if not key or (self.active and key != self.active):
                raise RuntimeError('Alertmanager fingerprint mismatch')
            self.active = key if state=='firing' else None
            print('ALERT_PASS',state,key,flush=True)
            return key
        raise TimeoutError('No Alertmanager webhook: '+state)


@contextmanager
def run(tmp, name, config, args):
    binary = TOOLS/(name+'.exe')
    with binary.open('rb') as f:
        digest=sha256()
        while block:=f.read(1024*1024):
            digest.update(block)
    if digest.hexdigest()!=DIGESTS[name]:
        raise ValueError('Unexpected '+name+' digest')
    cfg=tmp/(name+'.yml')
    cfg.write_text(json.dumps(config),encoding='utf8')
    with socket.socket() as sock:
        sock.bind(('127.0.0.1',0))
        addr='127.0.0.1:'+str(sock.getsockname()[1])
    env={k:v for k,v in os.environ.items() if k.upper() in ('PATH','SYSTEMROOT','TMP','TEMP','WINDIR')}
    env.update(GOMAXPROCS='2',GOMEMLIMIT='192MiB')
    log=tmp/(name+'.log')
    with log.open('wb') as out:
        proc=subprocess.Popen([binary,'--config.file='+str(cfg),'--web.listen-address='+addr,*args],
                              cwd=tmp,env=env,stdout=out,stderr=subprocess.STDOUT)
        try:
            deadline=time.monotonic()+40
            while time.monotonic()<deadline:
                if proc.poll() is not None:
                    raise RuntimeError(name+' failed: '+log.read_text(errors='replace')[-550:])
                try:
                    with LOCAL.open('http://'+addr+'/-/ready',timeout=1):
                        break
                except OSError:
                    time.sleep(.25)
            else:
                raise TimeoutError(name+' not ready')
            yield addr
        finally:
            if proc.poll() is None:
                proc.terminate()
                try:
                    proc.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait(timeout=5)


@contextmanager
def alerts(tmp,metrics_url):
    target=urlsplit(metrics_url)
    if not target.port or metrics_url!=f'http://127.0.0.1:{target.port}/metrics':
        raise ValueError('Expected loopback metrics URL')
    tmp=Path(tmp).resolve()
    observer=Observer()
    path='/'+secrets.token_hex(24)

    class Webhook(BaseHTTPRequestHandler):
        def log_message(self,*args):
            pass

        def do_POST(self):
            size=int(self.headers.get('Content-Length','0'))
            if self.path!=path or not 0<size<65536:
                return self.send_error(400)
            event=json.loads(self.rfile.read(size))
            for alert in event['alerts']:
                labels=alert['labels']
                if (labels.get('alertname')=='FlowCountReviewFailed' and labels.get('job')=='flow-count'
                        and labels.get('severity')=='critical' and labels.get('instance')==target.netloc
                        and event['receiver']=='local-drill'):
                    observer.events.put((alert['status'],alert['fingerprint']))
            self.send_response(204)
            self.end_headers()

    with HTTPServer(('127.0.0.1',0),Webhook) as sink, ExitStack() as stack:
        worker=Thread(target=sink.serve_forever,daemon=True)
        worker.start()
        stack.callback(worker.join)
        stack.callback(sink.shutdown)
        webhook='http://127.0.0.1:'+str(sink.server_port)+path
        manager=dict(route=dict(receiver='local-drill',group_by=['alertname','instance'],
                                group_wait='0s',group_interval='1s',repeat_interval='5m'),
                     receivers=[dict(name='local-drill',webhook_configs=[dict(url=webhook,send_resolved=True)])])
        addr=stack.enter_context(run(tmp,'alertmanager',manager,['--cluster.listen-address=','--storage.path=am-data']))
        prom={'global':dict(scrape_interval='1s',scrape_timeout='900ms',evaluation_interval='1s'),
              'rule_files':[Path(__file__).with_name('trace-alerts.yml').resolve().as_posix()],
              'scrape_configs':[dict(job_name='flow-count',static_configs=[dict(targets=[target.netloc])])],
              'alerting':dict(alertmanagers=[dict(static_configs=[dict(targets=[addr])])])}
        server=stack.enter_context(run(tmp,'prometheus',prom,['--storage.tsdb.path=prom-data','--storage.tsdb.retention.time=2h']))
        for _ in range(50):
            with LOCAL.open('http://'+server+'/api/v1/query?query=up',timeout=3) as response:
                if any(row['value'][1]=='1' for row in json.load(response)['data']['result']):
                    break
            time.sleep(.25)
        else:
            raise RuntimeError('Prometheus could not scrape the metrics endpoint')
        yield observer
