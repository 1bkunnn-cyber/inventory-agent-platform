"""Ephemeral loopback-only Tempo and Loki for the synthetic V22 count drill."""
from contextlib import contextmanager, ExitStack
import hashlib
import json
import os
from pathlib import Path
import socket
import subprocess
import time
from urllib.request import build_opener, ProxyHandler, Request
from urllib.error import URLError, HTTPError

TOOLS = Path(__file__).resolve().parents[1] / 'logs/tools/trace-stack'
HOST = '127.0.0.1'
LOCAL = build_opener(ProxyHandler({}))
TRACE_RETENTION = '72h'
LOG_RETENTION = '168h'


def require_tenant(tempo,loki):
    """Fail closed if a component silently reverted to single-tenant mode."""
    for url in (tempo+'/api/traces/'+'1'*32, loki+'/loki/api/v1/labels'):
        try:
            with LOCAL.open(Request(url), timeout=5):
                raise RuntimeError('Missing tenant header accepted')
        except HTTPError as denied:
            with denied:
                if denied.code!=401 or b'no org id' not in denied.read(256):
                    raise RuntimeError('Unexpected response to missing tenant: '+str(denied.code)) from None


def check_retention(tempo,loki):
    """Check effective compactor settings and Loki admission independently."""
    headers={'X-Scope-OrgID':'fm-0'}
    for url,expected in [(tempo+'/status/config',('multitenancy_enabled: true','block_retention: 72h0m0s')),
                         (loki+'/config',('auth_enabled: true','retention_enabled: true',
                                          'retention_period: 1w','reject_old_samples_max_age: 1w'))]:
        with LOCAL.open(Request(url,headers=headers),timeout=5) as response:
            lines={line.strip() for line in response.read().decode().splitlines()}
            if not lines.issuperset(expected):
                raise RuntimeError('Unexpected runtime retention policy')
    old=str(time.time_ns()-169*3600*10**9)
    data=json.dumps(dict(streams=[dict(stream=dict(job='retention_probe'),
                                      values=[[old,'expiry check']])])).encode()
    try:
        with LOCAL.open(Request(loki+'/loki/api/v1/push',data,
                        {**headers,'Content-Type':'application/json'}),timeout=5):
            raise RuntimeError('Expired log accepted')
    except HTTPError as denied:
        with denied:
            if denied.code!=400 or b'timestamp too old' not in denied.read(1024):
                raise RuntimeError('Unexpected rejection of expired log') from None


def ports(n):
    with ExitStack() as stack:
        sockets = [stack.enter_context(socket.socket()) for _ in range(n)]
        for s in sockets:
            s.bind((HOST, 0))
        return [s.getsockname()[1] for s in sockets]


def child(binary, path, conf, expected):
    exe = TOOLS / binary
    if hashlib.sha256(exe.read_bytes()).hexdigest()!=expected:
        raise ValueError('Unexpected binary digest: '+binary)
    path.mkdir()
    (path/'config.json').write_text(json.dumps(conf),encoding='utf8')
    with (path/'boot.log').open('wb') as log:
        return subprocess.Popen([exe,'-config.file=config.json'],cwd=path,
            env={**{k:v for k,v in os.environ.items() if k.upper() in ('SYSTEMROOT','PATH','TEMP','TMP')},
                 'GOMAXPROCS':'2'},stdout=log,stderr=subprocess.STDOUT)


def stop(proc):
    if proc.poll() is None:
        proc.terminate()
        try:
            proc.wait(timeout=8)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait(timeout=5)


@contextmanager
def storage(tmp):
    th,tg,lh,lg,otlp,tm,lm = ports(7)
    def server(http,grpc):
        return dict(http_listen_address=HOST,grpc_listen_address=HOST,
                    http_listen_port=http,grpc_listen_port=grpc)
    def member(port):
        return dict(bind_addr=[HOST],bind_port=port,advertise_addr=HOST)
    tempo=dict(multitenancy_enabled=True,server=server(th,tg),memberlist=member(tm),usage_report=dict(reporting_enabled=False),
        compactor=dict(compaction=dict(block_retention=TRACE_RETENTION,compacted_block_retention='1h')),
        ingester=dict(lifecycler=dict(address=HOST,ring=dict(replication_factor=1))),
        distributor=dict(receivers=dict(otlp=dict(protocols=dict(http=dict(endpoint=f'{HOST}:{otlp}'))))),
        storage=dict(trace=dict(backend='local',wal=dict(path='wal'),local=dict(path='blocks'))))
    loki=dict(auth_enabled=True,server=server(lh,lg),analytics=dict(reporting_enabled=False),
        compactor=dict(working_directory='retention',retention_enabled=True,delete_request_store='filesystem',
                       compaction_interval='10m',retention_delete_delay='2h',retention_delete_worker_count=2),
        common=dict(instance_addr=HOST,path_prefix=(tmp/'loki'/'data').as_posix(),
            storage=dict(filesystem=dict(chunks_directory='chunks',rules_directory='rules')),
            replication_factor=1,ring=dict(kvstore=dict(store='inmemory'))),
        memberlist=member(lm),
        schema_config=dict(configs=[{'from':'2024-01-01','store':'tsdb','object_store':'filesystem',
            'schema':'v13','index':dict(prefix='index_',period='24h')}]),
        limits_config=dict(retention_period=LOG_RETENTION,reject_old_samples=True,reject_old_samples_max_age=LOG_RETENTION,
            allow_structured_metadata=True,otlp_config=dict(resource_attributes=dict(
            attributes_config=[dict(action='index_label',attributes=['job'])]))))
    with ExitStack() as stack:
        processes=[]
        for name,exe,config,digest in [
            ('tempo','tempo.exe',tempo,'9b5fbe2b6379ebecb7d0b7317c4e7a8df957cf97cdf814f1655ef70d96d2b94c'),
            ('loki','loki-windows-amd64.exe',loki,'eac5d6028500d36f83d5c2a2913e438eb61f2e383bdf26a277514d0bb1d64c25')]:
            path=tmp/name
            proc=child(exe,path,config,digest)
            stack.callback(stop,proc)
            processes.append((proc,path,f"http://{HOST}:{config['server']['http_listen_port']}"))
        deadline=time.monotonic()+100
        for proc,path,url in processes:
            while time.monotonic()<deadline:
                if proc.poll() is not None:
                    raise RuntimeError('Failed '+path.name+': '+(path/'boot.log').read_text(errors='replace')[-850:])
                try:
                    with LOCAL.open(url+'/ready',timeout=2) as response:
                        if response.status==200:
                            break
                except (URLError,TimeoutError):
                    pass
                time.sleep(.5)
            else:
                raise RuntimeError('Timeout '+path.name+': '+(path/'boot.log').read_text(errors='replace')[-850:])
        require_tenant(processes[0][2],processes[1][2])
        check_retention(processes[0][2],processes[1][2])
        print('STORAGE_POLICY_PASS missing_org=401,401 expired_log=400 trace_retention='+TRACE_RETENTION+' log_retention='+LOG_RETENTION,flush=True)
        yield processes[0][2],processes[1][2],f'http://{HOST}:{otlp}'
