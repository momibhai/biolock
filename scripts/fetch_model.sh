#!/usr/bin/env bash
# Download a MobileFaceNet-family face-embedding TFLite model into the app assets.
# Tries several public sources and keeps the first valid TFLite file.
# A valid TFLite flatbuffer carries the identifier "TFL3" at byte offset 4.
set -uo pipefail

DEST="app/src/main/assets/mobilefacenet.tflite"
mkdir -p "$(dirname "$DEST")"

CANDIDATES=(
  "https://huggingface.co/spaces/Martlgap/LiveFaceID/resolve/main/models/mobileNet.tflite"
  "https://huggingface.co/spaces/Martlgap/LiveFaceID/resolve/main/mobileNet.tflite"
  "https://github.com/estebanuri/face_recognition/raw/master/android/facerecognition/src/main/assets/mobile_face_net.tflite"
  "https://github.com/shubham0204/FaceRecognition_With_FaceNet_Android/raw/master/app/src/main/assets/mobile_face_net.tflite"
  "https://huggingface.co/datasets/Martlgap/faceidlight/resolve/main/mobileNet.tflite"
)

is_valid_tflite() {
  local f="$1"
  [ -f "$f" ] || return 1
  local size
  size=$(stat -c%s "$f" 2>/dev/null || echo 0)
  # between 1 MB and 40 MB
  [ "$size" -ge 1000000 ] && [ "$size" -le 40000000 ] || return 1
  # identifier "TFL3" at offset 4
  local magic
  magic=$(dd if="$f" bs=1 skip=4 count=4 2>/dev/null)
  [ "$magic" = "TFL3" ]
}

for url in "${CANDIDATES[@]}"; do
  echo ">> trying $url"
  if curl -fsSL --retry 3 -o "$DEST" "$url"; then
    if is_valid_tflite "$DEST"; then
      echo ">> OK: valid TFLite from $url ($(stat -c%s "$DEST") bytes)"
      exit 0
    else
      echo ">> downloaded but not a valid TFLite (size $(stat -c%s "$DEST" 2>/dev/null)); first bytes:"
      head -c 64 "$DEST" | od -c | head -3
      rm -f "$DEST"
    fi
  else
    echo ">> download failed"
  fi
done

echo "ERROR: could not obtain a valid face model from any source." >&2
exit 1
