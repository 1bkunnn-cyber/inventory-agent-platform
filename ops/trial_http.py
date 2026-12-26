"""Local trial HTTP checks for the ephemeral database created by mysql_probe.py."""
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import time
from urllib.error import HTTPError, URLError
from urllib.request import build_opener, ProxyHandler, Request
import trial_invite

APP = Path(__file__).resolve().parents[1] / 'material-management-system-app'
LOCAL = build_opener(ProxyHandler({}))


@contextmanager
def service(module, tmp, env, agent_args=()):
    jar, = (APP / module / 'target').glob('*-boot.jar')
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        port = sock.getsockname()[1]
    url = f'http://127.0.0.1:{port}'
    log = tmp / (module + '.log')
    with log.open('wb') as output:
        process = subprocess.Popen(['java', '-Xmx384m', '-XX:ActiveProcessorCount=2', *agent_args, '-jar', str(jar),
            '--server.address=127.0.0.1', f'--server.port={port}', '--spring.cloud.nacos.discovery.enabled=false',
            '--spring.cloud.sentinel.enabled=false', '--spring.cache.type=none', '--management.health.redis.enabled=false',
            '--management.endpoints.web.exposure.include=health,prometheus','--spring.jpa.hibernate.ddl-auto=none'], cwd=tmp, stdout=output, stderr=subprocess.STDOUT, env=env)
        try:
            for _ in range(120):
                if process.poll() is not None:
                    raise RuntimeError(module + ' startup failed')
                try:
                    with LOCAL.open(url + '/actuator/health', timeout=2) as response:
                        if json.load(response)['status'] == 'UP':
                            break
                except (URLError, TimeoutError):
                    pass
                time.sleep(.5)
            else:
                raise RuntimeError(module + ' readiness timeout')
            yield url + '/api'
        except Exception:
            lines = log.read_text(encoding='utf8', errors='replace').splitlines()
            for line in lines[-35:]:
                if 'Caused by:' in line or 'ERROR' in line or 'Exception:' in line:
                    print(line[:250].replace(env['MMS_DB_PASSWORD'], '***').replace(env['JWT_SECRET'], '***'))
            raise
        finally:
            if process.poll() is None:
                process.terminate()
                process.wait(timeout=20)


def call(url, token=None, body=None, method=None, expected=200):
    headers = {'Content-Type':'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    request = Request(url, data=None if body is None else json.dumps(body).encode(), headers=headers, method=method)
    try:
        response = LOCAL.open(request, timeout=60)
    except HTTPError as error:
        response = error
    with response:
        if response.status not in (expected if isinstance(expected, tuple) else (expected,)):
            raise RuntimeError(f'{request.method if method else request.get_method()} {url} HTTP {response.status}')
        return response.status, json.load(response)


def verify(tmp, port, password, mutate):
    env = {k:v for k,v in os.environ.items() if not k.startswith(('SPRING_', 'MMS_', 'FLOW_', 'JWT_'))}
    env.update(MMS_DB_PASSWORD=password, JWT_SECRET=secrets.token_hex(32), SPRING_DATASOURCE_USERNAME='probe',
        SPRING_DATASOURCE_URL=f'jdbc:mysql://127.0.0.1:{port}/probe_trial?allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=Asia/Shanghai',
        FLOW_DEMO_REGISTRATION='false')
    with service('mms-user-service', tmp, env) as api:
        signup = api + '/users/register'
        credentials = dict(password=secrets.token_hex(16), position='operator')
        call(signup, body=dict(credentials, username='missing'), expected=400)
        receipt, invalid = trial_invite.issue(1, mutate)
        trial_invite.revoke(receipt, mutate)
        call(signup, body=dict(credentials, username='revoked', inviteCode=invalid), expected=400)
        _, code = trial_invite.issue(1, mutate)
        def register(name):
            return call(signup, body=dict(credentials, username=name, inviteCode=code), expected=(200,400))
        with ThreadPoolExecutor(2) as pool:
            results = list(pool.map(register, ['one','two']))
        if sorted(s for s,_ in results) != [200,400]:
            raise RuntimeError('Single-use invitation violated')
        owner = next(r['data'] for s,r in results if s==200)
        _, second = trial_invite.issue(1, mutate)
        _, result = call(signup, body=dict(credentials, username='peer', inviteCode=second))
        peer = result['data']
        def login(account):
            return call(api + '/users/login', body=dict(credentials, username=account['username']))[1]['data']['token']
        admin, member = login(owner), login(peer)
    if os.getenv('FLOW_TRACE_CHECK')=='1':
        from trace_probe import traced
        if os.getenv('FLOW_COUNT_CHECK')!='1':
            raise ValueError('Enable FLOW_COUNT_CHECK for tracing')
        material=traced(tmp,env,service)
    else:
        material=service('mms-material-service',tmp,env)
    with material as api:
        api,live=api if isinstance(api,tuple) else (api,None)
        tenants = api + '/flow/tenants'
        if call(tenants, member)[1]:
            raise RuntimeError('Unexpected automatic team access')
        team = call(tenants, admin, {'name':'access-check'})[1]['id']
        if team != 1000:
            raise RuntimeError('Legacy tenant collision')
        base = api + f'/flow/{team}/'
        members = base + 'members'
        entry = dict(userId=peer['id'], role='MEMBER', org='HQ')
        call(members, admin, entry)
        remove = members + '/' + str(peer['id']) + '?revision=0'
        call(remove, member, method='DELETE', expected=403)
        doc = call(base+'documents', member, dict(requestId='open', type='TICKET', title='repair'))[1]
        call(remove, admin, method='DELETE', expected=409)
        call(base+'documents/'+str(doc['id'])+'/actions', member, dict(requestId='stop', action='CANCEL', version=1))
        call(remove, admin, method='DELETE')
        call(base+'documents', member, expected=403)
        call(members, admin, entry)
        call(remove, admin, method='DELETE', expected=409)
        call(members+'/history', member, expected=403)
        if [x['action'] for x in call(members+'/history', admin)[1]] != ['ADD','REMOVE','ADD','CREATE']:
            raise RuntimeError('Incorrect membership history')
        events=call(base+'events',admin)[1]
        if len(events)!=2 or {item['action'] for item in events}!={'CREATE','CANCEL'}:
            raise RuntimeError('Event history incomplete')
        call(base+'events',member,expected=403)
        if os.getenv('FLOW_AGENT_CHECK')=='1':
            import agent_value
            def evaluation_team(name):
                eval_team=call(tenants,admin,{'name':name})[1]['id']
                call(api+f'/flow/{eval_team}/members',admin,dict(entry,org='总部'))
                return eval_team
            agent_value.verify(api,admin,member,evaluation_team('business-eval'),call)
            if os.getenv('FLOW_QWEN_CHECK')=='1':
                qwen_team=evaluation_team('model-eval')
        if os.getenv('FLOW_SKIP_PAGE')!='1':
            import page_probe
            page_probe.measure(base, team, admin, member, peer['id'], mutate, LOCAL, call)
        if os.getenv('FLOW_COUNT_CHECK')=='1':
            import count_probe
            count_probe.verify(api,admin,member,peer['id'],base,call,mutate,live)
        if os.getenv('FLOW_DR_CHECK')=='1':
            import recovery_probe
            canary=recovery_probe.seed(base,admin,member,call)
        if os.getenv('FLOW_MONITOR_CHECK')=='1':
            import monitor_probe
            monitor_probe.verify(tmp,api,LOCAL,lambda:call(base+'documents/page',admin))
    if os.getenv('FLOW_QWEN_CHECK')=='1':
        if os.getenv('FLOW_AGENT_CHECK')!='1':
            raise ValueError('FLOW_QWEN_CHECK requires FLOW_AGENT_CHECK=1')
        import qwen_probe
        with qwen_probe.local(tmp) as settings:
            with service('mms-material-service',tmp,dict(env,**settings)) as api:
                agent_value.verify_qwen(api,admin,member,qwen_team,call)
    if os.getenv('FLOW_DR_CHECK')=='1':
        binary=Path(os.getenv('MYSQL_BIN',r'C:\Program Files\MySQL\MySQL Server 8.0\bin'))
        recovery_probe.drill(tmp,binary,port,password,canary,credentials,owner,peer,env,team)
    print('HTTP PASS single-use invite, login, grant, open-work guard, revoke, stale revision and history',flush=True)
