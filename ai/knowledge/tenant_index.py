"""Persistent tenant index with version and permission checks."""
import json, os, sqlite3, heapq
from contextlib import contextmanager, closing
from pathlib import Path

DSN = os.getenv("KNOWLEDGE_DSN")
ANN_MIN = int(os.getenv("FLOW_HNSW_MIN_DOCS", "0"))
PATH = Path(os.getenv("FLOW_INDEX_PATH", str(Path.home()/".flowmind"/"knowledge.sqlite3")))


@contextmanager
def connection(writer=None):
    if DSN:
        import psycopg
        with psycopg.connect(DSN, connect_timeout=4) as db:
            if writer is not None:
                db.execute("SELECT pg_advisory_xact_lock(%s)", (writer,))
            else:
                db.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY")
            yield lambda sql, args=(): db.execute(sql.replace("?", "%s"), args)
    else:
        with closing(sqlite3.connect(PATH, timeout=15)) as db, db:
            db.execute("BEGIN IMMEDIATE" if writer is not None else "BEGIN")
            yield db.execute


def init(dim=384):
    if not DSN:
        PATH.parent.mkdir(parents=True, exist_ok=True)
    with connection(-211072) as run:
        kind = "vector" if DSN else "text"
        run("""CREATE TABLE IF NOT EXISTS fm_kb_revision (
            tenant bigint, uid text, revision integer NOT NULL, encoder text NOT NULL,
            PRIMARY KEY(tenant,uid))""")
        run(f"""CREATE TABLE IF NOT EXISTS fm_kb_chunk (
            tenant bigint, uid text, part integer, restricted boolean NOT NULL,
            payload text NOT NULL, embedding {kind} NOT NULL, PRIMARY KEY(tenant,uid,part))""")
        run("""CREATE TABLE IF NOT EXISTS fm_kb_term (
            tenant bigint, uid text, part integer, term text,
            PRIMARY KEY(tenant,term,uid,part))""")
        run("CREATE INDEX IF NOT EXISTS fm_term_doc ON fm_kb_term(tenant,uid)")
        if DSN and ANN_MIN > 0 and 1 <= dim <= 2000:
            run(f"""CREATE INDEX IF NOT EXISTS fm_kb_hnsw_{dim} ON fm_kb_chunk
                USING hnsw ((embedding::vector({dim})) vector_cosine_ops)
                WHERE vector_dims(embedding)={dim}""")


def update(tenant, doc, encoder, prepare, tokenize):
    uid, rev = doc["id"], doc["revision"]
    with connection(tenant) as run:
        row = run("SELECT revision,encoder FROM fm_kb_revision WHERE tenant=? AND uid=?",
                  (tenant, uid)).fetchone()
        if row and (row[0] > rev or row == (rev, encoder)):
            return
        run("DELETE FROM fm_kb_term WHERE tenant=? AND uid=?", (tenant, uid))
        run("DELETE FROM fm_kb_chunk WHERE tenant=? AND uid=?", (tenant, uid))
        if doc.get("deleted") is not True:
            if type(doc["restricted"]) is not bool:
                raise ValueError()
            for i, (payload, embedding) in enumerate(prepare(doc)):
                slot = "?::vector" if DSN else "?"
                run(f"INSERT INTO fm_kb_chunk VALUES (?,?,?,?,?,{slot})",
                    (tenant, uid, i, doc["restricted"], json.dumps(payload, ensure_ascii=False),
                     json.dumps(embedding)))
                words = sorted(set(tokenize(payload["title"]+" "+payload["text"])))
                for offset in range(0,len(words),200):
                    batch = words[offset:offset+200]
                    run("INSERT INTO fm_kb_term VALUES "+",".join(["(?,?,?,?)"]*len(batch)),
                        tuple(value for word in batch for value in (tenant,uid,i,word)))
        run("""INSERT INTO fm_kb_revision VALUES (?,?,?,?)
               ON CONFLICT (tenant,uid) DO UPDATE SET revision=excluded.revision,
               encoder=excluded.encoder""", (tenant, uid, rev, encoder))


def pg_candidates(run, where, query, tenant, manager, count):
    args = (json.dumps(query), tenant, manager)
    dim = len(query)
    mode = "exact"
    if 0 < ANN_MIN <= count and 1 <= dim <= 2000:
        run("SET LOCAL hnsw.ef_search = 160")
        sql = (f"SELECT payload, embedding::vector({dim}) <=> ?::vector AS distance" +
               where + f" AND vector_dims(embedding)={dim} ORDER BY distance LIMIT 64")
        rows = run(sql, args).fetchall()
        if len(rows) == 64:
            return rows, "ann"
        mode = "fallback"
    # Uncast column bypasses the HNSW expression index even when it exists.
    return run("SELECT payload, embedding <=> ?::vector AS distance" + where +
               " ORDER BY distance,uid,part LIMIT 64", args), mode


def lookup(tenant, revisions, manager, encoder, embed_query, words):
    with connection() as run:
        saved = {uid: (rev, model) for uid, rev, model in run(
            "SELECT uid,revision,encoder FROM fm_kb_revision WHERE tenant=?", (tenant,))}
        missing = [uid for uid, rev in revisions.items() if saved.get(uid) != (rev, encoder)]
        if missing:
            return missing, [], "sync"
        if saved.keys() != revisions.keys():
            raise RuntimeError("source/index mismatch")
        query = embed_query()
        where = " FROM fm_kb_chunk WHERE tenant=? AND (NOT restricted OR ?)"
        if DSN:
            rows, mode = pg_candidates(run, where, query, tenant, manager, len(saved))
        else:
            mode = "sqlite"
            rows = run("SELECT payload,embedding" + where + " ORDER BY uid,part", (tenant, manager))
            rows = heapq.nsmallest(64, ((p, 1-sum(a*b for a,b in zip(query,json.loads(v))))
                                        for p,v in rows), key=lambda pair: pair[1])
        candidates = {p:1-dist for p,dist in rows}
        # Fetch lexical candidates independently of vector rank. Apply visibility
        # before LIMIT so restricted chunks cannot crowd out visible documents.
        terms = sorted(set(words))[:128]
        if terms:
            slots = ",".join("?" for _ in terms)
            lexical = run(f"""
                SELECT c.payload,c.embedding FROM fm_kb_chunk c JOIN (
                    SELECT uid,part,count(*) AS matches FROM fm_kb_term
                    WHERE tenant=? AND term IN ({slots}) GROUP BY uid,part
                ) t ON t.uid=c.uid AND t.part=c.part
                WHERE c.tenant=? AND (NOT c.restricted OR ?)
                ORDER BY t.matches DESC,c.uid,c.part LIMIT 32
                """,(tenant,*terms,tenant,manager))
            for payload, embedding in lexical:
                if payload not in candidates:
                    candidates[payload]=sum(a*b for a,b in zip(query,json.loads(embedding)))
        return [], [dict(json.loads(p), similarity=score) for p,score in candidates.items()], mode
