"""Windows local MySQL 8 probe. No access to the default MySQL instance."""
import io
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess as sp
import tempfile
import time
import zipfile
import trial_invite

ROOT = Path(__file__).resolve().parents[1]
BIN = Path(os.getenv('MYSQL_BIN', r'C:\Program Files\MySQL\MySQL Server 8.0\bin'))
APP = Path('material-management-system-app')
TEST = APP / 'mms-material-service/src/test/java/org/mms/flow/FlowMysqlBenchmarkTest.java'


def verify(tmp, port):
    password = secrets.token_hex(24)
    init = tmp / 'local.sql'
    init.write_text(f"ALTER USER 'root'@'localhost' IDENTIFIED BY '{password}';\n")
    daemon = [BIN/'mysqld.exe', '--no-defaults', f'--datadir={tmp / "data"}',
              '--mysqlx=OFF', '--bind-address=127.0.0.1', f'--port={port}', '--console']
    sp.run([*daemon, '--initialize-insecure'], check=True)
    process = sp.Popen([*daemon, f'--init-file={init}'])
    client = ['--no-defaults', '--protocol=TCP', '--host=127.0.0.1', f'--port={port}', '-uroot']
    env = dict(os.environ, MYSQL_PWD=password)

    def sql(script, schema=None, check=True):
        args = [BIN/'mysql.exe', *client, '--default-character-set=utf8mb4', '-BN']
        return sp.run(args + ([schema] if schema else []), input=script.encode(),
                      env=env, capture_output=True, check=check)

    try:
        for _ in range(50):
            if process.poll() is not None:
                raise RuntimeError('Probe MySQL stopped')
            if not sql('SELECT 1', check=False).returncode:
                break
            time.sleep(.3)
        print('MySQL', sql('SELECT VERSION()').stdout.decode().strip(), flush=True)
        sql(f"CREATE USER 'probe'@'localhost' IDENTIFIED BY '{password}'")
        scripts = sorted((ROOT/'demo').glob('V*__*.sql'), key=lambda f:int(f.name[1:].split('_')[0]))
        schemas = ('trial', 'new') if os.getenv('FLOW_PROBE_CURRENT_ONLY')=='1' else ('trial','old','new')
        if os.getenv('FLOW_TRIAL_ONLY')=='1':
            if os.getenv('FLOW_HTTP_CHECK')!='1':
                raise ValueError('FLOW_TRIAL_ONLY requires FLOW_HTTP_CHECK=1')
            schemas = ('trial',)
        for name in schemas:
            schema = 'probe_' + name
            sql(f'CREATE DATABASE {schema} CHARACTER SET utf8mb4; GRANT ALL ON {schema}.* TO probe@localhost')
            files = [ROOT/'demo/schema.sql', *scripts]
            if name != 'trial':
                files.insert(1, ROOT/'demo/seed.sql')
                files.insert(files.index(ROOT/'demo/V7__flow.sql')+1, ROOT/'demo/flow_seed.sql')
            else:
                files.insert(files.index(ROOT/'demo/V7__flow.sql')+1, ROOT/'demo/trial.sql')
            for path in files:
                if name == 'old' and path.name.startswith(('V18','V19','V20','V22')):
                    continue
                sql(path.read_text(encoding='utf8'), schema)
            if name == 'trial':
                def mutate(statement):
                    if sql(statement, schema).stdout.strip() != b'1':
                        raise RuntimeError('Unexpected invite row count')
                receipt, _ = trial_invite.issue(24, mutate)
                trial_invite.revoke(receipt, mutate)
                if sql('SELECT COUNT(*) FROM flow_registration_invite WHERE revokedAt IS NOT NULL', schema).stdout.strip() != b'1':
                    raise RuntimeError('Invite revocation missing')
                print('Invite issue and revoke passed', flush=True)
                for table in ('users','flow_tenant','flow_resource','flow_member'):
                    if sql('SELECT COUNT(*) FROM '+table, schema).stdout.strip() != b'0':
                        raise RuntimeError('Unexpected trial fixtures in '+table)
                if os.getenv("FLOW_HTTP_CHECK") == "1":
                    import trial_http
                    trial_http.verify(tmp, port, password, mutate)
                    continue
                first = sql("INSERT INTO flow_tenant(name,creator) VALUES ('trial',1); SELECT LAST_INSERT_ID()", schema)
                if first.stdout.strip() != b'1000':
                    raise RuntimeError('Legacy tenant collision')
                print('Trial is empty, first tenant 1000', flush=True)
                continue
            if name == 'new':
                upgrade = (ROOT/'demo/V22__count.sql').read_text(encoding='utf8')
                downgrade = (ROOT/'demo/U22__count.sql').read_text(encoding='utf8')
                sql(downgrade, schema)
                if sql("""SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()
                        AND table_name IN ('flow_stock_count','flow_adjustment')""", schema).stdout.strip()!=b'0':
                    raise RuntimeError('Unexpected V22 objects after rollback')
                sql(upgrade, schema)
                sql(upgrade, schema)
                # The failed CHECK aborts this client. Its uncommitted fixture rolls back at disconnect.
                guarded = sql("""START TRANSACTION;
                    INSERT INTO flow_stock_count(tenantId,resourceId,counterId,requestId,bookTotal,bookReserved,
                        postingId,adjustmentId) VALUES (1,1,1,'rollback-test',100,0,0,0);
                    """ + downgrade, schema, False)
                if not guarded.returncode or b'3819' not in guarded.stderr:
                    raise RuntimeError('Unsafe V22 downgrade')
                if sql('SELECT COUNT(*) FROM flow_stock_count',schema).stdout.strip()!=b'0':
                    raise RuntimeError('Unexpected count fixture after rollback')
                print('V22 rollback, reapply and nonempty downgrade guard passed',flush=True)
                sql('CREATE DATABASE probe_delivery; GRANT ALL ON probe_delivery.* TO probe@localhost')
                for table in ('users','flow_member','flow_tenant','flow_doc','flow_audit','flow_event','flow_inbox'):
                    sql(f'CREATE TABLE probe_delivery.{table} LIKE probe_new.{table}')
            source = ROOT
            if name == 'old':
                source = tmp/'baseline'
                archive = sp.check_output(['git','archive','--format=zip','10dc979',str(APP)], cwd=ROOT)
                zipfile.ZipFile(io.BytesIO(archive)).extractall(source)
                shutil.copyfile(ROOT/TEST, source/TEST)
            result = sp.run(['mvn.cmd','-o','-q','-f',str(APP/'pom.xml'),'-pl','mms-material-service',
                             '-am','test','-Dtest=FlowMysqlBenchmarkTest'+(',FlowMysqlAccessTest,DeliveryMysqlTest,StudioMysqlLeaseTest,StudioCrashMysqlTest' if name=='new' else ''),'-Dsurefire.failIfNoSpecifiedTests=false'],
                            cwd=source, env=dict(os.environ,FLOW_PROBE_PORT=str(port),
                            FLOW_PROBE_SCHEMA=schema,FLOW_PROBE_SECRET=password), stdout=sp.PIPE)
            if result.returncode:
                print(ascii(result.stdout.decode(errors='replace')[:2400]))
                result.check_returncode()
            if name=='new':
                race = next(line for line in result.stdout.splitlines() if line.startswith(b'ACCESS_RACE '))
                print(race.decode(),flush=True)
                for prefix in (b'DELIVERY_PROBE',b'LEASE_PROBE'):
                    markers = [line for line in result.stdout.splitlines() if line.startswith(prefix)]
                    if len(markers)!=1:
                        raise RuntimeError('Missing recovery result: '+prefix.decode())
                    print(markers[0].decode(),flush=True)
                sql((ROOT/'demo/U20__paging.sql').read_text(),schema)
                sql((ROOT/'demo/V20__paging.sql').read_text(),schema)
                print('V20 rollback and reapply passed',flush=True)
            samples = sorted(int(line.split()[1]) for line in result.stdout.splitlines() if line.startswith(b'PROBE_NS '))
            if len(samples) != 100:
                raise RuntimeError('Probe did not run')
            print(name,'p50/p95 ms',samples[49]/1e6,samples[94]/1e6,flush=True)
            for _ in range(2):
                sql((ROOT/'demo/V18__fulfillment.sql').read_text(), schema)
            count = sql('SELECT COUNT(*) FROM flow_posting',schema).stdout.strip()
            if count != (b'20' if name=='old' else b'21'):
                raise RuntimeError('Posting count mismatch')
            undo = sql((ROOT/'demo/U18__fulfillment.sql').read_text(),schema,False)
            if name=='old':
                undo.check_returncode()
            elif not undo.returncode or b'3819' not in undo.stderr:
                raise RuntimeError('Expected downgrade guard')
            print(name,'migration and downgrade checks passed',flush=True)
    except sp.CalledProcessError as exc:
        if exc.stderr:
            print(exc.stderr.decode(errors='replace').replace(password,'***'))
        raise
    finally:
        if process.poll() is None:
            sp.run([BIN/'mysqladmin.exe', *client, 'shutdown'], env=env, timeout=30)
            process.wait(timeout=30)


if __name__ == '__main__':
    with tempfile.TemporaryDirectory(prefix='flow-probe-') as directory:
        with socket.socket() as listener:
            listener.bind(('127.0.0.1', 0))
            port = listener.getsockname()[1]
        verify(Path(directory), port)
