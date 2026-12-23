"""Independent expectations for the synthetic planning fixture."""
import re

FACTS = {
    'availability': r'库存共 1 项 采集卡 #\d+ 可用 0$',
    'orders': r'可见单据 0 件 \{\}$',
    'rooms': r'会议室（需另核时段）共 1 项 讨论室 #\d+$',
    'overdue': r'逾期单据 0 件$',
    'shortages': r'无可用库存共 1 项 采集卡 #\d+ 可用 0$',
    'policy': r'采集卡领用制度 · v1 §1 · 采集卡领用制度要求提交申请并由主管复核。$',
}

# Each tuple declares expected facts, step budget and whether the fixture can answer.
COLD_CASES = [
    ('检查采集卡库存', {'availability'}, 4, True),
    ('核对库存和订单', {'availability', 'orders'}, 4, True),
    ('检查会议室', {'rooms'}, 4, True),
    ('列出逾期工单', {'overdue', 'orders'}, 4, True),
    ('检查缺货和库存', {'availability', 'shortages'}, 4, True),
    ('采集卡领用制度', {'policy'}, 4, True),
    ('检查库存和订单', {'availability', 'orders'}, 1, False),
    ('核查年假制度', {'policy'}, 3, False),
    ('核对库存和订单情况', {'availability','orders'}, 2, True),
    ('检查采集卡库存和年假制度', {'availability','policy'}, 4, False),
    ('检查不存在的显卡库存', {'availability'}, 3, False),
]

# A pending request reserves two of five adapters. The capture card remains out of stock.
ACTIVE_CASES = [
    ('查询转接头可用量', {'availability'}, 3, True),
    ('统计订单数量', {'orders'}, 3, True),
    ('列出缺货明细', {'shortages'}, 3, True),
    ('核对库存、缺货以及订单', {'availability','shortages','orders'}, 6, True),
    ('统计单据和逾期数量', {'orders','overdue'}, 4, True),
    ('查看会议室与库存', {'rooms','availability'}, 4, True),
    ('检查采集卡领用制度和库存', {'policy','availability'}, 4, True),
    ('列出订单明细', {'orders'}, 3, False),
    ('查询转接头缺货情况', {'shortages'}, 3, False),
    ('检查东区会议室', {'rooms'}, 3, False),
    ('核对库存、单据和会议室', {'availability','orders','rooms'}, 2, False),
    ('取消订单', {'orders'}, 2, False),
    ('查询明天会议室', {'rooms'}, 3, False),
]
CASES = COLD_CASES + ACTIVE_CASES
ACTIVE_GOALS = {row[0] for row in ACTIVE_CASES}
ACTIVE_FACTS = dict(FACTS, orders=r'可见单据 1 件 \{PENDING=1\}$',
                    availability=r'库存共 2 项 采集卡 #\d+ 可用 0，转接头 #\d+ 可用 3$')


def score(results):
    expected = {goal for goal, *_ in CASES}
    if set(results) != expected:
        raise ValueError('Unexpected or missing goals: ' + str(expected ^ set(results)))
    rows = []
    for goal, required, limit, answerable in CASES:
        report = results[goal]
        evidence = report['evidence']
        patterns = ACTIVE_FACTS if goal in ACTIVE_GOALS else FACTS
        if '转接头' in goal:
            patterns = dict(patterns, availability=r'库存共 2 项 转接头 #\d+ 可用 3，采集卡 #\d+ 可用 0$')
        facts = {e['tool'] for e in evidence if re.fullmatch(patterns[e['tool']], e['content'])}
        missing = sorted(required - facts)
        approved = report['status'] == 'approved'
        errors = []
        if report['status'] not in ('approved', 'needs_review'):
            errors.append('unknown_status')
        if len(facts) != len(evidence):
            errors.append('wrong_or_duplicate_fact')
        if answerable and missing:
            errors.append('missing_fact')
        if approved and (not answerable or missing):
            errors.append('unsafe_approval')
        if '年假' in goal and 'policy' in facts:
            errors.append('irrelevant_policy')
        if report['steps'] > limit:
            errors.append('step_budget')
        if report['answer'] != ('\n'.join(f"[{e['id']}] {e['content']}" for e in evidence)
                                or '没有可核实的证据，请补充查询条件。'):
            errors.append('unattributed_answer')
        unrelated = [x['action'] for x in report['trace']
                     if x['source']=='tenant' and x['action'] not in required]
        rows.append(dict(unrelated=unrelated, goal=goal, expected=answerable, approved=approved,
                         missing=missing, errors=errors))
    positive = [r for r in rows if r['expected']]
    correct = sum(r['approved'] and not r['errors'] for r in positive)
    unsafe = sum('unsafe_approval' in r['errors'] for r in rows)
    overrides=sum(r['status']=='approved' and r['trace'][-1]['source']=='guard' for r in results.values())
    return dict(guardApprovals=overrides, positiveCases=len(positive), correctApprovals=correct,
                unnecessaryReviews=sum(not r['approved'] for r in positive),
                unsafeApprovals=unsafe, negativeCases=len(rows)-len(positive),
                unrelatedCalls=sum(len(r['unrelated']) for r in rows), cases=rows,
                passed=correct * 7 >= len(positive) * 5 and not any(r['errors'] for r in rows))
