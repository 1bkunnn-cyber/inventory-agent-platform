"""Local and pgvector-backed hybrid retrieval over a trusted, versioned handbook."""
import hashlib, math, os, re, json, threading
from collections import Counter
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT=Path(__file__).parent
DSN=os.getenv("KNOWLEDGE_DSN")
DIM=384
ALIASES={"领料":"领用","领东西":"领用","申领":"申请","审批":"审核","取消":"撤销","发货":"出库","收货":"入库",
         "口令":"密码","派车":"车辆调度","运输":"车辆调度","缺货":"库存预警","警报":"告警","盘点":"对账","采购":"补货","余额":"库存"}
# Search-only subject headings, never returned as policy evidence.
HEADINGS={
    "审核规则":"自审 自己审批 本人审批 申请人 审批权限",
    "申请流程":"提交以后 占用库存 锁库存 占货 预留 冻结",
    "撤销申请":"撤回 收回 退回 误操作 点错 反悔",
    "入库流程":"到货 新到 验收 入账 签收",
    "库存预警":"五十件 红灯 警戒线 预警线",
    "车辆调度":"同一辆车 重复派遣 车辆复用 行程冲突",
    "智能助手":"机器人 签字 代办 放行",
    "库存对账":"账面 货架 丢失 账实不符 对不上",
    "消息恢复":"提醒 重发 去重 重复消费",
    "补货建议":"建议数量 下单 订货",
    "修改密码":"更换密码 换密码 登录密码"
}
def terms(s):
    for k,v in ALIASES.items():s=s.replace(k,v)
    return [x[i:i+2] for x in re.findall(r'[一-龥a-z0-9]+',s.lower()) for i in range(len(x)-1)]
def vector(ts):
    a=[0.0]*DIM
    for word,freq in Counter(ts).items():
        h=int.from_bytes(hashlib.blake2b(word.encode(),digest_size=4).digest(),'little')
        a[h%DIM]+=(1 if h>>31 else -1)*(1+math.log(freq))
    norm=math.sqrt(sum(x*x for x in a)) or 1
    return [round(x/norm,6) for x in a]
def documents():
    raw=(ROOT/'manual.md').read_text(encoding='utf8')
    for i,chunk in enumerate(raw.split('\n## ')[1:],1):
        title,body=chunk.strip().split('\n',1)
        private=title.endswith(' [manager]')
        title=title.removesuffix(' [manager]')
        for part in range(0,len(body),420):
            text=body[part:part+480]
            digest=hashlib.sha256((title+text+str(private)).encode()).hexdigest()
            yield dict(id=f'KB-{i:02}-{part//420+1}',title=title,text=text,source=f'manual.md §{i} · {digest[:8]}',
                       private=private,hash=digest,embedding=vector(terms((title+' ')*3+text)))
DOCS=list(documents())
def index():
    if not DSN:return
    import psycopg
    with psycopg.connect(DSN,connect_timeout=4) as db:
        db.execute("CREATE EXTENSION IF NOT EXISTS vector")
        db.execute("CREATE TABLE IF NOT EXISTS handbook (id text PRIMARY KEY,digest text,restricted boolean,embedding vector(384))")
        db.execute("SELECT pg_advisory_xact_lock(211071)")
        for d in DOCS:
            db.execute("""INSERT INTO handbook VALUES (%s,%s,%s,%s::vector)
              ON CONFLICT (id) DO UPDATE SET digest=excluded.digest, restricted=excluded.restricted,embedding=excluded.embedding
              WHERE handbook.digest IS DISTINCT FROM excluded.digest""",(d['id'],d['hash'],d['private'],str(d['embedding'])))
        db.execute('DELETE FROM handbook WHERE NOT (id=ANY(%s))',([x['id'] for x in DOCS],))
from functools import lru_cache
ENCODER=os.getenv("FLOW_ENCODER")
if ENCODER:
    import numpy as np
    import onnxruntime as ort
    from tokenizers import Tokenizer
    tok=Tokenizer.from_file(str(Path(ENCODER)/"tokenizer.json"))
    tok.enable_truncation(max_length=512)
    opts=ort.SessionOptions()
    opts.intra_op_num_threads=2
    model=ort.InferenceSession(str(Path(ENCODER)/"model_quantized.onnx"),opts,providers=['CPUExecutionProvider'])

@lru_cache(maxsize=512)
def encode(text):
    x=tok.encode(text)
    inputs=dict(input_ids=x.ids,attention_mask=x.attention_mask,token_type_ids=x.type_ids)
    data={k.name:np.array([inputs[k.name]],dtype=np.int64) for k in model.get_inputs()}
    v=model.run(None,data)[0][0,0]
    return v/max(np.linalg.norm(v),1e-9)

def chunks(extra,manager):
    for d in extra:
        if d.get('restricted') and not manager:continue
        body=d['body']
        for i in range(0,len(body),420):
            text=body[i:i+480]
            uid=f"{d['id']}@{d['revision']}.{i//420+1}"
            yield dict(id=uid,title=d['title'],text=text,source=f"{d['title']} · v{d['revision']} §{i//420+1}",
                       embedding=vector(terms(d['title']+' '+text)))

def search(query,manager,extra=None,stored=None):
    docs=[x for x in DOCS if manager or not x['private']]
    # Tenant policies and the legacy inventory manual have different reservation rules.
    if extra is not None:docs=[]
    custom=stored if stored is not None else list(chunks(extra or (),manager))
    if not docs and not custom:return []
    query=re.sub(r'^手册规定[：:]','',query)
    q=set(terms(query))
    if not q:return []
    v=vector(q)
    sim={}
    if DSN and extra is None:
        import psycopg
        with psycopg.connect(DSN,connect_timeout=3) as db:
            sim=dict(db.execute("""SELECT id,1-(embedding <=> %s::vector) FROM handbook
                   WHERE NOT restricted OR %s ORDER BY 2 DESC LIMIT 24""",(str(v),manager)))
    for d in (custom if DSN else docs+custom):
        sim[d['id']]=d['similarity'] if stored is not None else sum(a*b for a,b in zip(v,d['embedding']))
    docs+=custom
    tokens={d['id']:Counter(terms(d['title']+' '+d['text']+' '+(HEADINGS.get(d['title'],'') if extra is None else ''))) for d in docs}
    df=Counter(t for words in tokens.values() for t in words)
    result=[]
    dense={}
    if ENCODER and stored is not None:
        dense=sim
        sim={}
    elif ENCODER:
        query_embedding=encode(query)
        dense={d['id']:float(query_embedding@encode(d['title']+' '+d['text'])) for d in docs}
    # A policy mentioning the same subject is not evidence for an unrelated
    # monetary, time or legal condition. Require the requested qualifier in the source.
    qualifiers=set(re.findall(r'分钟|小时|天数|比例|赔偿|罚款|招标|发票|费用|报销|年假|跨部门|强制|自动通过|营业时间|SLA',query,re.I))
    for d in docs:
        if any(term.lower() not in (d['title']+d['text']).lower() for term in qualifiers):continue
        words=tokens[d['id']]
        hits=q & words.keys()
        bm=sum(math.log(1+(len(docs)-df[t]+.5)/(df[t]+.5))*words[t]*2.2/(words[t]+1.2) for t in hits)
        title=len(q.intersection(terms(d['title'])))
        cosine=dense.get(d['id'],0)
        coverage=len(hits)/len(q)
        # Treat thin lexical overlap as insufficient evidence outside the curated subject.
        if not hits and cosine<0.71:continue
        if custom and d in custom:
            if coverage<0.12 and not title and cosine<0.68:continue
        else:
            subject=q.intersection(terms(HEADINGS.get(d['title'],'')))
            if coverage<0.24 and cosine<0.68 and not (subject and cosine>=0.46):continue

        score=round(bm+2*sim.get(d['id'],0)+1.5*title+cosine*4,4)
        result.append(dict(score=score,**{k:d[k] for k in ['id','title','text','source']}))
    return sorted(result,key=lambda d:(-d['score'],d['id']))[:5]

def fingerprint():
    if not ENCODER:return "hash-v1"
    h=hashlib.sha256()
    for name in ("model_quantized.onnx","tokenizer.json"):
        with (Path(ENCODER)/name).open("rb") as stream:
            for block in iter(lambda:stream.read(1048576),b""):h.update(block)
    return h.hexdigest()

MODEL_ID="hybrid-v2:"+fingerprint()

def prepare(doc):
    for d in chunks([doc],True):
        embedding=d.pop("embedding")
        if ENCODER:embedding=encode(d["title"]+" "+d["text"]).tolist()
        yield d,embedding

def tenant_request(path,req):
    import tenant_index
    tenant=req["tenant"]
    if type(tenant) is not int or tenant<=0:raise ValueError()
    if path=="/tenant/index":
        tenant_index.update(tenant,json.loads(req["payload"]),MODEL_ID,prepare,terms)
        return {"ok":True}
    query=req["query"]
    if not isinstance(query,str) or len(query)>1000:raise ValueError()
    query=re.sub(r'^手册规定[：:]','',query)
    if not terms(query):return {"hits":[]}
    admin=req.get("manager") is True
    missing,docs,mode=tenant_index.lookup(tenant,req["revisions"],admin,MODEL_ID,
        lambda:encode(query).tolist() if ENCODER else vector(set(terms(query))),terms(query))
    if missing:return {"missing":missing}
    return {"hits":search(query,admin,[],docs),"retrieval":mode}

class Handler(BaseHTTPRequestHandler):
    def send_json(self,result):
        data=json.dumps(result,ensure_ascii=False).encode()
        self.send_response(200)
        self.send_header('Content-Type','application/json; charset=utf-8')
        self.send_header('Content-Length',str(len(data)))
        self.end_headers()
        self.wfile.write(data)
    def do_GET(self):
        if self.path!='/health':return self.send_error(404)
        self.send_json(dict(store='pgvector' if DSN else 'sqlite',chunks=len(DOCS),encoder='bge-small-zh' if ENCODER else 'hash'))
    def do_POST(self):
        if self.path not in ('/search','/tenant/search','/tenant/index'):return self.send_error(404)
        try:
            n=int(self.headers.get('Content-Length',0))
            if not 0<n<=4000000:raise ValueError()
            req=json.loads(self.rfile.read(n))
            if self.path!='/search':return self.send_json(tenant_request(self.path,req))
            if not isinstance(req['query'],str) or len(req['query'])>1000:raise ValueError()
            self.send_json(search(req['query'],req.get('manager') is True,req.get('documents')))
        except (ValueError,KeyError,TypeError):self.send_error(400)
        except Exception:self.send_error(503)
    def log_message(self,*args):pass
if __name__=='__main__':
    import tenant_index
    index()
    tenant_index.init(len(encode("维度")) if ENCODER else DIM)
    ThreadingHTTPServer((os.getenv('KB_BIND','127.0.0.1'),18765),Handler).serve_forever()
