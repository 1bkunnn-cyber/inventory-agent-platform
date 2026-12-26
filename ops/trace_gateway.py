"""Run the packaged Spring Cloud Gateway against the isolated material API."""
from contextlib import contextmanager
import json
from pathlib import Path
import socket
import subprocess
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import ProxyHandler, build_opener


@contextmanager
def gateway(tmp, env, api, agent_args):
    target = urlsplit(api)
    if not target.port or api != f'http://127.0.0.1:{target.port}/api':
        raise ValueError('Expected a loopback trial API')
    jar, = (Path(__file__).resolve().parents[1] / 'material-management-system-app'
            / 'mms-gateway' / 'target').glob('*-boot.jar')
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        port = sock.getsockname()[1]
    url = f'http://127.0.0.1:{port}'
    local = build_opener(ProxyHandler({}))
    # Use the Compose discovery mechanism and the gateway's own auth and route filters.
    child = {k: v for k, v in env.items()
             if not k.startswith(('MMS_', 'MYSQL_', 'SPRING_', 'FLOW_'))}
    child['SPRING_APPLICATION_JSON'] = json.dumps({
        'spring.cloud.discovery.client.simple.instances': {
            'mms-material-service': [{'uri': api.removesuffix('/api')}]
        }
    })
    args = ['java', '-Xmx256m', '-XX:ActiveProcessorCount=2', *agent_args, '-jar', str(jar),
            '--server.address=127.0.0.1', f'--server.port={port}',
            '--spring.cloud.nacos.discovery.enabled=false', '--spring.cloud.sentinel.enabled=false',
            '--management.endpoints.web.exposure.include=health']
    with (tmp / 'trace-gateway.log').open('wb') as output:
        process = subprocess.Popen(args, cwd=tmp, env=child, stdout=output, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 100
            while time.monotonic() < deadline:
                if process.poll() is not None:
                    raise RuntimeError('Gateway startup failed')
                try:
                    with local.open(url + '/actuator/health', timeout=2) as response:
                        if json.load(response)['status'] == 'UP':
                            break
                except (URLError, TimeoutError):
                    pass
                time.sleep(.5)
            else:
                raise RuntimeError('Gateway readiness timeout')
            try:
                with local.open(url + '/api/flow/tenants', timeout=10):
                    raise RuntimeError('Gateway allowed unauthenticated access')
            except HTTPError as denied:
                with denied:
                    if denied.code != 401 or json.load(denied).get('code') != 401:
                        raise RuntimeError('Expected a gateway authorization challenge') from None
            yield url + '/api'
        finally:
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=20)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=10)
