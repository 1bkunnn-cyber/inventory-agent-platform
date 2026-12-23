"""Run against the disposable trial service only. Keep the V19 full-list route as a control."""
import json
import time
from urllib.request import Request


def measure(api, team, admin, member, peer, mutate, client, call):
    # 20,000 synthetic tickets in two departments. No real identifiers or customer payloads.
    digits = "(select 0 n union all select 1 union all select 2 union all select 3 union all select 4 union all select 5 union all select 6 union all select 7 union all select 8 union all select 9)"
    mutate(f"""INSERT INTO flow_doc(tenantId,type,title,status,org,ownerId,quantity,note)
        SELECT {team},'TICKET',concat('probe-',seq),if(mod(seq,5)=0,'PENDING','COMPLETED'),
        if(mod(seq,2)=0,'HQ','OTHER'),{peer},1,repeat('x',96)
        FROM (SELECT a.n+10*b.n+100*c.n+1000*d.n+10000*e.n seq
        FROM {digits} a CROSS JOIN {digits} b CROSS JOIN {digits} c CROSS JOIN {digits} d
        CROSS JOIN (select 0 n union all select 1) e) generated_rows;
        SELECT ROW_COUNT()=20000;""")
    path = api + 'documents'
    page = path + '/page?limit=20'
    def read(url):
        request = Request(url, headers={'Authorization':'Bearer '+admin})
        start = time.perf_counter()
        with client.open(request, timeout=45) as response:
            payload = response.read()
        return (time.perf_counter()-start)*1000, len(payload), json.loads(payload)

    first = read(page)[2]
    assert first['counts']['all']==20001 and first['counts']['review']==4000, first['counts']
    second = read(page+'&before='+str(first['nextBefore']))[2]
    assert second['counts']==first['counts']
    expected = [row['id'] for row in first['items']+second['items']]
    assert len(set(expected))==40 and expected==sorted(expected,reverse=True)
    member_page = call(page,member)[1]
    assert member_page['counts']['all']==10001 and all(x['org']=='HQ' for x in member_page['items'])
    assert call(page+'&q=probe-19999',member)[1]['counts']['all']==0
    assert call(page+'&q=probe-19999',admin)[1]['counts']['all']==1
    assert call(page+'&queue=review',member)[1]['items']==[]
    call(path+'/page?limit=101',admin,expected=400)
    cursor = expected[-1]-15000
    stats = {name:[] for name in ('full','page','deep')}
    urls = {'full':path,'page':page,'deep':page+'&before='+str(cursor)}
    for i in range(-3,20):
        for name in (list(urls) if i%2 else list(reversed(urls))):
            elapsed,size,data=read(urls[name])
            if name=='full':
                assert len(data)==20001 and [d['id'] for d in data[:40]]==expected
            else:
                assert len(data['items'])==20 and data['counts']==first['counts']
                if name=='deep':
                    assert all(x['id']<cursor for x in data['items'])
            if i>=0:
                stats[name].append((elapsed,size))
            del data
    for name,series in stats.items():
        series.sort()
        print('HTTP_PAGE',name,'n=20','p50_ms=%.2f'%series[9][0],
              'p95_ms=%.2f'%series[18][0],'bytes=',series[0][1],flush=True)
