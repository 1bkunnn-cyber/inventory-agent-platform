"""Encrypted logical snapshots for a quiesced FlowMind MySQL 8 database."""
import argparse
from contextlib import contextmanager
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import tempfile

from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
from cryptography.exceptions import InvalidTag

MAGIC = b'FLOWMIND-DB-1\n'
CHUNK = 1024 * 1024
IDENTIFIER = re.compile(r'[A-Za-z][A-Za-z0-9_]{0,63}')
REQUIRED = {'users','flow_tenant','flow_member','flow_member_audit','flow_grant_epoch',
            'flow_resource','flow_balance','flow_doc','flow_posting','flow_command',
            'flow_audit','flow_event','flow_inbox','flow_registration_invite',
            'fm_execution','fm_worker_job','fm_team','fm_team_task'}


def write_archive(stream, target, key, metadata):
    nonce = secrets.token_bytes(12)
    header = MAGIC + nonce
    encrypt = Cipher(algorithms.AES(key), modes.GCM(nonce)).encryptor()
    encrypt.authenticate_additional_data(header)
    with os.fdopen(os.open(target, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600), 'wb') as out:
        out.write(header)
        out.write(encrypt.update(json.dumps(metadata,sort_keys=True).encode()+b'\n'))
        while block := stream.read(CHUNK):
            out.write(encrypt.update(block))
        out.write(encrypt.finalize())
        out.write(encrypt.tag)
        out.flush()
        os.fsync(out.fileno())


@contextmanager
def open_archive(path, key):
    # No SQL is passed to the client until authentication of the complete stream.
    with path.open('rb') as src, tempfile.TemporaryFile(buffering=0) as sql:
        header = src.read(len(MAGIC)+12)
        size = os.fstat(src.fileno()).st_size - len(header) - 16
        if not header.startswith(MAGIC) or size <= 0:
            raise ValueError('Invalid archive')
        src.seek(-16,2)
        tag = src.read(16)
        src.seek(len(header))
        decrypt = Cipher(algorithms.AES(key),modes.GCM(header[-12:],tag)).decryptor()
        decrypt.authenticate_additional_data(header)
        while size:
            block = src.read(min(size, CHUNK))
            if not block:
                raise ValueError('Truncated archive')
            sql.write(decrypt.update(block))
            size -= len(block)
        sql.write(decrypt.finalize())
        sql.seek(0)
        metadata = json.loads(sql.readline(1024*1024))
        if not REQUIRED.issubset(metadata['counts']) or not IDENTIFIER.fullmatch(metadata['schema']):
            raise ValueError('Unexpected database metadata')
        yield metadata, sql


class Database:
    def __init__(self, binary_dir, port, user, password, schema):
        if not IDENTIFIER.fullmatch(schema) or not 1 <= port <= 65535 or not password:
            raise ValueError('Invalid connection parameters')
        self.bin = Path(binary_dir)
        self.schema = schema
        self.flags = ['--no-defaults','--protocol=TCP','--host=127.0.0.1',f'--port={port}',
                      '--user='+user,'--default-character-set=utf8mb4']
        self.env = {k:v for k,v in os.environ.items() if not k.startswith(('FLOW_', 'MMS_', 'MYSQL_', 'JWT_'))}
        self.env['MYSQL_PWD'] = password

    def command(self, program):
        return [self.bin/(program+('.exe' if os.name=='nt' else '')), *self.flags]

    def query(self, statement, server=False):
        result = subprocess.run([*self.command('mysql'),'--connect-timeout=8','-BN',*([] if server else [self.schema])],
            input=statement.encode(), capture_output=True, env=self.env, check=True, timeout=180)
        return result.stdout.decode().strip()

    def inspect(self):
        tables = self.query("""SELECT table_name,coalesce(engine,'VIEW') FROM information_schema.tables
            WHERE table_schema=database() ORDER BY table_name""").splitlines()
        objects = dict(line.split('\t') for line in tables)
        if not REQUIRED.issubset(objects) or any(not IDENTIFIER.fullmatch(x) for x in objects):
            raise ValueError('Missing FlowMind objects or unsafe identifiers')
        if set(objects.values()) - {'InnoDB','VIEW'}:
            raise ValueError('Non-transactional table')
        if self.query("""SELECT (SELECT count(*) FROM information_schema.triggers WHERE trigger_schema=database())
             +(SELECT count(*) FROM information_schema.events WHERE event_schema=database())
             +(SELECT count(*) FROM information_schema.routines WHERE routine_schema=database())""")!='0':
            raise ValueError('Custom stored objects require a separate recovery plan')
        counts = self.query(' UNION ALL '.join(f"SELECT '{t}',count(*) FROM {t}" for t in objects if objects[t]=='InnoDB'))
        views = sorted(t for t in objects if objects[t]=='VIEW')
        for view in views:
            self.query(f'SELECT 1 FROM {view} LIMIT 0')
        if self.query("""SELECT count(*) FROM information_schema.statistics WHERE table_schema=database()
            AND table_name='flow_event' AND index_name='ix_event_failed_page'""")=='0':
            raise ValueError('Missing V20 event index')
        return {'counts':dict(line.split('\t') for line in counts.splitlines()), 'views':views}

    def reconcile(self):
        # V21 snapshots have neither table. A partial V22 migration is never safe to accept.
        count_tables = self.query("""SELECT count(*) FROM information_schema.tables
            WHERE table_schema=database() AND engine='InnoDB'
            AND table_name IN ('flow_stock_count','flow_adjustment')""")
        if count_tables not in ('0','2'):
            raise ValueError('Incomplete stock count migration')
        adjustment = """+coalesce((SELECT sum(a.delta) FROM flow_adjustment a
            WHERE a.tenantId=r.tenantId AND a.resourceId=r.id),0)""" if count_tables=='2' else ''
        checks = {
            'stock': f"""SELECT count(*) FROM flow_resource r LEFT JOIN flow_balance b
              ON b.tenantId=r.tenantId AND b.resourceId=r.id WHERE r.kind='STOCK' AND
              (b.opening IS NULL OR r.total<>b.opening+coalesce((SELECT sum(delta) FROM flow_posting p
              WHERE p.tenantId=r.tenantId AND p.resourceId=r.id),0){adjustment}
              OR r.reserved<>coalesce((SELECT sum(d.quantity+coalesce((SELECT sum(p.delta) FROM flow_posting p
              WHERE p.tenantId=d.tenantId AND p.documentId=d.id),0)) FROM flow_doc d WHERE d.tenantId=r.tenantId
              AND d.resourceId=r.id AND d.type='STOCK' AND d.status IN ('PENDING','APPROVED')),0))""",
            'posting': """SELECT count(*) FROM flow_posting p LEFT JOIN flow_doc d
              ON d.id=p.documentId AND d.tenantId=p.tenantId AND d.resourceId=p.resourceId
              LEFT JOIN flow_audit a ON a.tenantId=p.tenantId AND a.documentId=p.documentId
              AND a.version=p.version AND a.action='COMPLETE' WHERE d.id IS NULL OR a.id IS NULL""",
            'outbox': """SELECT count(*) FROM flow_audit a LEFT JOIN flow_event e
              ON a.id=e.id AND a.documentId=e.documentId AND a.tenantId=e.tenantId WHERE e.id IS NULL""",
            'events': """SELECT count(*) FROM flow_event e LEFT JOIN flow_audit a
              ON a.id=e.id AND a.documentId=e.documentId AND a.tenantId=e.tenantId WHERE a.id IS NULL""",
            'membership': """SELECT count(*) FROM flow_member m LEFT JOIN flow_tenant t ON m.tenantId=t.id
              LEFT JOIN users u ON m.userId=u.id WHERE t.id IS NULL OR u.id IS NULL""",
            'worker': """SELECT count(*) FROM fm_worker_job j LEFT JOIN fm_execution e
              ON j.uid=e.uid WHERE e.uid IS NULL""",
        }
        if count_tables=='2':
            checks['count'] = """SELECT count(*) FROM flow_stock_count c
                LEFT JOIN flow_resource r ON r.tenantId=c.tenantId AND r.id=c.resourceId AND r.kind='STOCK'
                LEFT JOIN flow_adjustment a ON a.countId=c.id AND a.tenantId=c.tenantId AND a.resourceId=c.resourceId
                WHERE r.id IS NULL OR (c.status='APPROVED' AND
                    (c.counted IS NULL OR c.counted<c.bookReserved OR c.reviewerId IS NULL
                     OR c.counterId=c.reviewerId OR c.reviewedAt IS NULL
                     OR c.counted-c.bookTotal<>coalesce(a.delta,0)))"""
            checks['adjustment'] = """SELECT count(*) FROM flow_adjustment a
                LEFT JOIN flow_stock_count c ON c.id=a.countId AND c.tenantId=a.tenantId AND c.resourceId=a.resourceId
                WHERE c.id IS NULL OR c.status<>'APPROVED' OR a.delta=0 OR a.delta<>c.counted-c.bookTotal"""
        for label,statement in checks.items():
            if self.query(statement)!='0':
                raise ValueError('Inconsistent '+label)

    def snapshot(self, path, key):
        if path.exists():
            raise FileExistsError(path)
        state = self.inspect()
        self.reconcile()
        metadata = dict(state, schema=self.schema, source=self.query('SELECT @@server_uuid'),
                        utc=datetime.now(timezone.utc).isoformat())
        args = [*self.command('mysqldump'),'--single-transaction','--quick','--no-tablespaces',
                '--skip-add-drop-table','--skip-triggers','--hex-blob','--set-gtid-purged=OFF',
                '--skip-add-locks','--skip-dump-date', self.schema]
        with tempfile.TemporaryDirectory(dir=path.parent) as directory:
            partial = Path(directory)/'sealed'
            with subprocess.Popen(args, stdout=subprocess.PIPE, env=self.env) as proc:
                try:
                    write_archive(proc.stdout,partial,key,metadata)
                finally:
                    proc.stdout.close()
                if proc.wait():
                    raise RuntimeError('mysqldump failed')
            if self.inspect()!=state:
                raise ValueError('Database changed during snapshot. Stop writers.')
            with open_archive(partial,key) as (saved,sql):
                if saved!=metadata or not sql.read(1):
                    raise ValueError('Invalid snapshot')
            os.link(partial,path)  # Atomic publication, never replace an existing backup.
        return metadata

    def restore(self, path, key):
        with open_archive(path,key) as (metadata,sql):
            if self.schema!=metadata['schema']:
                raise ValueError('Schema mismatch')
            if self.query('SELECT @@server_uuid',True)==metadata['source']:
                raise ValueError('Restore requires a different server')
            # CREATE without IF NOT EXISTS makes a concurrent/previous restore fail closed.
            self.query(f'CREATE DATABASE {self.schema} CHARACTER SET utf8mb4',True)
            subprocess.run([*self.command('mysql'),'--binary-mode','--local-infile=0',self.schema],
                           stdin=sql, env=self.env, stdout=subprocess.DEVNULL, check=True)
            state=self.inspect()
            if any(state[k]!=metadata[k] for k in state):
                raise ValueError('Restored inventory differs')
            self.reconcile()
            return metadata


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action',choices=['backup','verify','restore','check'])
    parser.add_argument('--file',type=Path)
    parser.add_argument('--schema',default='portfolio')
    parser.add_argument('--port',type=int)
    parser.add_argument('--user',default='mms')
    args=parser.parse_args()
    if args.action!='check':
        if not args.file:
            parser.error('--file is required')
        key=bytes.fromhex(os.environ['FLOW_BACKUP_KEY'])
        if len(key)!=32:
            parser.error('Expected a 32-byte random hex key')
    if args.action=='verify':
        with open_archive(args.file,key) as (info,_):
            print('Authenticated snapshot',info['utc'],len(info['counts']),'tables')
        return
    if not args.port:
        parser.error('Explicit loopback --port required')
    db=Database(os.environ['MYSQL_BIN'],args.port,args.user,os.environ['MMS_DB_PASSWORD'],args.schema)
    if args.action=='check':
        db.inspect()
        db.reconcile()
        print('Reconciliation passed')
    else:
        info=(db.snapshot if args.action=='backup' else db.restore)(args.file,key)
        print(args.action,info['utc'],len(info['counts']),'tables')


if __name__=='__main__':
    try:
        main()
    except (InvalidTag,ValueError,KeyError,OSError,RuntimeError,subprocess.SubprocessError) as error:
        raise SystemExit('Recovery operation rejected: '+type(error).__name__) from None
