"""HTTP regression for disposable FlowMind tenants only."""
import json
import time
from uuid import uuid4

GOAL = "需求20件，核对实际发放、预占、可用和已批在途，评估净采购数量。"
CASES = (("打印机卡纸，请创建维修工单", "TICKET"),
         ("请从仓库领用两件采集卡", "STOCK"),
         ("请提交两件采集卡的采购申请", "PURCHASE"),
         ("前台机器又吞纸了，麻烦派人来看看", "TICKET"),
         ("仓里现成的采集卡给我两块，今天来取", "STOCK"),
         ("库里没有这种采集卡，请向供应商订两块", "PURCHASE"))


def check(ok, label):
    if not ok:
        raise RuntimeError("Agent evaluation: " + label)


def key():
    return uuid4().hex


def emit(**metrics):
    print("AGENT_VALUE " + json.dumps(metrics, sort_keys=True), flush=True)


def score_team(run, issued, incoming):
    check(run["status"] == "NEEDS_REVIEW" and run["replans"] == 1, "missing-policy review")
    check(not run.get("draft") and not run.get("orderId"), "unexpected purchase")
    check(run["tokens"] == 0, "offline tokens")
    results = {}
    for task in run["tasks"]:
        check(task["status"] == "COMPLETED", "incomplete task " + task["tool"])
        result = task["result"]
        if task["tool"] != "planner":
            check(result["mode"] == "offline", "unexpected model")
        results[task["tool"]] = result
    stock, issues, orders = (results[k] for k in ("inventory", "consumption", "inbound"))
    check(issues["fullScope"] and orders["fullScope"], "partial scope")
    check(sorted(issues["documentIds"]) == sorted(issued), "issue evidence")
    check(orders["documentIds"] == [incoming] and orders["pending"] == 0, "inbound evidence")
    review = results["review"]
    check(review["reviewRequired"] and "缺少适用采购制度" in review["reasons"], "review reason")
    actual = dict(total=stock["total"], reserved=stock["reserved"], available=stock["available"],
                  issued=issues["consumed"], inbound=orders["inbound"],
                  net=review["netQuantity"], cents=review["costCents"])
    expected = dict(total=15, reserved=4, available=11, issued=5, inbound=3, net=6, cents=600)
    check(actual == expected, f"expected {expected}, got {actual}")
    return actual


class Probe:
    def __init__(self, api, admin, team, call):
        base = f"{api}/flow/{team}/"
        self.studio = f"{api}/flow/studio/{team}/"
        self.docs = base + "documents"
        self.call, self.admin = call, admin
        check(not call(self.studio + "documents", admin)[1], "requires empty KB")
        self.resource = call(base + "resources", admin, dict(kind="STOCK", name="采集卡", total=20))[1]["id"]

    def ids(self):
        return {d["id"] for d in self.call(self.docs, self.admin)[1]}

    def support(self, actor, message, quantity, expected_status="WAITING_CONFIRMATION"):
        start = time.monotonic()
        run = self.call(self.studio + "runs", actor, dict(requestKey=key(), workflowId="support",
                        message=message, resourceId=self.resource, quantity=quantity,
                        startAt="2099-01-01T10:00", endAt="2099-01-01T11:00"))[1]
        elapsed = round((time.monotonic() - start) * 1000)
        check(run["status"] == expected_status and not run.get("orderId"), "confirmation gate")
        return run, elapsed, self.studio + "runs/" + run["id"]


def verify(api, admin, member, team, call):
    p = Probe(api, admin, team, call)

    def create(kind, qty, *actions):
        doc = call(p.docs, member, dict(requestId=key(), title="采集卡", type=kind,
                                       resourceId=p.resource, quantity=qty))[1]
        for action, batch in actions:
            body = dict(requestId=key(), action=action, version=doc["version"])
            if batch:
                body["quantity"] = batch
            doc = call(f"{p.docs}/{doc['id']}/actions", admin, body)[1]
        return doc["id"]

    approve = ("APPROVE", None)
    cancelled = create("STOCK", 8, approve, ("COMPLETE", 3), ("CANCEL", None))
    partial = create("STOCK", 6, approve, ("COMPLETE", 2))
    incoming = create("PURCHASE", 3, approve)
    before = p.ids()
    teams = p.studio + "teams"
    call(teams, member, dict(requestKey=key(), goal="核账", resourceId=p.resource,
                            scenario="INVENTORY_AUDIT"), expected=403)
    payload = dict(requestKey=key(), goal=GOAL, resourceId=p.resource, quantity=20,
                   unitPriceCents=100, budgetCents=2000)
    start = time.monotonic()
    run = call(teams, admin, payload)[1]
    url = teams + "/" + run["id"]
    while run["status"] == "RUNNING":
        check(time.monotonic() - start < 60, "team timeout")
        time.sleep(.25)
        run = call(url, admin)[1]
    elapsed = round((time.monotonic() - start) * 1000)
    facts = score_team(run, [cancelled, partial], incoming)
    call(url + "/confirm", admin, {}, expected=409)
    check(call(teams, admin, payload)[1]["id"] == run["id"], "team replay")
    check(p.ids() == before, "team wrote a document")
    emit(path="team", ms=elapsed, status=run["status"], tasks=len(run["tasks"]),
         replans=run["replans"], tokens=run["tokens"], **facts)

    control, ms, url = p.support(admin, GOAL, 20, "COMPLETED")
    steps = {step["tool"]: step["result"] for step in control["steps"]}
    check(control["mode"] == "offline" and "即时缺口 9" in steps["diagnose"]
          and "在途" in steps["diagnose"], "support gap")
    check("未检索到" in steps["policy"], "support policy")
    check("draft" not in control, "diagnosis must not produce an order draft")
    call(url + "/confirm", admin, {}, expected=409)
    check(p.ids() == before, "support wrote a document")
    emit(path="support", ms=ms, mode=control["mode"], draft=None,
         immediate_gap=9, status=control["status"], tokens=control["tokens"])

    ticket, _, url = p.support(member, CASES[0][0], 1)
    check(ticket["draft"]["type"] == "TICKET" and p.ids() == before, "ticket draft")
    confirm = url + "/confirm"
    call(confirm, admin, {}, expected=404)
    check(p.ids() == before, "another actor confirmed")
    first = call(confirm, member, {})[1]
    replay = call(confirm, member, {})[1]
    check(first["status"] == replay["status"] == "CONFIRMED" and
          first["orderId"] == replay["orderId"] and first["orderId"] not in before and
          p.ids() == before | {first["orderId"]}, "confirmation replay")
    emit(path="ticket", confirmations=2, new_documents=1)
    route_cases(p, member, False)


def verify_qwen(api, admin, member, team, call):
    route_cases(Probe(api, admin, team, call), member, True)


def route_cases(p, member, qwen):
    path = "qwen" if qwen else "offline"
    before = p.ids()
    valid = correct = indirect = 0
    for index, (message, expected) in enumerate(CASES, 1):
        run, ms, url = p.support(member, message, 2)
        actual = run["draft"]["type"]
        ok = ((run["mode"], run["model"]) == ("openai", "local-qwen3") if qwen
              else run["mode"] == "offline")
        valid += ok
        correct += ok and expected == actual
        indirect += ok and expected == actual and index > 3
        emit(path=path, case=index, expected=expected, draft=actual,
             model_choice=run.get("modelChoice"), mode=run["mode"], model=run["model"],
             tokens=run["tokens"], ms=ms)
        p.call(url + "/cancel", member, {})
        check(p.ids() == before, "model wrote a document")
    emit(path=path + "-summary", valid=valid, correct=correct, indirect=indirect, total=len(CASES))
    check(valid == len(CASES), "unexpected mode or degraded model")
