"""Ephemeral loopback Grafana for the stock-count trace drill."""
from contextlib import contextmanager
import json
import os
from pathlib import Path
import re
import secrets
import time
from urllib.error import URLError
from urllib.request import ProxyHandler, build_opener

from monitor_probe import address, running
from trace_acl import provision

SELECTOR = '{job="flowmind"}'
DETAIL = '/d/flow-trace/flowmind?var-trace=${__value.raw}&kiosk'


def datasources(tempo_url, loki_url):
    for url in (tempo_url, loki_url):
        if not re.fullmatch(r'http://127\.0\.0\.1:[0-9]{1,5}', url):
            raise ValueError('Trace data sources must use loopback HTTP')
    # Grafana expands environment variables in provisioning files, but not dashboard JSON.
    trace = dict(name='TraceID', matcherType='regex',
                 matcherRegex=r'"trace_id"\s*:\s*"([a-f0-9]{32})"')
    common = dict(access='proxy', editable=False)
    return dict(apiVersion=1, datasources=[
        dict(common, name='Tempo', uid='tempo', type='tempo', url=tempo_url, jsonData={
            'tracesToLogsV2': dict(datasourceUid='loki', spanStartTimeShift='-5m',
                                   spanEndTimeShift='5m', customQuery=True,
                                   query=SELECTOR+' |= "$${__span.traceId}"'),
        }),
        dict(common, name='Loki', uid='loki', type='loki', url=loki_url, isDefault=True,
             jsonData=dict(derivedFields=[
                 dict(trace, url=DETAIL.replace('$', '$$'), urlDisplayLabel='查看链路'),
                 dict(trace, url='$${__value.raw}', datasourceUid='tempo', urlDisplayLabel='Tempo'),
             ])),
    ])


def panel(number, title, kind, y, height, query, **extra):
    source = 'tempo' if kind == 'traces' else 'loki'
    ref = dict(uid=source, type=source)
    target = dict(refId='A', datasource=ref, **query)
    return dict(id=number, title=title, type=kind, datasource=ref, targets=[target],
                gridPos=dict(x=0, y=y, w=24, h=height), **extra)


def boards():
    common = dict(schemaVersion=39, version=1, editable=False, timezone='browser',
                  time={'from': 'now-30m', 'to': 'now'})
    logs = dict(showTime=True, showLabels=False, showCommonLabels=False, wrapLogMessage=True,
                enableLogDetails=True, detailsMode='inline', sortOrder='Descending',
                dedupStrategy='none', showControls=False, showLogContextToggle=False)
    query = dict(expr=SELECTOR, queryType='range', maxLines=100)
    columns = []
    for name, label in [('outcome', '结果'), ('trace_id', 'Trace ID · 点击查看调用链'),
                        ('operation', '操作'), ('service', '服务'), ('duration_ms', '耗时 (ms)')]:
        props = [dict(id='displayName', value=label)]
        if name == 'trace_id':
            props.extend([dict(id='custom.width', value=365),
                          dict(id='links', value=[dict(title='查看链路', url=DETAIL, targetBlank=False)])])
        if name == 'outcome':
            props.extend([dict(id='custom.cellOptions', value={'type': 'color-text'}),
                          dict(id='mappings', value=[dict(type='value', options={
                              'rollback': dict(text='回滚 · rollback', color='red', index=0),
                              'approved': dict(text='通过 · approved', color='green', index=1),
                          })])])
        columns.append(dict(matcher=dict(id='byName', options=name), properties=props))
    yield dict(common, uid='flow-debug', title='FlowMind · 盘点故障排查', panels=[
        panel(1, '复核记录 · 点击 Trace ID 查看调用链', 'table', 0, 7, query,
              options=dict(showHeader=True, cellHeight='md'),
              transformations=[dict(id='extractFields', options=dict(
                  source='Line', format='json', replace=True, keepTime=True))],
              fieldConfig=dict(defaults={}, overrides=columns)),
        panel(2, 'Loki · 展开日志查看关联链路', 'logs', 7, 11, query, options=logs),
    ])
    yield dict(common, uid='flow-trace', title='FlowMind · 复核调用链',
               links=[dict(type='link', title='返回复核记录', url='/d/flow-debug/flowmind?kiosk')],
               templating=dict(list=[dict(name='trace', type='textbox', label='Trace ID',
                                          query='', current=dict(value='', text=''))]),
               panels=[
                   panel(1, 'Tempo · 网关 → 物料服务 → 数据库', 'traces', 0, 23,
                         dict(queryType='traceql', query='${trace}', filters=[]), options={}),
                   panel(2, 'Loki · 当前链路日志', 'logs', 23, 8,
                         dict(query, expr=SELECTOR+' |= "${trace}"'), options=logs),
               ])


@contextmanager
def grafana(tmp, tempo_url, loki_url, tenants):
    home = Path(os.environ['GRAFANA_HOME']).resolve()
    root = Path(tmp).resolve() / 'trace-ui'
    prov = root / 'provisioning'
    for path in ('data', 'logs', 'plugins', 'boards', 'provisioning/dashboards',
                 'provisioning/datasources', 'provisioning/plugins', 'provisioning/alerting'):
        (root/path).mkdir(parents=True, exist_ok=True)
    sources = datasources(tempo_url, loki_url)
    host = address()
    base = 'http://'+host
    env = {k: v for k, v in os.environ.items() if k.upper() in {
        'PATH', 'SYSTEMROOT', 'TEMP', 'TMP', 'WINDIR', 'USERPROFILE', 'APPDATA', 'LOCALAPPDATA'}}
    env.update(GF_SERVER_HTTP_ADDR='127.0.0.1', GF_SERVER_HTTP_PORT=host.split(':')[1],
               GF_SERVER_ROOT_URL=base+'/', GF_AUTH_ANONYMOUS_ENABLED='false',
               GF_USERS_ALLOW_SIGN_UP='false', GF_USERS_ALLOW_ORG_CREATE='false',
               GF_USERS_AUTO_ASSIGN_ORG='true', GF_USERS_AUTO_ASSIGN_ORG_ROLE='Viewer',
               GF_SECURITY_ADMIN_PASSWORD=secrets.token_hex(32),
               GF_ANALYTICS_REPORTING_ENABLED='false', GF_ANALYTICS_CHECK_FOR_UPDATES='false',
               GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES='false', GF_PLUGINS_PREINSTALL_DISABLED='true',
               GF_PLUGINS_PLUGIN_ADMIN_ENABLED='false', GF_PATHS_DATA=str(root/'data'),
               GF_PATHS_LOGS=str(root/'logs'), GF_PATHS_PLUGINS=str(root/'plugins'),
               GF_PATHS_PROVISIONING=str(prov))
    local = build_opener(ProxyHandler({}))
    with running([home/'bin/grafana.exe', 'server', '--homepath='+str(home)], root, 'grafana', env) as g:
        for _ in range(90):
            if g.poll() is not None:
                raise RuntimeError('Grafana exited before provisioning trace dashboards')
            try:
                with local.open(base+'/api/health', timeout=3) as response:
                    if json.load(response).get('database')!='ok':
                        raise URLError('database not ready')
                break
            except URLError:
                time.sleep(.5)
        else:
            raise RuntimeError('Grafana provisioning timeout')
        accounts=provision(base, env['GF_SECURITY_ADMIN_PASSWORD'], tenants, sources, list(boards()), root)
    # Rebuild Grafana's organization role bindings after bootstrapping new orgs.
    from trace_acl import check_boards
    with running([home/'bin/grafana.exe', 'server', '--homepath='+str(home)], root, 'grafana-ready', env):
        check_boards(base,accounts,list(boards()))
        yield base,accounts
