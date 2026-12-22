"""Persistent tenant index with version and permission checks."""
import json, os, sqlite3, heapq
from contextlib import contextmanager, closing
from pathlib import Path

DSN = os.getenv("KNOWLEDGE_DSN")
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


def init():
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


def update(tenant, doc, encoder, prepare):
    uid, rev = doc["id"], doc["revision"]
    with connection(tenant) as run:
        row = run("SELECT revision,encoder FROM fm_kb_revision WHERE tenant=? AND uid=?",
                  (tenant, uid)).fetchone()
        if row and (row[0] > rev or row == (rev, encoder)):
            return
        run("DELETE FROM fm_kb_chunk WHERE tenant=? AND uid=?", (tenant, uid))
        if doc.get("deleted") is not True:
            if type(doc["restricted"]) is not bool:
                raise ValueError()
            for i, (payload, embedding) in enumerate(prepare(doc)):
                slot = "?::vector" if DSN else "?"
                run(f"INSERT INTO fm_kb_chunk VALUES (?,?,?,?,?,{slot})",
                    (tenant, uid, i, doc["restricted"], json.dumps(payload, ensure_ascii=False),
                     json.dumps(embedding)))
        run("""INSERT INTO fm_kb_revision VALUES (?,?,?,?)
               ON CONFLICT (tenant,uid) DO UPDATE SET revision=excluded.revision,
               encoder=excluded.encoder""", (tenant, uid, rev, encoder))


def lookup(tenant, revisions, manager, encoder, embed_query):
    with connection() as run:
        saved = {uid: (rev, model) for uid, rev, model in run(
            "SELECT uid,revision,encoder FROM fm_kb_revision WHERE tenant=?", (tenant,))}
        missing = [uid for uid, rev in revisions.items() if saved.get(uid) != (rev, encoder)]
        if missing:
            return missing, []
        if saved.keys() != revisions.keys():
            raise RuntimeError("source/index mismatch")
        query = embed_query()
        where = " FROM fm_kb_chunk WHERE tenant=? AND (NOT restricted OR ?)"
        if DSN:
            rows = run("SELECT payload, embedding <=> ?::vector AS distance" + where +
                       " ORDER BY distance,uid,part LIMIT 64", (json.dumps(query), tenant, manager))
        else:
            rows = run("SELECT payload,embedding" + where + " ORDER BY uid,part", (tenant, manager))
            rows = heapq.nsmallest(64, ((p, 1-sum(a*b for a,b in zip(query,json.loads(v))))
                                        for p,v in rows), key=lambda pair: pair[1])
        return [], [dict(json.loads(p), similarity=1-dist) for p,dist in rows]
