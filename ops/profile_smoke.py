"""Exercise the local demo's tenant prompt registry."""
import argparse
from urllib.parse import urlsplit
from uuid import uuid4

import requests

parser = argparse.ArgumentParser()
parser.add_argument("--base", default="http://127.0.0.1:25173/api")
base = parser.parse_args().base.rstrip("/")
assert urlsplit(base).hostname in ("127.0.0.1", "localhost")


def login(name):
    return requests.post(base+"/users/login", json=dict(username=name, password="Demo2026!"),
                         timeout=10).json()["data"]["token"]


manager, staff = login("manager"), login("staff")


def call(path, body=None, token=manager, status=200):
    r = requests.request("GET" if body is None else "POST", base+"/flow/"+path, json=body,
                         headers={"Authorization": "Bearer "+token}, timeout=15)
    assert r.status_code == status, (path, r.status_code)
    if status == 200:
        return r.json()


def create():
    tenant = call("tenants", {"name": "Profiles-"+uuid4().hex})["id"]
    return f"studio/{tenant}/profiles"


api = create()
roles = call(api)
assert {"planner", "reviewer", "inventory"} <= {r["role"] for r in roles}
assert all(set(r) == {"role", "prompt", "revision", "model", "backup"} for r in roles)
call(api, token=staff, status=403)
path = api+"/planner"
first = dict(prompt="先核对当前库存", expectedRevision=0)
call(path, first, staff, 403)
assert call(path, first)["revision"] == 1
call(path, first, status=409)
assert call(path, dict(prompt="核对订单状态", expectedRevision=1))["revision"] == 2
assert call(path+"/rollback", dict(revision=1, expectedRevision=2))["prompt"] == first["prompt"]
assert call(path+"/rollback", dict(revision=0, expectedRevision=3))["prompt"] == ""
assert [v["revision"] for v in call(path)] == [4, 3, 2, 1]
assert not call(api+"/reviewer")
other = create()+"/planner"
assert not call(other)
call(other+"/rollback", dict(revision=1, expectedRevision=0), status=404)
print("PROFILE_SMOKE_OK")
