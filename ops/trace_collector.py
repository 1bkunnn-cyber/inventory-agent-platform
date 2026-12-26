"""Local-only Collector for sanitized trace and log records from trace_probe."""
from contextlib import contextmanager
from hashlib import sha256
import json
import os
import re
from pathlib import Path
import socket
import subprocess
import time
from urllib.parse import urlsplit

EXE = Path(__file__).resolve().parents[1] / 'logs/tools/trace-stack/otelcol-contrib.exe'
SHA256 = '9281b3cb10f3788a44293819c77e251beb53d7024c55f9ebbc31ffccc1e49b50'


def exporter(url):
    port = urlsplit(url).port
    if not port or url != f'http://127.0.0.1:{port}':
        raise ValueError('Expected a local OTLP endpoint')
    # Return export errors directly to the probe and avoid delayed flush at shutdown.
    return {'endpoint': url, 'compression': 'none', 'timeout': '5s',
            'sending_queue': {'enabled': False}, 'retry_on_failure': {'enabled': False}}


@contextmanager
def collector(tmp, tempo_otlp_http_url, loki_url, tenant):
    if not re.fullmatch(r'fm-[1-9][0-9]*',tenant):
        raise ValueError('Invalid tenant')
    digest = sha256()
    with EXE.open('rb') as binary:
        while block := binary.read(1024 * 1024):
            digest.update(block)
    if digest.hexdigest() != SHA256:
        raise ValueError('Unexpected Collector build')
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        addr = sock.getsockname()
    listener = f'{addr[0]}:{addr[1]}'
    logs = exporter(loki_url)
    logs['endpoint'] += '/otlp'
    config = {
        'receivers': {'otlp': {'protocols': {'http': {'endpoint': listener}}}},
        'processors': {'resource': {'attributes': [
            {'key': 'job', 'value': 'flowmind', 'action': 'upsert'}]}},
        'exporters': {'otlphttp/tempo': exporter(tempo_otlp_http_url), 'otlphttp/loki': logs},
        'service': {'telemetry': {'metrics': {'level': 'none'}}, 'pipelines': {
            'traces': {'receivers': ['otlp'], 'exporters': ['otlphttp/tempo']},
            'logs': {'receivers': ['otlp'], 'processors': ['resource'], 'exporters': ['otlphttp/loki']}
        }}
    }
    for target in config['exporters'].values():
        target['headers']={'X-Scope-OrgID':tenant}
    cfg = Path(tmp).resolve() / 'collector.yaml'
    cfg.write_text(json.dumps(config), encoding='utf8')
    env = {k: v for k, v in os.environ.items() if k.upper() in
           ('SYSTEMROOT', 'TEMP', 'TMP', 'WINDIR', 'PATH')}
    env['GOMEMLIMIT'] = '128MiB'
    env['GOMAXPROCS'] = '2'
    with (cfg.parent / 'collector.log').open('wb') as out:
        proc = subprocess.Popen([EXE, '--config', cfg], cwd=cfg.parent, env=env,
                                stdout=out, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 40
            while time.monotonic() < deadline:
                if proc.poll() is not None:
                    raise RuntimeError(f'Collector exited with {proc.returncode}')
                try:
                    with socket.create_connection(addr, timeout=.5):
                        break
                except OSError:
                    time.sleep(.2)
            else:
                raise RuntimeError('Collector readiness timed out')
            yield 'http://' + listener
            if proc.poll() is not None:
                raise RuntimeError('Collector exited during trace collection')
        finally:
            if proc.poll() is None:
                proc.terminate()
                try:
                    proc.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait(timeout=10)
