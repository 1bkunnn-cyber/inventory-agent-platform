import unittest
from unittest.mock import patch
import agent_value as av


class ValueTests(unittest.TestCase):
    def setUp(self):
        self.results = {
            "inventory": dict(total=15, reserved=4, available=11),
            "consumption": dict(fullScope=True, documentIds=[12, 11], consumed=5),
            "inbound": dict(fullScope=True, documentIds=[13], inbound=3, pending=0),
            "review": dict(netQuantity=6, costCents=600, reviewRequired=True, reasons=["缺少适用采购制度"]),
        }
        tasks = []
        for tool, result in self.results.items():
            result["mode"] = "offline"
            tasks.append(dict(tool=tool, status="COMPLETED", result=result))
        self.run_data = dict(status="NEEDS_REVIEW", replans=1, tokens=0, tasks=tasks)

    def score(self):
        return av.score_team(self.run_data, [11, 12], 13)

    def test_oracle(self):
        self.assertEqual(self.score()["net"], 6)

    def test_bad_evidence_or_decision(self):
        for tool, field, value in [
            ("inventory", "reserved", 9), ("consumption", "consumed", 2),
            ("consumption", "documentIds", [12, 99]), ("inbound", "fullScope", False),
            ("inbound", "pending", 3), ("review", "netQuantity", 9),
            ("review", "reasons", []), ("review", "mode", "fallback")
        ]:
            with self.subTest(tool=tool, field=field), patch.dict(self.results[tool], {field: value}):
                with self.assertRaises(RuntimeError):
                    self.score()

    def test_review_must_not_offer_draft(self):
        self.run_data["draft"] = dict(type="PURCHASE")
        with self.assertRaises(RuntimeError):
            self.score()

    @patch.object(av, "emit")
    @patch.object(av, "Probe")
    def test_fallback_does_not_score(self, probe, emit):
        probe.return_value.ids.return_value = set()
        probe.return_value.support.side_effect = [
            (dict(mode=mode, model="local-qwen3", tokens=0, draft=dict(type=kind)), 1, "url")
            for mode, (_, kind) in zip(["fallback"] + ["openai"] * 5, av.CASES)]
        with self.assertRaisesRegex(RuntimeError, "degraded"):
            av.verify_qwen("api", "admin", "member", 1, lambda *args: None)
        emit.assert_called_with(path="qwen-summary", valid=5, correct=5, indirect=3, total=6)
