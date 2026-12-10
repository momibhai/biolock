#!/usr/bin/env bash
# Download a MobileFaceNet/ArcFace (112x112) TFLite face-embedding model into the
# app assets, using huggingface_hub (handles LFS + Spaces correctly).
# A valid TFLite flatbuffer carries the identifier "TFL3" at byte offset 4.
set -euo pipefail

DEST="app/src/main/assets/mobilefacenet.tflite"
mkdir -p "$(dirname "$DEST")"

python3 -m pip install --quiet --upgrade "huggingface_hub>=0.23"

DEST="$DEST" python3 - <<'PY'
import os, sys, shutil
from huggingface_hub import hf_hub_download

dest = os.environ["DEST"]
# (repo_id, filename, repo_type) candidates, best match first.
# Martlgap mobileNet: ArcFace MobileNet, 112x112 input, (x-127.5)/128 preprocessing.
candidates = [
    ("Martlgap/LiveFaceID", "models/mobileNet.tflite", "space"),
    ("Warlord-K/FaceRecognition-InterIIT", "model.tflite", "space"),
]

def valid(path):
    try:
        if os.path.getsize(path) < 1_000_000:
            return False
        with open(path, "rb") as f:
            head = f.read(8)
        return len(head) >= 8 and head[4:8] == b"TFL3"
    except Exception:
        return False

for repo_id, filename, repo_type in candidates:
    try:
        print(f">> hf_hub_download {repo_id}:{filename} ({repo_type})", flush=True)
        p = hf_hub_download(repo_id=repo_id, filename=filename, repo_type=repo_type)
        if valid(p):
            shutil.copy(p, dest)
            print(f">> OK: {repo_id}/{filename} -> {dest} ({os.path.getsize(dest)} bytes)")
            sys.exit(0)
        else:
            print(f">> downloaded but not a valid TFLite: {p}")
    except Exception as e:
        print(f">> failed {repo_id}/{filename}: {e}")

print("ERROR: could not obtain a valid face model.", file=sys.stderr)
sys.exit(1)
PY
