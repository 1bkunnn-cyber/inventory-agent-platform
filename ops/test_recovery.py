"""Offline recovery checks using real archive I/O and no database processes."""
import io
from pathlib import Path
import secrets
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from cryptography.exceptions import InvalidTag

import recovery as r


class RecoveryTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "backup"
        self.key = secrets.token_bytes(32)
        self.metadata = dict(schema="portfolio", source="server-a", views=[],
                             counts=dict.fromkeys(r.REQUIRED, "1"), utc="2026-12-23T00:00:00Z")
        self.db = r.Database(directory.name, 3306, "mms", "fixture", "portfolio")

    def save(self, data=b"SELECT 1;\n", **changes):
        r.write_archive(io.BytesIO(data), self.path, self.key, self.metadata | changes)

    def test_count_migration_compatibility(self):
        with patch.object(self.db, "query", return_value="0") as query:
            self.db.reconcile()
            self.assertFalse(any("FROM flow_adjustment" in call.args[0] for call in query.call_args_list))
        with patch.object(self.db, "query", return_value="1") as query:
            with self.assertRaisesRegex(ValueError, "Incomplete stock count migration"):
                self.db.reconcile()
            self.assertEqual(query.call_count, 1)

    def test_reconciliation_rejects_both_sides_of_count_mismatch(self):
        for table, label in (("flow_stock_count", "count"), ("flow_adjustment", "adjustment")):
            def query(statement):
                if "information_schema.tables" in statement:
                    return "2"
                if "FROM flow_resource r" in statement:
                    self.assertIn("sum(a.delta) FROM flow_adjustment", statement)
                return "1" if statement.startswith("SELECT count(*) FROM " + table) else "0"
            with self.subTest(table=table), patch.object(self.db, "query", side_effect=query):
                with self.assertRaisesRegex(ValueError, "Inconsistent " + label):
                    self.db.reconcile()

    def test_multiple_chunks_round_trip(self):
        data = bytes(range(256)) * (2 * r.CHUNK // 256) + b"end\n"
        self.save(data)
        with r.open_archive(self.path, self.key) as (metadata, sql):
            self.assertEqual(metadata, self.metadata)
            self.assertEqual(sql.read(), data)

    def test_fresh_nonce_for_identical_input(self):
        self.save()
        other = self.path.with_suffix(".second")
        r.write_archive(io.BytesIO(b"SELECT 1;\n"), other, self.key, self.metadata)
        nonce = slice(len(r.MAGIC), len(r.MAGIC) + 12)
        self.assertNotEqual(self.path.read_bytes()[nonce], other.read_bytes()[nonce])

    @patch("recovery.subprocess.run")
    def test_reject_before_database_access(self, run):
        self.save()
        raw = self.path.read_bytes()
        with self.assertRaises(InvalidTag):
            self.db.restore(self.path, secrets.token_bytes(32))
        for cut in (1, 16, len(raw) - 2):
            with self.subTest(truncate=cut):
                self.path.write_bytes(raw[:-cut])
                with self.assertRaises((InvalidTag, ValueError)):
                    self.db.restore(self.path, self.key)
        for index in (0, len(r.MAGIC), len(r.MAGIC) + 12, len(raw) - 17, len(raw) - 1):
            with self.subTest(offset=index):
                changed = bytearray(raw)
                changed[index] ^= 1
                self.path.write_bytes(changed)
                with self.assertRaises((InvalidTag, ValueError)):
                    self.db.restore(self.path, self.key)
        run.assert_not_called()

    @patch("recovery.subprocess.run")
    def test_authenticated_but_invalid_metadata(self, run):
        for changes in (dict(counts={}), dict(schema="invalid-name"), dict(schema="another")):
            with self.subTest(changes=changes):
                self.path.unlink(missing_ok=True)
                self.save(**changes)
                with self.assertRaises(ValueError):
                    self.db.restore(self.path, self.key)
        run.assert_not_called()

    @patch("recovery.subprocess.run")
    def test_existing_backup_preserved(self, run):
        self.path.write_bytes(b"previous")
        with self.assertRaises(FileExistsError):
            self.save()
        with self.assertRaises(FileExistsError):
            self.db.snapshot(self.path, self.key)
        self.assertEqual(self.path.read_bytes(), b"previous")
        run.assert_not_called()

    @patch("recovery.subprocess.run")
    def test_same_instance_rejected(self, run):
        self.save()
        with patch.object(self.db, "query", return_value="server-a") as query:
            with self.assertRaisesRegex(ValueError, "different server"):
                self.db.restore(self.path, self.key)
            query.assert_called_once_with("SELECT @@server_uuid", True)
        run.assert_not_called()

    @patch("recovery.subprocess.run")
    def test_existing_schema_stops_before_import(self, run):
        self.save()
        error = subprocess.CalledProcessError(1, "mysql")
        with patch.object(self.db, "query", side_effect=["server-b", error]) as query:
            with self.assertRaises(subprocess.CalledProcessError):
                self.db.restore(self.path, self.key)
            query.assert_called_with("CREATE DATABASE portfolio CHARACTER SET utf8mb4", True)
        run.assert_not_called()


if __name__ == "__main__":
    unittest.main()
