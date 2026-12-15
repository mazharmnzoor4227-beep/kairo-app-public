#!/usr/bin/env bash
# Builds and signs the Kairo release APK from ./source using ./signing.
set -e
ROOT="$(cd "$(dirname "$0")" && pwd)"
SRC="$ROOT/source"; [ -f "$SRC/gradlew" ] || SRC="$(dirname "$(find "$ROOT/source" -maxdepth 2 -name gradlew | head -1)")"
sed "s#^storeFile=.*#storeFile=$ROOT/signing/lumi-release.jks#" "$ROOT/signing/keystore.properties" > "$SRC/keystore.properties"
[ -n "$ANDROID_HOME" ] && echo "sdk.dir=$ANDROID_HOME" > "$SRC/local.properties"
cd "$SRC" && chmod +x gradlew && ./gradlew --no-daemon assembleRelease
echo "APK: $(find "$SRC/app/build/outputs/apk/release" -name '*.apk' | head -1)"
