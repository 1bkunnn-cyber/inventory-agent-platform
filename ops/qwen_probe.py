"""Run a single local slot on the supplied Qwen3-1.7B fixture, no network downloads."""
from contextlib import contextmanager
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import time
from urllib.error import URLError
from urllib.request import build_opener, ProxyHandler, Request


@contextmanager
def local(tmp):
    home = Path(os.getenv('FLOW_QWEN_HOME', Path(__file__).resolve().parents[1]/'logs/llm')).resolve()
    model = home/'Qwen_Qwen3-1.7B-Q4_K_M.gguf'
    binary = home/'llama-server.exe'
    if not binary.is_file() or not model.is_file() or model.is_symlink() or model.stat().st_size!=1282439584:
        raise RuntimeError('Expected local llama-server and Qwen3-1.7B Q4_K_M. No automatic downloads.')
    with socket.socket() as sock:
        sock.bind(('127.0.0.1',0))
        port = sock.getsockname()[1]
    key = secrets.token_hex(32)
    url = f'http://127.0.0.1:{port}/v1'
    client = build_opener(ProxyHandler({}))
    env = {k:v for k,v in os.environ.items() if not k.startswith(('LLAMA_', 'MMS_', 'FLOW_', 'JWT_', 'MYSQL_'))}
    env.update(LLAMA_API_KEY=key)
    with (tmp/'qwen.log').open('wb') as log:
        proc = subprocess.Popen([binary,'-m',model,'--host','127.0.0.1','--port',str(port),
            '--alias','local-qwen3','--jinja','--reasoning','off','-ngl','0','-t','2','-tb','2',
            '-c','4096','-np','1'],stdout=log,stderr=subprocess.STDOUT,env=env,cwd=tmp)
        try:
            for _ in range(100):
                if proc.poll() is not None:
                    raise RuntimeError('Qwen server exited before readiness')
                try:
                    req=Request(url+'/models',headers={'Authorization':'Bearer '+key})
                    with client.open(req,timeout=3) as response:
                        if [x['id'] for x in json.load(response)['data']] == ['local-qwen3']:
                            break
                except (URLError,TimeoutError):
                    pass
                time.sleep(.5)
            else:
                raise RuntimeError('Qwen readiness timeout')
            print('VALUE_MODEL Qwen3-1.7B Q4_K_M CPU threads=2 slots=1',flush=True)
            yield dict(MMS_AI_URL=url+'/chat/completions',MMS_AI_MODEL='local-qwen3',
                       MMS_AI_KEY=key,MMS_AI_SYNTHETIC='true')
        finally:
            if proc.poll() is None:
                proc.terminate()
                proc.wait(timeout=20)
