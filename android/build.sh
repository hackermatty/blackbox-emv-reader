#!/usr/bin/env bash
# Manual APK build: no Gradle, no AndroidX. javac + aapt2 + d8 + zipalign + apksigner.
# Requirements: JDK 17+ on PATH (or JAVA_HOME set), Android SDK with
# platforms;android-35 and build-tools;35.0.0, ANDROID_HOME pointing at it.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/workspace/android-sdk}"
PLATFORM="$SDK/platforms/android-35/android.jar"
BT="$SDK/build-tools/35.0.0"
OUT=build
mkdir -p "$OUT/classes" "$OUT/dex"

echo "== compile Java =="
javac -encoding UTF-8 -source 8 -target 8 -classpath "$PLATFORM" \
  -d "$OUT/classes" \
  src/com/blackbox/emvreader/*.java

echo "== dex =="
"$BT/d8" --lib "$PLATFORM" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "== package =="
"$BT/aapt2" link -o "$OUT/app-unsigned.apk" \
  -I "$PLATFORM" \
  --manifest AndroidManifest.xml \
  --min-sdk-version 26 --target-sdk-version 35 \
  --version-code 1 --version-name 1.0
(cd "$OUT/dex" && zip -q ../app-unsigned.apk classes.dex)

echo "== align + sign (debug key) =="
"$BT/zipalign" -f 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"
if [ ! -f "$OUT/debug.keystore" ]; then
  keytool -genkeypair -keystore "$OUT/debug.keystore" \
    -storepass android -keypass android -alias androiddebugkey \
    -dname "CN=Android Debug,O=BLACKBOX,C=AU" \
    -keyalg RSA -keysize 2048 -validity 10000
fi
"$BT/apksigner" sign --ks "$OUT/debug.keystore" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$OUT/blackbox-emv-reader-debug.apk" "$OUT/app-aligned.apk"

echo "== verify =="
"$BT/apksigner" verify --verbose "$OUT/blackbox-emv-reader-debug.apk"
"$BT/aapt2" dump badging "$OUT/blackbox-emv-reader-debug.apk" | head -5
"$BT/aapt2" dump permissions "$OUT/blackbox-emv-reader-debug.apk"
ls -l "$OUT/blackbox-emv-reader-debug.apk"
sha256sum "$OUT/blackbox-emv-reader-debug.apk"
