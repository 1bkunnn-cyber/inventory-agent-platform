"""Bounded failure rehearsal for the private acceptance instance only."""
from verify import login,call,query,API
import requests,time,uuid,subprocess,os,pathlib

def redis(*args):
    cli=pathlib.Path(os.getenv('MMS_REDIS_EXE',r'D:/mms/Redis-x64-3.0.504/redis-server.exe')).with_name('redis-cli.exe')
    return subprocess.check_output([str(cli),'-h','127.0.0.1','-p','16379',*args],timeout=12).decode().strip()

def count(key):
    import re
    text=requests.get('http://127.0.0.1:18081/actuator/prometheus',timeout=5).text
    return sum(float(x.split()[-1]) for x in text.splitlines()
               if x.startswith('mms_cache_requests_total') and f'result="{key}"' in x)

def run():
    assert 'mms_portfolio_v2' in redis('CONFIG','GET','dir'), 'Must use -Verify Redis'
    token,staff=login('manager'),login('staff')
    name='CACHE-'+uuid.uuid4().hex[:8]
    marker=query("SELECT material_number FROM materials WHERE material_number LIKE 'CHECK-%' ORDER BY id DESC LIMIT 1")
    assert marker and any(m['materialNumber']==marker for m in call(token,'GET','materials'))
    call(token,'GET','departments')
    before=count('hit')
    call(token,'GET','departments')
    assert count('hit')>before
    call(token,'POST','departments',dict(name=name,description='acceptance'))
    assert any(d['name']==name for d in call(token,'GET','departments'))
    print('Cache hit and invalidation verified')
    order=call(staff,'POST','material-applications',dict(materialId=2,quantity=1,urgency='普通',applyReason=name))
    fallback=count('fallback')
    assert redis('CLIENT','PAUSE','7000')=='OK'
    call(token,'PUT','material-applications/review',dict(id=order['id'],status='通过'))
    movement=int(query(f"SELECT s.id FROM stock_movement s JOIN stock_outs o ON o.id=s.source_id AND s.source_type='OUTBOUND' WHERE o.application_id={int(order['id'])}"))
    assert any(d['name']==name for d in call(token,'GET','departments'))
    assert count('fallback')>fallback
    print('Redis paused for 7s: stock committed, department read fell back to MySQL')
    for _ in range(55):
        if query(f'SELECT COUNT(*) FROM stock_alert WHERE movement_id={movement}')=='1':break
        time.sleep(1)
    else: raise AssertionError('No alert after recovery')
    redis('LPUSH','mms:stock:v1:ready',str(movement))
    time.sleep(3)
    assert query(f'SELECT COUNT(*) FROM stock_alert WHERE movement_id={movement}')=='1'
    assert any(x['movementId']==movement for x in call(token,'GET','warehouses/alerts'))
    assert call(staff,'GET','warehouses/alerts',reject=True)==403
    print('Movement',movement,'attempts',query(f'SELECT attempts FROM stock_delivery WHERE movement_id={movement}'),'one alert after replay, staff denied')
if __name__=='__main__':run()
