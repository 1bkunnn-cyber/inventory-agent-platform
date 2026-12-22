"""Create a separate synthetic database. Never reset existing data or import external database dumps."""
import os, subprocess, shutil, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
DB = 'mms_portfolio_v2' if os.getenv('MMS_VERIFY') == '1' else 'mms_showcase_v2'

def query(statement, admin=False):
    cli = shutil.which('mysql') or r'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
    args = [cli, '--protocol=TCP', '-h127.0.0.1', '-u'+os.getenv('MMS_DB_USER','root'),
            '--default-character-set=utf8mb4','-BN']
    if not admin:
        args.append(DB)
    return subprocess.run(args,input=statement.encode(),stdout=subprocess.PIPE,check=True,
        env=dict(os.environ,MYSQL_PWD=os.environ['MMS_DB_PASSWORD'])).stdout.decode().strip()

def setup():
    if query(f"SELECT schema_name FROM information_schema.schemata WHERE schema_name='{DB}'",True):
        query('SELECT * FROM stock_reconciliation LIMIT 1')
        print('Existing demo database retained')
        return
    query(f"CREATE DATABASE {DB} CHARACTER SET utf8mb4",True)
    query((ROOT/'schema.sql').read_text(encoding='utf8'))
    query((ROOT/'seed.sql').read_text(encoding='utf8'))
    query((ROOT/'V2__consistency.sql').read_text(encoding='utf8'))
    print('Demo ready:',query('SELECT COUNT(*) FROM stock_reconciliation'))

if __name__ == '__main__':
    setup()
