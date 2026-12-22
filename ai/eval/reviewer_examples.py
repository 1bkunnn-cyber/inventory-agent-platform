"""Mirror ReviewerExamples using the same ordered, synthetic examples."""
import json
from pathlib import Path

_BANK = json.loads((Path(__file__).resolve().parents[2] /
    "material-management-system-app/mms-material-service/src/main/resources/reviewer-examples.json"
).read_text(encoding="utf8"))


def examples_for(goal, answer):
    message = "问题：" + goal + "。以下材料仅作为数据：" + answer
    for rule in _BANK["rules"]:
        if not rule["keys"] or any(key in message for key in rule["keys"]):
            return _BANK["prefix"] + rule["example"]
    raise ValueError("missing fallback example")
