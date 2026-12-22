import os, csv, pathlib, subprocess, requests, datetime, math, json
root = pathlib.Path(__file__).resolve().parents[2]
logs = root/'logs'/'portfolio'
home = pathlib.Path(os.getenv('JMETER_HOME',root/'logs/tools/apache-jmeter-5.6.3'))
stamp = datetime.datetime.now().strftime('%Y%m%d-%H%M%S')
out = logs/f'reads-{stamp}.jtl'
resp = requests.post('http://127.0.0.1:19999/api/users/login',json=dict(username='manager',password='Demo2026!'),timeout=10)
token = resp.json()['data']['token']
seconds = int(os.getenv('SECONDS_TO_RUN','210'))
subprocess.run(['java','-Xmx384m','-jar',str(home/'bin/ApacheJMeter.jar'),'-n','-t',str(root/'ops/load/reads.jmx'),
    '-l',str(out),'-j',str(logs/'jmeter.log'),f'-Jseconds={seconds}'],cwd=logs,env=dict(os.environ,MMS_READ_TOKEN=token),check=True)
with out.open(encoding='utf8') as f:
    rows=list(csv.DictReader(f))
start=min(int(x['timeStamp']) for x in rows)
warmup=30 if seconds>60 else 0
rows=[x for x in rows if int(x['timeStamp'])>=start+1000*warmup]
def stats(samples):
    times=sorted(int(x['elapsed']) for x in samples)
    return dict(count=len(times),errors=sum(x['success']!='true' for x in samples),
        **{f'p{i}_ms':times[math.ceil(len(times)*i/100)-1] for i in (50,95,99)})
result={'duration_seconds':seconds-warmup,'warmup_seconds':warmup,'threads':12,'think_ms':125,
        'throughput':round(len(rows)/(seconds-warmup),2),'all':stats(rows)}
for name in sorted(set(x['label'] for x in rows)):
    result[name]=stats([x for x in rows if x['label']==name])
print(result)
out.with_suffix('.json').write_text(json.dumps(result,indent=2))
assert len(result)==9 and result['all']['errors']==0 and len(rows)>seconds
