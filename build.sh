#!/usr/bin/env bash
# Builds the Axion APK from ./source.
# - Automatically downloads sherpa-onnx-2.0.4.aar if not present in source/app/libs/
# - Builds signed release APK if ./signing/keystore.properties + keystore exist
# - Otherwise falls back cleanly to an installable signed debug APK
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SRC="$ROOT/source"
[ -f "$SRC/gradlew" ] || SRC="$(dirname "$(find "$ROOT/source" -maxdepth 2 -name gradlew | head -1)")"

# Ensure sherpa-onnx AAR dependency is present (not committed to git due to size)
AAR="$SRC/app/libs/sherpa-onnx-2.0.4.aar"
if [ ! -s "$AAR" ]; then
  echo "Downloading sherpa-onnx-2.0.4.aar..."
  mkdir -p "$(dirname "$AAR")"
  curl -fL --retry 3 -o "$AAR" \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar"
fi

[ -n "${ANDROID_HOME:-}" ] && echo "sdk.dir=$ANDROID_HOME" > "$SRC/local.properties"

TASK="assembleDebug"
OUT_SUBDIR="debug"
if [ -f "$ROOT/signing/keystore.properties" ] && [ -f "$ROOT/signing/lumi-release.jks" ]; then
  sed "s#^storeFile=.*#storeFile=$ROOT/signing/lumi-release.jks#" \
    "$ROOT/signing/keystore.properties" > "$SRC/keystore.properties"
  TASK="assembleRelease"
  OUT_SUBDIR="release"
elif [ -f "$SRC/keystore.properties" ]; then
  TASK="assembleRelease"
  OUT_SUBDIR="release"
else
  echo "No release keystore found; building installable signed debug APK ($TASK)."
fi

cd "$SRC"
chmod +x gradlew
./gradlew --no-daemon "$TASK"

APK="$(find "$SRC/app/build/outputs/apk/$OUT_SUBDIR" -name '*.apk' | head -1)"
echo "APK: $APK"
