"""Acceptance database only. Leaves one unapproved staff application."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import json
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import Request, urlopen
from uuid import uuid4


def check(condition, message):
    if not condition:
        raise AssertionError(message)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", default="http://127.0.0.1:25173/api")
    base = parser.parse_args().base.rstrip("/")
    if urlsplit(base).hostname not in {"localhost", "127.0.0.1", "::1"}:
        parser.error("Use the isolated loopback acceptance deployment")
    tokens = {}

    def call(path, role="staff", body=None, expected=200, stream=False):
        headers = {"Content-Type": "application/json"}
        if role:
            headers["Authorization"] = "Bearer " + tokens[role]
        if stream:
            headers["Accept"] = "text/event-stream"
        data = json.dumps(body).encode() if body is not None else None
        try:
            with urlopen(Request(base + "/" + path, data, headers), timeout=40) as response:
                check(response.status == expected, f"{path}: expected HTTP {expected}")
                if stream:
                    check(response.headers.get_content_type() == "text/event-stream", "not SSE")
                    return terminal(response, path.split("/")[2])
                result = json.load(response)
                if path.startswith("ai/"):
                    return result
                check(result["code"] == 200, path + " rejected")
                return result["data"]
        except HTTPError as error:
            with error:
                check(error.code == expected, f"{path}: HTTP {error.code}, expected {expected}")

    for role in ("manager", "staff"):
        login = call("users/login", None, {"username": role, "password": "Demo2026!"})
        tokens[role] = login["token"]
        if role == "staff":
            owner = login["id"]

    items = call("materials/page?size=100")["records"]
    item = next(row for row in items if row["quantity"] > 0)
    reason = "smoke-" + uuid4().hex
    message = f"申请物资 #{item['id']}，1件用于{reason}"
    start = call("ai/runs", body={"message": message})
    path = "ai/runs/" + start["id"]
    events = path + "/events"
    draft = call(events, stream=True)
    check(draft["status"] == "WAITING_CONFIRMATION", "missing confirmation boundary")
    check(draft["draft"] == dict(materialId=item["id"], quantity=1, applyReason=reason, urgency="普通"),
          "wrong draft")
    call(path, "manager", expected=404)
    call(events, "manager", expected=404, stream=True)
    call("ai/runs", "manager", {"message": "它的库存呢", "conversationId": start["conversationId"]}, 404)
    for action in ("confirm", "cancel", "resume"):
        call(path + "/" + action, "manager", {}, 404)
    cancelled = call(path + "/cancel", body={})
    check(cancelled["status"] == "CANCELLED" and not cancelled.get("draft"), "cancel failed")
    call(path + "/confirm", body={}, expected=409)
    call(path + "/resume", body={})
    restored = call(events, stream=True)
    check(restored["status"] == "WAITING_CONFIRMATION" and restored["draft"] == draft["draft"],
          "resume did not reconstruct the draft")
    orders = "material-applications/page?keyword=" + reason
    check(call(orders)["total"] == 0, "premature submission")

    def confirm(_):
        run = call(path + "/confirm", body={})
        check(run["status"] == "CONFIRMED" and run["applicationId"], "confirmation failed")
        return run["applicationId"]

    with ThreadPoolExecutor(max_workers=2) as pool:
        ids = list(pool.map(confirm, range(2)))
    check(ids[0] == ids[1] == confirm(None), "confirmation not idempotent")
    page = call(orders)
    check(page["total"] == 1, "expected exactly one application")
    order = page["records"][0]
    check(order["id"] == ids[0] and order["applicantId"] == owner and order["quantity"] == 1
          and order["materialId"] == item["id"] and order["status"] == "待审核", "incorrect persisted order")
    check(call("materials/" + str(item["id"]))["quantity"] == item["quantity"], "pending order changed stock")
    call(path + "/cancel", body={}, expected=409)
    call(path + "/resume", body={}, expected=409)
    print(f"PASS SSE, isolation, cancel/resume, concurrent confirmation and replay: application #{ids[0]}")


def terminal(response, run_id):
    event = version = None
    previous = -1
    for raw in response:
        line = raw.decode("utf8").rstrip("\r\n")
        if line.startswith("event:"):
            event = line[6:].strip()
        elif line.startswith("id:"):
            version = int(line[3:])
        elif line.startswith("data:"):
            run = json.loads(line[5:])
            check(event == "run" and run["id"] == run_id and version > previous, "invalid SSE event")
            previous = version
            if run["status"] != "RUNNING":
                return run
            event = version = None
    raise AssertionError("SSE closed before terminal event")


if __name__ == "__main__":
    main()
