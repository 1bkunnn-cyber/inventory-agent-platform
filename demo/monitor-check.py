"""Verify the provisioned Grafana data source and Prometheus queries, not just ports."""
import requests, pathlib, json
root=pathlib.Path(__file__).resolve().parents[1]
base='http://127.0.0.1:13000/api'
config=requests.get(base+'/dashboards/uid/mms-ops',timeout=8).json()['dashboard']
assert len(config['panels'])==8
for panel in config['panels']:
    result=requests.get(base+'/datasources/proxy/uid/mms-prom/api/v1/query',
        params={'query':panel['targets'][0]['expr']},timeout=10)
    result.raise_for_status()
    series=result.json()['data']['result']
    print(panel['id'],len(series),[s['value'][1] for s in series[:4]])
    if panel['id']==1:
        assert series[0]['value'][1]=='4'
rules=requests.get('http://127.0.0.1:19090/api/v1/rules',timeout=5).json()['data']['groups'][0]['rules']
assert len(rules)==3 and all(rule['health']=='ok' for rule in rules)
print('4 targets UP, 8 queries valid, 3 alert rules evaluated')
