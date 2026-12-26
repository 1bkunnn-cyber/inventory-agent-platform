"""Destructive failure cases confined to two disposable MySQL instances."""
from contextlib import contextmanager
import os
import secrets
import socket
import subprocess
import time

from recovery import Database, InvalidTag, open_archive


@contextmanager
def destination(tmp, binary, schema):
    home=tmp/'restore'
    home.mkdir()
    with socket.socket() as sock:
        sock.bind(('127.0.0.1',0))
        port=sock.getsockname()[1]
    password=secrets.token_hex(32)
    init=home/'init.sql'
    init.write_text(f"ALTER USER 'root'@'localhost' IDENTIFIED BY '{password}';\n")
    args=[binary/'mysqld.exe','--no-defaults',f'--datadir={home/"data"}','--mysqlx=OFF',
          '--bind-address=127.0.0.1',f'--port={port}','--console']
    subprocess.run([*args,'--initialize-insecure'],check=True)
    process=subprocess.Popen([*args,f'--init-file={init}'])
    db=Database(binary,port,'root',password,schema)
    try:
        for _ in range(80):
            if process.poll() is not None:
                raise RuntimeError('Recovery database startup failed')
            try:
                if db.query('SELECT 1',True)=='1':
                    break
            except subprocess.CalledProcessError:
                time.sleep(.3)
        else:
            raise RuntimeError('Recovery database readiness timeout')
        yield db,port
    finally:
        if process.poll() is None:
            try:
                subprocess.run([binary/'mysqladmin.exe','--no-defaults','--protocol=TCP','-h127.0.0.1',
                    f'--port={port}','-uroot','shutdown'],env=db.env,check=True,timeout=30)
                process.wait(timeout=30)
            finally:
                if process.poll() is None:
                    process.terminate()
                    process.wait(timeout=15)


def lose_response(url, actor, command, call):
    """One-shot loopback relay. Close downstream only after upstream commits."""
    import http.client
    import http.server
    import json
    from concurrent.futures import ThreadPoolExecutor

    class Relay(http.server.BaseHTTPRequestHandler):
        def do_POST(self):
            body=json.loads(self.rfile.read(int(self.headers['Content-Length'])))
            self.server.upstream=call(url,actor,body)
            self.close_connection=True

    with http.server.HTTPServer(('127.0.0.1',0),Relay) as relay, ThreadPoolExecutor(1) as pool:
        relay.timeout=10
        task=pool.submit(relay.handle_request)
        client=http.client.HTTPConnection('127.0.0.1',relay.server_port,timeout=65)
        try:
            client.request('POST','/',json.dumps(command))
            client.getresponse()
            raise RuntimeError('Expected a lost response')
        except http.client.RemoteDisconnected:
            task.result(timeout=10)
            if getattr(relay,'upstream',(None,))[0]!=200:
                raise RuntimeError('Upstream did not commit')
        finally:
            client.close()


def seed(base, admin, member, call):
    stock=call(base+'resources',admin,dict(name='recovery-canary',kind='STOCK',total=40))[1]['id']
    doc=call(base+'documents',member,dict(requestId='dr-open',title='recovery-canary',type='STOCK',
        resourceId=stock,quantity=8))[1]
    path='documents/'+str(doc['id'])+'/actions'
    call(base+path,admin,dict(requestId='dr-approve',action='APPROVE',version=1))
    command=dict(requestId='dr-batch',version=2,action='COMPLETE',quantity=3)
    receipt=base+'commands/receipt?documentId='+str(doc['id'])
    if call(receipt,admin,command)[1]!={'status':'UNKNOWN'}:
        raise RuntimeError('Premature receipt')
    lose_response(base+path,admin,command,call)
    saved=call(receipt,admin,command)[1]
    if (saved['status'],saved['documentId'],saved['version'],saved['action'])!=('COMMITTED',doc['id'],3,'COMPLETE'):
        raise RuntimeError('Missing committed receipt')
    if call(receipt,member,command)[1]!={'status':'UNKNOWN'}:
        raise RuntimeError('Receipt leaked to another user')
    for endpoint in (receipt,base+path):
        call(endpoint,admin,dict(command,quantity=4),expected=409)
    result=call(base+path,admin,command)[1]
    if call(receipt,admin,command)[1]!=saved:
        raise RuntimeError('Replay changed audit')
    print('LOST_RESPONSE_PASS upstream=200 downstream=disconnected receipt=COMMITTED changed_quantity=409 other_actor=UNKNOWN',flush=True)
    if result['fulfilled']!=3:
        raise RuntimeError('Partial issue unavailable')
    return stock,path,command


def drill(tmp,binary,port,password,canary,credentials,owner,peer,env,team):
    from trial_http import service,call
    source=Database(binary,port,'root',password,'probe_trial')
    archive=tmp/'snapshot.fmb'
    key=secrets.token_bytes(32)
    started=time.monotonic()
    info=source.snapshot(archive,key)
    elapsed=time.monotonic()-started
    print('DR_SNAPSHOT tables=%d views=%d documents=%s bytes=%d seconds=%.2f'%(
        len(info['counts']),len(info['views']),info['counts']['flow_doc'],archive.stat().st_size,elapsed),flush=True)
    for wrong in (True,False):
        damaged=tmp/'broken.fmb'
        if not wrong:
            data=bytearray(archive.read_bytes())
            data[len(data)//2]^=1
            damaged.write_bytes(data)
        try:
            with open_archive(archive if wrong else damaged,secrets.token_bytes(32) if wrong else key):
                raise RuntimeError('Unauthenticated snapshot accepted')
        except InvalidTag:
            pass
    try:
        source.restore(archive,key)
        raise RuntimeError('Same instance restore accepted')
    except ValueError as denied:
        if 'different server' not in str(denied):
            raise
    # A committed marker newer than the backup must not appear in a snapshot-only recovery.
    source.query("INSERT INTO flow_tenant(name,creator) VALUES ('after-snapshot',1)")
    start=time.monotonic()
    with destination(tmp,binary,source.schema) as (restored,new_port):
        restore_start=time.monotonic()
        restored.restore(archive,key)
        reload_time=time.monotonic()-restore_start
        if restored.query("SELECT COUNT(*) FROM flow_tenant WHERE name='after-snapshot'")!='0':
            raise RuntimeError('Wrong snapshot boundary')
        try:
            restored.restore(archive,key)
            raise RuntimeError('Existing schema overwritten')
        except subprocess.CalledProcessError:
            pass
        stock,path,command=canary
        restored.query(f"UPDATE flow_resource SET total=total+1 WHERE id={stock}")
        try:
            restored.reconcile()
            raise RuntimeError('Balance corruption missed')
        except ValueError as error:
            if str(error)!='Inconsistent stock':
                raise
        restored.query(f"UPDATE flow_resource SET total=total-1 WHERE id={stock}")
        restored.reconcile()
        secret=secrets.token_hex(32)
        restored.query(f"CREATE USER 'probe'@'localhost' IDENTIFIED BY '{secret}'; GRANT ALL ON probe_trial.* TO probe@localhost",True)
        fresh=dict(env,JWT_SECRET=secrets.token_hex(32),MMS_DB_PASSWORD=secret,
                   SPRING_DATASOURCE_URL=env['SPRING_DATASOURCE_URL'].replace(f':{port}/',f':{new_port}/'))
        with service('mms-user-service',tmp,fresh) as api:
            def login(account):
                return call(api+'/users/login',body=dict(credentials,username=account['username']))[1]['data']['token']
            admin,member=login(owner),login(peer)
        with service('mms-material-service',tmp,fresh) as api:
            base=api+f'/flow/{team}/'
            call(base+'members/history',member,expected=403)
            replay=call(base+path,admin,command)[1]
            if replay['fulfilled']!=3 or replay['version']!=3:
                raise RuntimeError('Replay changed issued units')
            ledger=base+f'resources/{stock}/ledger'
            def check(reserved):
                data=call(ledger,admin)[1]
                b=data['balance']
                if not (b['expected']==b['total']==37 and b['reserved']==b['expectedReserved']==reserved
                        and [x['delta'] for x in data['entries']]==[-3]):
                    raise RuntimeError('Restored ledger mismatch')
            check(5)
            call(base+path,member,dict(requestId='dr-close',action='CANCEL',version=3))
            check(0)
            if os.getenv('FLOW_COUNT_CHECK')=='1':
                import count_probe
                count_probe.verify_restored(api,admin,member,call)
            restored.reconcile()
            print('DR_RESTORE reload_checks_s=%.2f fresh_instance_to_http_s=%.2f post_snapshot_marker_lost=1'%(
                reload_time,time.monotonic()-start),flush=True)
            print('DR_PASS wrong_key tamper same_instance existing_schema imbalance fresh_login permission replay cancellation total=37 reserved=0 postings=1',flush=True)
