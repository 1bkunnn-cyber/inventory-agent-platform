"""Build the committed Compose source package or an explicit local snapshot."""
import argparse
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile

from verify_release import MANIFEST, SOURCES, canonical, sha, verify

ROOT = Path(__file__).resolve().parents[1]


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT)


def local_file(name):
    path = ROOT / name
    if path.resolve(strict=True) != path or path.is_symlink() or not path.is_file():
        raise ValueError(f"Expected regular source file {name}")
    return path.read_bytes()


def build(out, worktree):
    commit = git("rev-parse", "HEAD").decode().strip()
    mode = "worktree" if worktree else "commit"
    out.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=out) as temp:
        source = Path(temp) / "source.zip"
        if not worktree:
            roots = sorted({name.split("/")[0] for name in SOURCES})
            git("archive", "--format=zip", "-o", str(source), commit, "--", *roots)
        else:
            with ZipFile(source, "w") as snapshot:
                for name in sorted(SOURCES):
                    snapshot.writestr(name, local_file(name))
        archive = Path(temp) / f"flowmind-{commit[:12]}{'-worktree' if worktree else ''}.zip"
        files = {}
        with ZipFile(source) as raw, ZipFile(archive, "w", ZIP_DEFLATED) as bundle:
            bundle.comment = commit.encode()
            for item in raw.infolist():
                if item.is_dir():
                    continue
                name = item.filename
                if name not in SOURCES or name in files:
                    raise ValueError(f"Unreviewed source {name}")
                data = raw.read(item)
                files[name] = sha(data)
                bundle.writestr(item, data, ZIP_DEFLATED)
            bundle.writestr(MANIFEST, canonical(mode, commit, files))
        checksum = archive.with_suffix(".zip.sha256")
        checksum.write_text(f"{sha(archive.read_bytes())}  {archive.name}\n", encoding="ascii", newline="\n")
        result = verify(archive, None if worktree else commit)
        archive.replace(out / archive.name)
        checksum.replace(out / checksum.name)
        print(archive.name, *result)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--worktree", action="store_true")
    args = parser.parse_args()
    build(args.output.resolve(), args.worktree)
