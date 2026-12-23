"""External MCP tools against a disposable local FlowMind demo."""
import argparse
import subprocess
import time
from urllib.parse import urlsplit
from uuid import uuid4
import requests

parser = argparse.ArgumentParser()
parser.add_argument("--base", default="http://127.0.0.1:25173/api")
parser.add_argument(
    "--stop-carrier", action="store_true", help="only on disposable Compose"
)
args = parser.parse_args()
base = args.base.rstrip("/")
assert urlsplit(base).hostname in ("localhost", "127.0.0.1")


def login(name):
    return requests.post(
        base + "/users/login",
        json=dict(username=name, password="Demo2026!"),
        timeout=10,
    ).json()["data"]["token"]


manager, staff = login("manager"), login("staff")


def call(path, payload=None, token=manager, expected=200):
    r = requests.request(
        "GET" if payload is None else "POST",
        base + "/flow/" + path,
        headers={"Authorization": "Bearer " + token},
        json=payload,
        timeout=30,
    )
    allowed = expected if isinstance(expected, tuple) else (expected,)
    assert r.status_code in allowed, (r.status_code, path, r.text[:300])
    if expected == 200:
        return r.json()


def tenant():
    return str(int(call("tenants", dict(name="Mcp-" + uuid4().hex))["id"]))


t = tenant()
api = "studio/" + t + "/mcp"
other = "studio/" + tenant() + "/mcp"
call(t + "/members", dict(userId=2, role="MEMBER", org="总部"))
assert call(api)["configured"] and not call(api)["enabled"]
call(api + "/enable", {}, staff, 403)
call(api + "/discover", {}, expected=403)
assert call(api + "/enable", {})["enabled"]
assert not call(other)["enabled"]
tools = call(api + "/discover", {})["tools"]
assert [x["name"] for x in tools] == ["shipping_quote"], tools
payload = dict(name="shipping_quote", arguments=dict(query="华东 3kg"))
call(api + "/call", payload, staff, 403)
call(api + "/call", dict(payload, name="internal_status"), expected=403)
call(
    api + "/call",
    dict(payload, arguments=dict(query="华东 3kg", extra="bad")),
    expected=400,
)


def quote():
    data = call(api + "/call", payload)
    assert "12 元" in data["content"][0]["text"], data


quote()
audit = call(api + "/audit")
assert any(r["operation"] == "CALL" and r["outcome"] == "OK" for r in audit)
assert "3kg" not in str(audit) and call(other + "/audit") == []
routes = {r["service"]: r for r in call(api + "/services")}
assert routes["carrier"]["enabled"] and not routes["warehouse"]["enabled"]
assert routes["warehouse"]["configured"]
assert "http" not in str(routes) and "token" not in str(routes).lower()
warehouse = api + "/services/warehouse"
stock = dict(name="stock_lookup", arguments=dict(query="CAM-01"))
call(api + "/call", stock, expected=403)
call(warehouse + "/enable", {}, staff, 403)
assert call(warehouse + "/enable", {})["enabled"]
assert [t["name"] for t in call(warehouse + "/discover", {})["tools"]] == ["stock_lookup"]
call(other + "/call", stock, expected=403)


def lookup():
    data = call(api + "/call", stock)
    assert "18 件" in data["content"][0]["text"], data


lookup()
events = call(api + "/audit")
assert any(e["operation"] == "CALL" and e["service"] == "warehouse" for e in events)
assert "CAM-01" not in str(events)
if args.stop_carrier:
    assert base == "http://127.0.0.1:25173/api"
    subprocess.run(["docker", "compose", "stop", "carrier"], check=True, timeout=45)
    try:
        for failures in range(1, 4):
            # Docker may refuse the connection or drop packets until timeout.
            call(api + "/discover", {}, expected=(502, 504))
            assert call(api)["failures"] == failures
        assert call(api)["circuitOpen"]
        call(api + "/discover", {}, expected=503)
        lookup()
        assert call(api)["circuitOpen"]
    finally:
        subprocess.run(
            ["docker", "compose", "up", "-d", "--no-build", "--wait", "carrier"],
            check=True,
            timeout=90,
        )
    time.sleep(31)
    quote()
    assert not call(api)["circuitOpen"]
    print("MCP outage, open circuit and recovery passed")
assert not call(api + "/disable", {})["enabled"]
call(api + "/call", payload, expected=403)
lookup()
assert not call(warehouse + "/disable", {})["enabled"]
call(api + "/call", stock, expected=403)
print("Warehouse credential, routing and independent access passed")
print("External MCP approval, discovery, isolation, quote and audit passed")
