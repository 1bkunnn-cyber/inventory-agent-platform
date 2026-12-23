"""Verify stock delivery in a fresh local FlowMind demo tenant."""
import argparse
import json
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, ProxyHandler, Request, build_opener
from uuid import uuid4


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def check(actual, expected, step):
    if actual != expected:
        raise RuntimeError(f"{step}: expected {expected}, got {actual}")


def smoke(base):
    url = urlsplit(base)
    if url.scheme not in ("http", "https") or url.hostname not in ("localhost", "127.0.0.1", "::1"):
        raise ValueError("Use a local demo endpoint")
    client = build_opener(ProxyHandler({}), NoRedirect())
    prefix = ""

    def call(path, body=None, token=None, status=200):
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        data = json.dumps(body).encode() if body is not None else None
        req = Request(base.rstrip("/") + prefix + path, data, headers)
        try:
            with client.open(req, timeout=25) as response:
                check(response.status, status, path)
                raw = response.read()
                return json.loads(raw) if raw else None
        except HTTPError as exc:
            if status != exc.code:
                raise
            exc.close()

    def login(name):
        return call("/users/login", dict(username=name, password="Demo2026!"))["data"]["token"]

    admin, staff = login("manager"), login("staff")
    name = "delivery-" + uuid4().hex[:12]
    tenant = call("/flow/tenants", dict(name=name), admin)["id"]
    prefix = f"/flow/{tenant}/"
    call("members", dict(userId=2, role="MEMBER", org="总部"), admin)
    stock = call("resources", dict(name="培训耳机", kind="STOCK", total=10), admin)["id"]
    entries = []
    documents = {}

    def reconcile(total, reserved):
        snapshot = call(f"resources/{stock}/ledger", token=admin)
        fields = ("opening", "total", "expected", "reserved", "expectedReserved")
        check([snapshot["balance"][k] for k in fields],
              [10, total, total, reserved, reserved], "balance")
        check([(e["documentId"], e["delta"]) for e in snapshot["entries"]], entries, "ledger")

    reconcile(10, 0)
    for kind, title, before, reserved, delta in [
        ("STOCK", "培训领用耳机", 10, 3, -3),
        ("PURCHASE", "补购培训耳机", 7, 0, 5),
    ]:
        payload = dict(requestId=uuid4().hex, title=title, type=kind, resourceId=stock, quantity=abs(delta))
        doc = call("documents", payload, staff)
        doc_id = doc["id"]
        documents[kind] = doc_id
        check(doc["status"], "PENDING", "submit")
        check(call("documents", payload, staff)["id"], doc_id, "submit replay")
        call("documents", dict(payload, quantity=1), staff, 409)
        reconcile(before, reserved)
        path = f"documents/{doc_id}"
        approve = dict(requestId=uuid4().hex, version=doc["version"], action="APPROVE")
        call(path + "/actions", dict(approve, requestId=uuid4().hex), staff, 403)
        approved = call(path + "/actions", approve, admin)
        check(approved["status"], "APPROVED", "approve")
        reconcile(before, reserved)
        complete = dict(requestId=uuid4().hex, version=approved["version"], action="COMPLETE")
        for _ in range(2):
            done = call(path + "/actions", complete, admin)
            check((done["id"], done["status"]), (doc_id, "COMPLETED"), "complete")
        entries.insert(0, (doc_id, delta))
        reconcile(before + delta, 0)
        check([r["action"] for r in call(path + "/audit", token=admin)],
              ["CREATE", "APPROVE", "COMPLETE"], "audit")
    check(len(call("documents", token=admin)), 2, "document count")
    return dict(status="PASS", tenantId=tenant, tenant=name, resourceId=stock, documents=documents,
                opening=10, deltas=[-3, 5], total=12, reserved=0, idempotent=True, selfApproval=403, conflict=409)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", default="http://127.0.0.1:25173/api")
    print(json.dumps(smoke(parser.parse_args().base)))
