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
    for script in ('V7__flow.sql','flow_seed.sql','V8__harness.sql','V9__studio.sql','V10__workers.sql','V11__ledger.sql','V12__planning.sql','V13__team.sql','V14__profiles.sql','V15__fair.sql','V16__mcp.sql','V17__routes.sql','V18__fulfillment.sql','V19__access.sql'):
        if script=='flow_seed.sql' and query("SELECT 1 FROM flow_tenant WHERE id=1"):
            continue
        if script=='V11__ledger.sql' and query("SHOW TABLES LIKE 'flow_posting'"):
            continue
        query((ROOT/script).read_text(encoding='utf8'))
    for line in (ROOT/'V20__paging.sql').read_text(encoding='utf8').splitlines():
        if not line.strip() or line.startswith('--'):
            continue
        name,table = re.fullmatch(r'CREATE INDEX (\w+) ON (\w+)\(.+\);',line.strip()).groups()
        if not query(f"SELECT 1 FROM information_schema.statistics WHERE table_schema=database() AND table_name='{table}' AND index_name='{name}' LIMIT 1"):
            query(line)
    query((ROOT/'V22__count.sql').read_text(encoding='utf8'))
    print('V22 ready:', DB)

if __name__=='__main__':
    migrate()
