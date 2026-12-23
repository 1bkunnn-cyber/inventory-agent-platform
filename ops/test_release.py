"""Exercise the independent verifier with deliberately altered archives."""
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile, ZipInfo

import verify_release as release
import package


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.archive = Path(temp.name) / "example.zip"
        self.commit = "a" * 40
        sources = patch.object(release, "SOURCES", frozenset({"README.md"}))
        sources.start()
        self.addCleanup(sources.stop)

    def write(self, mode="commit", name="README.md", body=b"ok", link=False):
        with ZipFile(self.archive, "w") as bundle:
            bundle.comment = self.commit.encode()
            if name:
                entry = ZipInfo(name)
                if link:
                    entry.external_attr = 0o120777 << 16
                bundle.writestr(entry, body)
            bundle.writestr(release.MANIFEST, release.canonical(
                mode, self.commit, {"README.md": release.sha(b"ok")}))
        digest = release.sha(self.archive.read_bytes())
        self.archive.with_suffix(".zip.sha256").write_text(f"{digest}  example.zip\n")

    def test_commit(self):
        self.write()
        self.assertEqual(release.verify(self.archive, self.commit)[:3], ("commit", self.commit, 1))
        with self.assertRaises(ValueError):
            release.verify(self.archive, "b" * 40)

    def test_local_build_includes_only_reviewed_files(self):
        root = self.archive.parent
        (root / "README.md").write_bytes(b"local edits")
        (root / ".env").write_bytes(b"excluded")
        (root / "scratch.py").write_bytes(b"excluded")
        with patch.object(package, "ROOT", root), patch.object(package, "SOURCES", release.SOURCES), \
                patch.object(package, "git", return_value=self.commit.encode()):
            package.build(root, True)
        archive = next(root.glob("*.zip"))
        self.assertEqual(release.verify(archive)[:3], ("worktree", self.commit, 1))
        with ZipFile(archive) as bundle:
            self.assertEqual(bundle.read("README.md"), b"local edits")
            entry = bundle.getinfo("README.md")
            self.assertEqual(entry.create_system, 3)
            self.assertEqual(entry.external_attr >> 16, 0o100644)
            self.assertEqual(set(bundle.namelist()), {"README.md", release.MANIFEST})

    def test_worktree_is_never_ci_release(self):
        self.write(mode="worktree")
        self.assertEqual(release.verify(self.archive)[0], "worktree")
        with self.assertRaises(ValueError):
            release.verify(self.archive, self.commit)

    def test_checksum_required(self):
        self.write()
        self.archive.write_bytes(self.archive.read_bytes() + b"changed")
        with self.assertRaises(ValueError):
            release.verify(self.archive)
        self.archive.with_suffix(".zip.sha256").unlink()
        with self.assertRaises(FileNotFoundError):
            release.verify(self.archive)

    def test_reject_even_with_recomputed_checksum(self):
        for options in (dict(body=b"changed"), dict(name=""), dict(name="../README.md"),
                        dict(link=True), dict(name=".env"), dict(name="ops/tmp.py"),
                        dict(name="readme.md"), dict(mode="unknown")):
            with self.subTest(options=options):
                self.write(**options)
                with self.assertRaises(ValueError):
                    release.verify(self.archive)


if __name__ == "__main__":
    unittest.main()
