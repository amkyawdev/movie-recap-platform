#!/bin/bash
# Bundles one Nara Mini v1 voice into the APK so the app needs no download.
# Usage: tools/bundle-nara-voice.sh <voice>   (shoon|thazin|ko-banyar|htet-myat)
# NOTE: ~185 MB per voice; Android App Bundle base modules cap at 200 MB, so
# bundle at most one voice and keep the rest downloadable.
set -euo pipefail
VOICE="${1:?usage: $0 <shoon|thazin|ko-banyar|htet-myat>}"
BASE="https://huggingface.co/YeeNyunn/nara-mini-v1/resolve/main/onnx/${VOICE}"
DIR="$(cd "$(dirname "$0")/.." && pwd)/app/src/main/assets/nara/${VOICE}"
mkdir -p "$DIR"
for f in encoder.onnx decoder.onnx voice.json; do
  echo "→ $f"
  curl -fL --retry 3 -o "$DIR/$f" "$BASE/$f"
done
du -sh "$DIR"
echo "Done: rebuild the app; this voice no longer needs a download."
