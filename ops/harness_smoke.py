"""HTTP regression for an isolated synthetic demo. Only creates AI runs, never confirms drafts."""
import argparse
import json
import re
import time

from urllib.error import HTTPError
from urllib.request import HTTPRedirectHandler, ProxyHandler, Request, build_opener


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def check(condition, detail):
    if not condition:
        raise AssertionError(detail)


def smoke(base):
    check(re.fullmatch(r"http://(?:127\.0\.0\.1|localhost):(?:19999|25173)/api", base),
          "Use the isolated loopback demo gateway")
    client = build_opener(ProxyHandler({}), NoRedirect())
    tokens = {}

    def call(path, body=None, role="manager", status=200):
        headers = {"Authorization": "Bearer " + tokens[role]} if role else {}
        headers["Content-Type"] = "application/json"
        payload = json.dumps(body).encode() if body is not None else None
        request = Request(base + "/" + path, data=payload, headers=headers)
        try:
            response = client.open(request, timeout=35)
        except HTTPError as error:
            response = error
        with response:
            check(response.code == status, f"{path} HTTP {response.code}, expected {status}")
            if status != 200:
                return None
            data = json.load(response)
            return data if path.startswith("ai/") else data["data"]

    for user in ("manager", "staff"):
        tokens[user] = call("users/login", dict(username=user, password="Demo2026!"), None)["token"]

    seed = {i: call(f"materials/{i}") for i in (1, 2, 5)}
    for i, name in [(1, "千兆交换机"), (2, "工业路由器"), (5, "温湿度传感器")]:
        check(seed[i]["materialNumber"] == f"M-{i:04}" and seed[i]["name"] == name, "missing demo seed")
    check(seed[5]["quantity"] > 50 and seed[2]["quantity"] <= 50, "requires seeded high and low stock")

    def wait(run, status="COMPLETED"):
        deadline = time.monotonic() + 35
        while run["status"] == "RUNNING":
            check(time.monotonic() < deadline, "run timed out")
            time.sleep(.1)
            run = call("ai/runs/" + run["id"])
        check(run["status"] == status and not run.get("applicationId"), (run["id"], run["status"]))
        check(all(s["status"] == "COMPLETED" and s["attempt"] == run["attempt"] for s in run["steps"]),
              "invalid step audit")
        return run

    def ask(message, parent=None, status="COMPLETED"):
        body = dict(message=message)
        if parent:
            body.update(parentRunId=parent["id"], conversationId=parent["conversationId"])
        return wait(call("ai/runs", body), status)

    first = ask("物资 #5 库存")
    second = ask("物资 #2 库存", first)
    check(second["steps"][0]["args"]["materialId"] == 2, "second turn did not switch material")
    branch = ask("它的库存呢", first)
    check(branch["parentRunId"] == first["id"] and branch["steps"][0]["args"]["materialId"] == 5,
          "selected branch lost its parent")
    call("ai/runs", dict(message="它的库存呢", parentRunId=first["id"]), "staff", 404)
    print("PASS parent selection and actor isolation")

    draft = ask("申请 1 个", branch, "WAITING_CONFIRMATION")
    path = "ai/runs/" + draft["id"]
    try:
        check(draft["draft"]["materialId"] == 5, "misbound draft")
        check(call(path + "/cancel", {})["status"] == "CANCELLED", "failed to cancel")
        resumed = wait(call(path + "/resume", {}), "WAITING_CONFIRMATION")
        check(resumed["attempt"] == 2 and resumed["draft"] == draft["draft"], "wrong retry context")
        prior, = resumed["attempts"]
        check(prior["status"] == "CANCELLED" and prior["attempt"] == 1 and prior["steps"] == draft["steps"],
              "lost cancelled attempt")
    finally:
        if call(path)["status"] in ("RUNNING", "WAITING_CONFIRMATION"):
            call(path + "/cancel", {})
    print("PASS cancellation, resume and attempt history")

    rows = call("materials/ledger?materialId=2&size=100")
    check(rows, "requires a synthetic movement for material #2")
    movement = rows[-1]
    mid = movement["id"]
    exact = ask(f"流水 #{mid}")
    proof = [row for row in exact["steps"][0]["evidence"] if row["type"] == "movement"]
    check([row["id"] for row in proof] == [mid] and proof[0]["sourceId"] == movement["sourceId"],
          "incorrect movement evidence")
    for message, hint in [(f"物资 #5 流水 #{mid}", "不匹配"), ("流水 #9223372036854775807", "未找到")]:
        run = ask(message)
        step, = run["steps"]
        check(step["name"] == "movement" and hint in run["answer"] and not step["evidence"], "wrong movement")
    print("PASS exact, mismatched and missing movements")

    control = ask("物资 #5 补货建议")
    check([s["name"] for s in control["steps"]] == ["replenish"], "unexpected high stock investigation")
    observed = ask("物资 #2 补货建议")
    steps = observed["steps"]
    check([s["name"] for s in steps] == ["replenish", "investigate"], "expected observation-driven investigation")
    check(steps[0]["evidence"][1]["thresholdGap"] > 0 and steps[1]["args"]["materialId"] == 2 and
          any(row["type"] == "reconciliation" and row["id"] == 2 for row in steps[1]["evidence"]),
          "investigation lost observed material")
    print(json.dumps(dict(result="PASS", observedRun=observed["id"], steps=[s["name"] for s in steps])))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", default="http://127.0.0.1:25173/api")
    smoke(parser.parse_args().base.rstrip("/"))
