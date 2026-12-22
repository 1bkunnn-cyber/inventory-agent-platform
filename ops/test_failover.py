"""Regression for a chunked HTTP 200 whose upstream dies mid-response."""
import unittest
from http.client import IncompleteRead
from unittest.mock import Mock, patch
from failover import observe


class FailoverTest(unittest.TestCase):
    def test_partial_body_counts_as_failure(self):
        event = Mock()
        event.is_set.side_effect = [False, False, True]
        with patch("failover.api", side_effect=[IncompleteRead(b"partial"), {"records":[{}]}]):
            counts = observe("unused", event)
        self.assertEqual(dict(counts), {"IncompleteRead":1, "200":1})

    def test_all_truncated_is_a_failed_exercise(self):
        event = Mock()
        event.is_set.side_effect = [False, True]
        with patch("failover.api", side_effect=IncompleteRead(b"partial")):
            with self.assertRaises(RuntimeError):
                observe("unused", event)


if __name__ == "__main__":
    unittest.main()
