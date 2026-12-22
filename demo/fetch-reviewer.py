"""Optional second local reviewer. Run with Python 3.11+ from repository root."""
from pathlib import Path
import hashlib
import requests

name = "Qwen3-4B-Instruct-2507-Q4_K_M.gguf"
url = (
    "https://huggingface.co/unsloth/Qwen3-4B-Instruct-2507-GGUF/resolve/a06e946bb6b655725eafa393f4a9745d460374c9/"
    + name
)
digest = "3605803b982cb64aead44f6c1b2ae36e3acdb41d8e46c8a94c6533bc4c67e597"
target = Path(__file__).resolve().parents[1] / "logs" / "llm" / name
target.parent.mkdir(exist_ok=True, parents=True)
tmp = target.with_suffix(".part")
if not target.exists():
    for attempt in range(5):
        start = tmp.stat().st_size if tmp.exists() else 0
        if start == 2497281120:
            break
        try:
            with requests.get(
                url, headers={"Range": f"bytes={start}-"}, stream=True, timeout=80
            ) as response:
                response.raise_for_status()
                if response.status_code == 206 and not response.headers.get(
                    "Content-Range", ""
                ).startswith(f"bytes {start}-"):
                    raise ValueError("Incorrect offset")
                with tmp.open("ab" if response.status_code == 206 else "wb") as out:
                    for chunk in response.iter_content(1024 * 1024):
                        out.write(chunk)
        except requests.RequestException as error:
            print(type(error).__name__, flush=True)
with (target if target.exists() else tmp).open("rb") as src:
    if hashlib.file_digest(src, "sha256").hexdigest() != digest:
        raise ValueError("Model download incomplete or checksum mismatch")
if not target.exists():
    tmp.replace(target)
print("Verified", name)
