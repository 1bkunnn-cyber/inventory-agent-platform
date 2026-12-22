"""Exercise the HTTP index in fresh processes. Use a disposable database for PostgreSQL."""
import json, os, secrets, subprocess, sys, tempfile, time
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from pathlib import Path
from urllib.request import urlopen, Request

ROOT = Path(__file__).resolve().parents[1]
SERVICE = ROOT/"ai/knowledge"
if not SERVICE.is_dir():
    SERVICE = Path("/srv")
A = secrets.randbits(55)+1
B = A+1


@contextmanager
def server():
    code = """
import search, tenant_index
search.index()
tenant_index.init(len(search.encode("维度")) if search.ENCODER else search.DIM)
s=search.ThreadingHTTPServer(('127.0.0.1',0),search.Handler)
print(s.server_port,flush=True)
s.serve_forever()
"""
    p = subprocess.Popen([sys.executable, "-B", "-c", code], cwd=SERVICE,
                         stdout=subprocess.PIPE, text=True)
    try:
        port = int(p.stdout.readline())
        def post(route, **data):
            req = Request(f"http://127.0.0.1:{port}/tenant/{route}", json.dumps(data).encode(),
                          {"Content-Type":"application/json"})
            with urlopen(req, timeout=60) as response:
                return json.load(response)
        yield post
    finally:
        p.terminate()
        p.wait()


def write(t, rev, private=False, deleted=False, uid="a"):
    doc = dict(id=uid, revision=rev, title="门禁规则", body=f"凭卡进门 {t} v{rev}",
               restricted=private, deleted=deleted)
    post("index", tenant=t, payload=json.dumps(doc))


def lookup(t, rev, admin=False):
    return post("search", tenant=t, query="门禁规则", manager=admin, revisions={"a":rev})


def check(i):
    t = A if i%2 else B
    admin = bool(i%4 < 2)
    hits = lookup(t, 2, admin)["hits"]
    if t == A and not admin:
        assert hits == []
    else:
        assert hits[0]["text"] == f"凭卡进门 {t} v2"


@contextmanager
def cleanup():
    if not os.getenv("KNOWLEDGE_DSN"):
        yield
        return
    import psycopg
    with psycopg.connect(os.environ["KNOWLEDGE_DSN"], autocommit=True) as db:
        if db.execute("SELECT to_regclass('fm_kb_revision')").fetchone()[0]:
            assert not db.execute("SELECT 1 FROM fm_kb_revision WHERE tenant BETWEEN %s AND %s",
                                  (A,B+1)).fetchone()
        try:
            yield
        finally:
            with db.transaction():
                db.execute("DELETE FROM fm_kb_term WHERE tenant BETWEEN %s AND %s",(A,B+1))
                db.execute("DELETE FROM fm_kb_chunk WHERE tenant BETWEEN %s AND %s",(A,B+1))
                db.execute("DELETE FROM fm_kb_revision WHERE tenant BETWEEN %s AND %s",(A,B+1))


with tempfile.TemporaryDirectory() as tmp, cleanup():
    os.environ["FLOW_INDEX_PATH"] = str(Path(tmp)/"test.sqlite3")
    pg = bool(os.getenv("KNOWLEDGE_DSN"))
    if pg:
        os.environ["FLOW_HNSW_MIN_DOCS"] = "1"
        # Favor the ANN plan even on the tiny CI fixture.
        os.environ["PGOPTIONS"] = os.getenv("PGOPTIONS","") + " -c enable_sort=off -c enable_seqscan=off -c jit=off"
    with server() as post:
        assert lookup(A,1) == {"missing":["a"]}
        write(A,1)
        assert lookup(A,1)["hits"]
        if pg:
            assert lookup(A,1)["retrieval"] == "fallback"
        assert lookup(A,2) == {"missing":["a"]}
        write(A,2,True)
        write(B,2)
        write(A,1)
        with ThreadPoolExecutor(5) as pool:
            list(pool.map(check,range(40)))
    with server() as post:
        for i in range(4):check(i)
        write(A,3,deleted=True)
        write(A,2)
        assert lookup(A,3,True)["hits"] == []
        revisions = {}
        for i in range(100):
            write(B+1,1,private=pg and i<10,uid=str(i))
            revisions[str(i)] = 1
        times = []
        for i in range(25):
            start = time.perf_counter()
            result = post("search",tenant=B+1,revisions=revisions,query="门禁规则")
            hits = result["hits"]
            times.append((time.perf_counter()-start)*1000)
            assert len(hits)==5
            if pg:
                assert result["retrieval"] == "ann"
                assert all(int(h["id"].split("@")[0])>=10 and str(B+1) in h["text"] for h in hits)
        if pg:
            import psycopg
            with psycopg.connect(os.environ["KNOWLEDGE_DSN"]) as db:
                dim, vec = db.execute("SELECT vector_dims(embedding),embedding::text FROM fm_kb_chunk WHERE tenant=%s LIMIT 1",(B+1,)).fetchone()
                plan = db.execute(f"""EXPLAIN SELECT payload,embedding::vector({dim}) <=> %s::vector AS distance
                    FROM fm_kb_chunk WHERE tenant=%s AND NOT restricted AND vector_dims(embedding)={dim}
                    ORDER BY distance LIMIT 64""",(vec,B+1)).fetchall()
                assert f"fm_kb_hnsw_{dim}" in str(plan), plan
                print("HNSW plan and filtered fallback OK")
        # An exact identifier must remain retrievable after rebuilding a shard.
        for rev, private in [(1,False),(2,True),(3,False)]:
            doc=dict(id="rare",revision=rev,title="设备编号 ZX9918",
                     body="凭工牌领取标记设备",restricted=private,deleted=rev==3)
            post("index", tenant=B+1,payload=json.dumps(doc))
            revisions["rare"]=rev
            for admin in [False,True]:
                found=post("search",tenant=B+1,revisions=revisions,query="ZX9918",manager=admin)["hits"]
                assert any(x["id"].startswith("rare@") for x in found)==(rev==1 or rev==2 and admin)
        if not pg:
            # Force a relevant chunk below the vector shortlist, independent of encoder quality.
            sys.path.insert(0,str(SERVICE))
            import tenant_index as idx
            shard=B+2
            for i in range(70):
                doc=dict(id=str(i),revision=1,restricted=False)
                def prepare(d):
                    yield dict(id=d['id'],title='索引',text='ZX9918' if i==69 else '其他'), ([0,1] if i==69 else [1,0])
                idx.update(shard,doc,"fixture",prepare,lambda text:text.split())
            manifest={str(i):1 for i in range(70)}
            for words,expected in [([],False),(["ZX9918"],True)]:
                _,docs,_=idx.lookup(shard,manifest,False,"fixture",lambda:[1,0],words)
                assert any(d['id']=='69' for d in docs)==expected
        print("RAG OK, 100 documents / 25 HTTP searches, p95 %.1f ms" % sorted(times)[23])
