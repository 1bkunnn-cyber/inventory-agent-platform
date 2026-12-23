"""Run against a synthetic local FlowMind instance."""
import argparse
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import urlsplit
from uuid import uuid4

import requests

parser = argparse.ArgumentParser()
parser.add_argument("--base", default="http://127.0.0.1:25173/api")
parser.add_argument("--require-model", action="store_true")
args = parser.parse_args()
base = args.base.rstrip("/")
assert urlsplit(base).hostname in ("127.0.0.1", "localhost")


def login(name):
    return requests.post(base+"/users/login", json=dict(username=name,password="Demo2026!"),
                         timeout=10).json()["data"]["token"]


manager, staff = login("manager"), login("staff")


def call(path, body=None, token=manager, status=200):
    r = requests.request("GET" if body is None else "POST", base+"/flow/"+path, json=body,
                         headers={"Authorization": "Bearer "+token}, timeout=160)
    assert r.status_code == status, (path, r.status_code, r.text[:250])
    if status == 200:
        return r.json()


t = str(call("tenants", {"name": "Planner-"+uuid4().hex})["id"])
api = "studio/"+t+"/"
call(t+"/resources", dict(name="办公终端", total=4, kind="STOCK"))
body = dict(goal="核查办公终端库存和订单", maxSteps=4, requestKey=uuid4().hex)
call(api+"plan", body, staff, 403)
call(api+"plan", dict(body, maxSteps=7), status=400)
with ThreadPoolExecutor(2) as pool:
    a, b = pool.map(lambda _: call(api+"plan", body), range(2))
assert a == b == call(api+"plans")[0]
assert 2 <= a["steps"] <= 4 and a["trace"][-1]["agent"] == "reviewer"
assert a["evidence"] and a["modelCalls"] <= a["steps"]+2
if args.require_model:
    assert a["mode"] == "openai" and a["modelCalls"] >= 1
    assert any(step["agent"] == "reviewer" and step["source"] == "openai" for step in a["trace"])
call(api+"plan", dict(body, goal="另一个目标"), status=409)
small = call(api+"plan", dict(body, maxSteps=1, requestKey=uuid4().hex))
assert not any(step["source"] == "history" for step in a["trace"])
assert any(step["source"] == "history" and step["action"] == "rank" for step in small["trace"])
assert small["trace"][-1]["source"]=="guard"
assert small["status"] == "needs_review" and small["stopReason"] == "step_budget"
# One step: an empty policy lookup should give way to live stock on the next similar goal.
if not args.require_model:
    def limited():
        return call(api+"plan", dict(goal="查询库存和差旅制度", maxSteps=1, requestKey=uuid4().hex))
    cold = limited()
    assert not cold["evidence"] and cold["status"]=="needs_review"
    warm = limited()
    assert warm["status"]=="needs_review" and warm["evidence"][0]["tool"]=="availability"
    assert any(s["source"]=="history" and "policy 0/1" in s["observation"] for s in warm["trace"])
    assert call(api+"plans")[0]==warm
    call(api+"documents",dict(title="差旅制度",body="申请差旅需提供行程计划并获得主管审批。",restricted=False))
    reset=limited()
    assert not any(s["source"]=="history" for s in reset["trace"])
call(t+"/members", dict(userId=2, role="MEMBER", org="总部"))
assert call(api+"plans", token=staff) == []
print("planning OK", a["mode"], a["steps"], a["modelCalls"])
