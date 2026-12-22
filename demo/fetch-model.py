"""Prepare Windows x64 llama.cpp and Qwen for demo/start.ps1 -LocalModel."""
import hashlib
from pathlib import Path
import tempfile
import zipfile

import requests


BASE = Path(__file__).resolve().parents[1] / "logs" / "llm"
MODEL = "Qwen_Qwen3-1.7B-Q4_K_M.gguf"
MODEL_SHA = "72c5c3cb38fa32d5256e2fe30d03e7a64c6c79e668ad84057e3bd66e250b24fb"
ZIP_SHA = "affdf5a87f6bf6cc6ace883b0c848b80b85fc5303aa399fe3834906fee840fa6"
REPO = "bartowski/Qwen_Qwen3-1.7B-GGUF"


def release_url():
    response = requests.get("https://api.github.com/repos/ggml-org/llama.cpp/releases/tags/b13598", timeout=30)
    response.raise_for_status()
    asset = next(a for a in response.json()["assets"] if a["name"].endswith("win-vulkan-x64.zip"))
    if asset.get("digest") != "sha256:" + ZIP_SHA:
        raise ValueError("Unexpected llama.cpp release digest")
    return asset["browser_download_url"]


def model_url():
    response = requests.get(f"https://huggingface.co/api/models/{REPO}?blobs=true", timeout=30)
    response.raise_for_status()
    meta = response.json()
    item = next(i for i in meta["siblings"] if i["rfilename"] == MODEL)
    if item["lfs"]["sha256"] != MODEL_SHA:
        raise ValueError("Unexpected Qwen model digest")
    return f"https://huggingface.co/{REPO}/resolve/{meta['sha']}/{MODEL}?download=true"


def verify(path, expected):
    with path.open("rb") as source:
        if hashlib.file_digest(source, "sha256").hexdigest() != expected:
            raise ValueError(f"Checksum mismatch for {path}. Inspect before retrying.")


def fetch(name, expected, get_url):
    target = BASE / name
    if target.exists():
        verify(target, expected)
    else:
        print(f"Downloading {name}", flush=True)
        with tempfile.TemporaryDirectory(dir=BASE) as directory:
            partial = Path(directory) / name
            with requests.get(get_url(), stream=True, timeout=(15, 90)) as response:
                response.raise_for_status()
                with partial.open("wb") as output:
                    for chunk in response.iter_content(1024 * 1024):
                        output.write(chunk)
            verify(partial, expected)
            partial.replace(target)
    print(f"Verified {name} ({target.stat().st_size:,} bytes)", flush=True)
    return target


def main():
    BASE.mkdir(parents=True, exist_ok=True)
    archive = fetch("llama.zip", ZIP_SHA, release_url)
    fetch(MODEL, MODEL_SHA, model_url)
    with zipfile.ZipFile(archive) as bundle:
        for item in bundle.infolist():
            destination = (BASE / item.filename).resolve()
            if not destination.is_relative_to(BASE.resolve()):
                raise ValueError("Invalid release path")
            if destination.is_file():
                with destination.open("rb") as existing, bundle.open(item) as packed:
                    if hashlib.file_digest(existing, "sha256").digest() == hashlib.file_digest(packed, "sha256").digest():
                        continue
            bundle.extract(item, BASE)
    print("Ready. Start with pwsh -File demo/start.ps1 -LocalModel")


if __name__ == "__main__":
    main()
