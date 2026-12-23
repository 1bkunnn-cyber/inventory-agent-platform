"""Optional loopback-only Prometheus and Grafana check for the temporary trial instance."""
from contextlib import ExitStack, contextmanager
import base64
import json
import math
import os
from pathlib import Path
import secrets
import socket
import subprocess
import time
from urllib.parse import quote, urlparse
from urllib.request import Request
from urllib.error import URLError

OPS = Path(__file__).resolve().parent


def address():
    with socket.socket() as sock:
        sock.bind(('127.0.0.1',0))
        return '127.0.0.1:' + str(sock.getsockname()[1])


@contextmanager
def running(args, tmp, name, env):
    log = tmp / (name+'.txt')
    with log.open('wb') as output:
        process = subprocess.Popen(args,cwd=tmp,stdout=output,stderr=subprocess.STDOUT,env=env)
        try:
            yield process
        finally:
            if process.poll() is None:
                process.terminate()
                process.wait(timeout=15)


def verify(tmp, api, client, sample):
    prom = Path(os.environ['PROMETHEUS_HOME']).resolve()
    grafana = Path(os.environ['GRAFANA_HOME']).resolve()
    prometheus = address()
    ui = address()
    while ui == prometheus:
        ui = address()
    target = urlparse(api).netloc
    config = tmp/'scrape.yml'
    config.write_text('global: {scrape_interval: 1s, evaluation_interval: 1s}\n'
        + 'rule_files: [' + json.dumps((OPS/'rules.yml').as_posix()) + ']\n'
        + 'scrape_configs:\n  - job_name: mms\n    metrics_path: /actuator/prometheus\n'
        + '    static_configs:\n      - targets: ["'+target+'"]\n')
    password=secrets.token_hex(24)
    for directory in ('grafana-data','grafana-logs','plugins'):
        (tmp/directory).mkdir(exist_ok=True)
    env={k:v for k,v in os.environ.items() if not k.startswith(('GF_', 'MMS_', 'FLOW_', 'SPRING_'))}
    env.update(GF_SERVER_HTTP_ADDR='127.0.0.1',GF_SERVER_HTTP_PORT=ui.split(':')[1],
        GF_SECURITY_ADMIN_PASSWORD=password,GF_ANALYTICS_REPORTING_ENABLED='false',
        GF_ANALYTICS_CHECK_FOR_UPDATES='false',GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES='false',
        GF_PLUGINS_PREINSTALL_DISABLED='true',GF_PLUGINS_PLUGIN_ADMIN_ENABLED='false',
        GF_PATHS_DATA=str(tmp/'grafana-data'),GF_PATHS_LOGS=str(tmp/'grafana-logs'),
        GF_PATHS_PLUGINS=str(tmp/'plugins'),GF_PATHS_PROVISIONING=str(OPS/'grafana/provisioning'),
        MMS_PROM_URL='http://'+prometheus,MMS_BOARDS=str(OPS/'grafana/boards'))
    auth='Basic '+base64.b64encode(('admin:'+password).encode()).decode()
    def get(path):
        with client.open(Request('http://'+ui+'/api/'+path,headers={'Authorization':auth}),timeout=5) as r:
            return json.load(r)
    with ExitStack() as stack:
        p=stack.enter_context(running([prom/'prometheus.exe','--config.file='+str(config),
            '--storage.tsdb.path='+str(tmp/'tsdb'),'--web.listen-address='+prometheus],tmp,'prom',env))
        g=stack.enter_context(running([grafana/'bin/grafana.exe','server','--homepath='+str(grafana)],
                                      tmp,'grafana',env))
        error='not ready'
        for _ in range(75):
            if p.poll() is not None or g.poll() is not None:
                raise RuntimeError('Local monitor failed to start')
            try:
                panels=get('dashboards/uid/flow-recovery')['dashboard']['panels']
                sample()
                time.sleep(1.2)
                values=[]
                for panel in panels:
                    q=quote(panel['targets'][0]['expr'],safe='')
                    series=get('datasources/proxy/uid/mms-prom/api/v1/query?query='+q)['data']['result']
                    if not series or not all(math.isfinite(float(s['value'][1])) for s in series):
                        raise ValueError('Missing metric for '+panel['title'])
                    values.append(len(series))
                if len(values)!=6:
                    raise RuntimeError('Missing recovery panels')
                with client.open('http://'+prometheus+'/api/v1/rules',timeout=5) as response:
                    rules=[r for group in json.load(response)['data']['groups'] for r in group['rules']]
                if len(rules)!=13 or not all(r['health']=='ok' for r in rules):
                    raise ValueError('Rule health pending')
                print('MONITOR_PASS panels=6 live_series='+str(values)+' rules=13',flush=True)
                return
            except (URLError,ValueError,KeyError) as exc:
                error=str(exc)
                time.sleep(.6)
        raise RuntimeError('Monitoring check: '+error)
