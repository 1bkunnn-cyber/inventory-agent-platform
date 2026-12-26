"""Long-running, single-tenant local bridge for an already running private OTLP Collector."""
import argparse
from collections import deque
from http.server import HTTPServer
from pathlib import Path
from threading import Lock, Thread
from trace_live import Live
from trace_probe import receiver


def run(directory,team,port,collector_port):
    if team<1 or not all(0<p<65536 for p in (port,collector_port)) or port==collector_port:
        raise ValueError('Invalid tenant or loopback ports')
    spans=deque(maxlen=20000)
    lock=Lock()
    live=Live(directory,None,spans,lock,None)
    live.tenant='fm-'+str(team)
    live.endpoint='http://127.0.0.1:'+str(collector_port)
    live.persistent=True
    with HTTPServer(('127.0.0.1',port),receiver(spans,lock,lambda:live)) as server:
        worker=Thread(target=live.follow,daemon=True)
        worker.start()
        server.timeout=.5
        try:
            while worker.is_alive():
                server.handle_request()
            raise RuntimeError('Collection stopped; inspect source and exporter') from live.error
        finally:
            live.stop.set()
            worker.join(12)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--log-dir',type=Path,required=True)
    parser.add_argument('--tenant',type=int,required=True)
    parser.add_argument('--port',type=int,default=14318)
    parser.add_argument('--collector-port',type=int,default=4318)
    args=parser.parse_args()
    run(args.log_dir,args.tenant,args.port,args.collector_port)
