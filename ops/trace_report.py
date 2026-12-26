"""Generate a self-contained, offline review of a successful Grafana browser drill."""
import base64
import json
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]

def render(data):
    def image(name):
        return 'data:image/png;base64,'+base64.b64encode((ROOT/f'logs/trace-{name}.png').read_bytes()).decode()
    import html
    tabs=['<button data-key="index">01　日志入口</button>']
    panels=[f'<article id="index"><p>在 Grafana 日志表中选择 Trace ID。使用上方按钮切换本次实测截图。</p><img alt="复核日志列表" src="{image("index")}"></article>']
    for outcome,title,caption in [
        ('rollback','02　故障回滚','审核写入失败。核对最后一次库存盘点更新的错误标记和下方 ERROR 日志。'),
        ('approved','03　重试成功','复核通过。查看调整流水写入、资源更新与审批结果。')]:
        event,=[x for x in data['events'] if x['outcome']==outcome]
        trace=html.escape(event['trace_id'])
        spans=[s for s in data['spans'] if s['trace']==event['trace_id']]
        tabs.append(f'<button data-key="{outcome}">{title}</button>')
        panels.append(f'<article hidden id="{outcome}"><p>{caption}</p><code>{trace} · {len(spans)} spans · 控制器 {int(event["duration_ms"])} ms</code><img alt="{title}" src="{image(outcome)}"></article>')
    report="""<!doctype html><html lang="zh"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>FlowMind 盘点复核故障排查</title>
<style>body{background:#101419;color:#dbe4ef;max-width:1500px;margin:3vw auto;padding:0 3vw;font:16px/1.65 system-ui}small,code{color:#8adacf;overflow-wrap:anywhere}button{border:1px solid #435365;background:#17222e;color:white;padding:10px 16px;font:inherit;cursor:pointer;border-radius:7px;margin:0 6px 6px 0}button[aria-pressed=true]{background:#96e4cd;color:#10202d}img{width:100%;margin-top:18px}</style>
<small>FLOWMIND　/　V22　·　Grafana 离线实测记录</small><h1>盘点复核故障排查</h1>"""+''.join(tabs+panels)+"""
<script>const tabs=document.querySelectorAll('button');tabs.forEach(b=>b.onclick=()=>{tabs.forEach(t=>t.setAttribute('aria-pressed',t===b));document.querySelectorAll('article').forEach(a=>a.hidden=a.id!==b.dataset.key)});tabs[0].click()</script></html>"""
    (ROOT/'logs/trace-review.html').write_text(report,encoding='utf8')

if __name__=='__main__':
    render(json.loads((ROOT/'logs/trace-evidence.json').read_text()))
