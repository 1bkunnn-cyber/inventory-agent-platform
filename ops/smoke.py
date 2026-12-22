"""Exercise the isolated Compose deployment through its loopback-only web port."""
from concurrent.futures import ThreadPoolExecutor
import json
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

API = "http://127.0.0.1:25173/api/"


def send(path, token=None, body=None, method="GET", key=None, expected=200):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if key:
        headers["Idempotency-Key"] = key
    payload = json.dumps(body).encode() if body is not None else None
    request = Request(API + path, headers=headers, method=method, data=payload)
    try:
        with urlopen(request, timeout=30) as response:
            status, result = response.status, json.load(response)
    except HTTPError as exc:
        with exc:
            if exc.code != expected:
                raise RuntimeError(f"{method} {path} returned HTTP {exc.code}") from None
            status, result = exc.code, json.load(exc)
    if status != expected or result["code"] != expected:
        raise RuntimeError(f"{method} {path} expected {expected}, got {status}/{result['code']}")
    return result.get("data")


def login(name):
    return send("users/login", body={"username": name, "password": "Demo2026!"},
                method="POST")["token"]


def main():
    manager, staff = login("manager"), login("staff")
    send("materials/page", expected=401)
    send("warehouses/alerts", staff, expected=403)
    if send("materials/page", manager)["total"] < 12:
        raise RuntimeError("Missing material seed data")

    # Seed item 2 starts below the low-stock threshold.
    before = send("materials/2", manager)["quantity"]
    key = uuid4().hex
    body = dict(materialId=2, quantity=1, urgency="普通", applyReason="smoke-" + key)
    path = "material-applications"
    with ThreadPoolExecutor(max_workers=2) as pool:
        ids = list(pool.map(lambda _: send(path, staff, body, "POST", key)["id"], range(2)))
    if ids[0] != ids[1]:
        raise RuntimeError("Concurrent submissions produced two orders")
    send(path, staff, dict(body, quantity=2), "POST", key, expected=409)
    decision = dict(id=ids[0], status="通过", reviewComments="CI")
    send(path + "/review", staff, decision, "PUT", expected=403)
    send(path + "/review", manager, decision, "PUT")
    balances = send("materials/reconciliation", manager)
    if not balances or any(row["actual"] != row["expected"] for row in balances):
        raise RuntimeError("Stock reconciliation failed")
    if next(row["actual"] for row in balances if row["id"] == 2) != before - 1:
        raise RuntimeError("Expected a single one-unit deduction")
    latest = send("materials/ledger?materialId=2", manager)[0]
    if latest["delta"] != -1:
        raise RuntimeError("Incorrect movement delta")

    deadline = time.monotonic() + 45
    while time.monotonic() < deadline:
        alerts = send("warehouses/alerts", manager)
        matches = [row for row in alerts if row["movementId"] == latest["id"]]
        if len(matches) == 1 and matches[0]["quantity"] == before - 1:
            print("Container smoke passed")
            return
        time.sleep(1)
    raise RuntimeError("Missing or inconsistent asynchronous stock alert")


if __name__ == "__main__":
    main()
