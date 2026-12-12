#!/usr/bin/env python3
"""Downloads the pinned llama.cpp source and the official Qwen GGUF (size + SHA-256 verified)."""
import hashlib, json, pathlib, shutil, subprocess, urllib.request
ROOT = pathlib.Path(__file__).resolve().parent.parent
REPO, NAME, TAG = "Qwen/Qwen2.5-0.5B-Instruct-GGUF", "qwen2.5-0.5b-instruct-q4_k_m.gguf", "b13209"
assets, src = ROOT / "app/src/main/assets/models", ROOT / "third_party/llama.cpp"
assets.mkdir(parents=True, exist_ok=True)
if not src.exists():
    subprocess.run(["git", "clone", "--depth", "1", "--branch", TAG,
                    "https://github.com/ggml-org/llama.cpp", str(src)], check=True)
tree = json.load(urllib.request.urlopen(f"https://huggingface.co/api/models/{REPO}/tree/main"))
info = next(f for f in tree if f["path"] == NAME)["lfs"]  # published sha256 and size
def valid(p):
    if not p.exists() or p.stat().st_size != info["size"]: return False
    h = hashlib.sha256()
    with p.open("rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""): h.update(block)
    return h.hexdigest() == info["oid"] and p.open("rb").read(4) == b"GGUF"
model = assets / NAME
if not valid(model):
    part = model.with_suffix(".part")
    urllib.request.urlretrieve(f"https://huggingface.co/{REPO}/resolve/main/{NAME}", part)
    if not valid(part): raise SystemExit("Model verification FAILED")
    part.replace(model)
shutil.copy(src / "LICENSE", assets / "LICENSE-llama.cpp.txt")
urllib.request.urlretrieve(f"https://huggingface.co/{REPO}/resolve/main/LICENSE", assets / "LICENSE-Qwen.txt")
print(f"OK: {NAME}, {info['size']} bytes, sha256 verified")
