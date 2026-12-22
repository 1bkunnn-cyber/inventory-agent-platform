"""Run from repository root with Python 3.11+. In-memory retrieval only."""
import os,runpy,json,sys
from pathlib import Path
sys.stdout.reconfigure(encoding="utf-8")
os.environ.pop("KNOWLEDGE_DSN",None)
kb=runpy.run_path('ai/knowledge/search.py')
ev=runpy.run_path('ai/eval/run.py')
search=kb['search']
positive=[('手册规定：'+q,title,ev['DOCS'][title][2]) for title,qs in ev['QUERIES'].items() for q in qs]
held=[('我提的单子自己能批吗','审核规则'),('提交以后还没批会先占掉货吗','申请流程'),('点错了还没批，能把单子收回来吗','撤销申请'),('新到的货谁点头才能入账','入库流程'),('领用审核通过后我还要再办一次出库吗','出库流程'),('仓库里正好五十件会亮红灯吗','库存预警'),('在哪里换登录口令','修改密码'),('同一辆车能同时跑两趟吗','车辆调度'),('机器人可不可以帮我签字放行','智能助手'),('账面和货架对不上就能说东西丢了吗','库存对账'),('同一条提醒重发了会去重吗','消息恢复'),('系统建议的数量可以直接下采购单吗','补货建议')]
missing=['报销流程','车辆超速罚款多少','库存损耗赔偿比例','审批超过几天自动通过','领用申请能否跨部门代领','车辆油费如何结算','仓库周末几点开门','消息恢复的SLA是多少分钟','采购满多少元必须招标','如何申请年假','密码多久强制更换一次','入库单是否需要发票']
def test():
 result={}
 for name,rows in [('regression',positive),('paraphrase',[(q,t,ev['DOCS'][t][2]) for q,t in held])]:
  a=[]
  for q,t,m in rows:
   titles=[x['title'] for x in search(q,m)]
   a.append(dict(query=q,expected=t,top=titles[:1],rank=titles.index(t)+1 if t in titles else 0))
  result[name]=dict(n=len(a),top1=sum(x['rank']==1 for x in a),top5=sum(x['rank']>0 for x in a),rows=a)
 neg=[dict(query=q,top=[x['title'] for x in search(q,True)][:1]) for q in missing]
 result['unanswerable']=dict(n=len(neg),nonempty=sum(bool(x['top']) for x in neg),rows=neg)
 return result
assert len(kb['DOCS'])==12
assert not search('审核规则',True,[])
assert not search('库存预警',True,[dict(id='a',revision=1,title='门禁',body='凭卡进门')])
res={'hybrid':test()}
for name, metrics in res['hybrid'].items():
    print(name,{k:v for k,v in metrics.items() if k!='rows'})
assert res['hybrid']['regression']['top1']==len(positive)
