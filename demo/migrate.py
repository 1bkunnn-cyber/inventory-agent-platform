"""Local-only migration runner for existing synthetic V2 databases."""
import re
from db import query, ROOT, DB

def migrate():
    assert DB in ('mms_portfolio_v2','mms_showcase_v2')
    for line in (ROOT/'V3__indexes.sql').read_text(encoding='utf8').splitlines():
        if not line.strip() or line.startswith('--'):
            continue
        name,table = re.fullmatch(r'CREATE INDEX (\w+) ON (\w+)\(.+\);',line.strip()).groups()
        if not query(f"SELECT 1 FROM information_schema.statistics WHERE table_schema=database() AND table_name='{table}' AND index_name='{name}' LIMIT 1"):
            query(line)
    query((ROOT/'V4__events.sql').read_text(encoding='utf8'))
    query((ROOT/'V5__requests.sql').read_text(encoding='utf8'))
    query((ROOT/'V6__agent.sql').read_text(encoding='utf8'))
    print('V6 ready:', DB)

if __name__=='__main__':
    migrate()
