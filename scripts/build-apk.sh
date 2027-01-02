#!/usr/bin/env bash
# Dependency-free Android APK build: aapt2 + javac + d8 + zipalign + apksigner.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/usr/local/lib/android/sdk}}"
if [ ! -d "$SDK" ]; then
  echo "Android SDK not found (looked at $SDK)" >&2
  exit 1
fi
BT="$(find "$SDK/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
ANDROID_JAR="$(find "$SDK/platforms" -maxdepth 2 -name android.jar | sort -V | tail -n 1)"
if [ -z "$BT" ] || [ ! -x "$BT/aapt2" ] || [ -z "$ANDROID_JAR" ]; then
  echo "Android build-tools/platform missing under $SDK" >&2
  find "$SDK" -maxdepth 2 -type d | head -40 >&2
  exit 1
fi
echo "SDK=$SDK"
echo "build-tools=$BT"
echo "android.jar=$ANDROID_JAR"
"$BT/aapt2" version
javac -version
java -version 2>&1 | head -2

rm -rf build dist
mkdir -p build/compiled build/gen build/classes build/dex dist

echo "== compile resources =="
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml --java build/gen \
  --min-sdk-version 26 --target-sdk-version 35 \
  --version-code 9 --version-name 1.3.0 \
  --auto-add-overlay build/res.zip

echo "== compile Java =="
find app/src/main/java build/gen -name '*.java' | sort > build/sources.txt
wc -l build/sources.txt
javac -encoding UTF-8 -source 17 -target 17 -Xlint:-options \
  -classpath "$ANDROID_JAR:$ROOT/libs/libxposed-api-102.jar" \
  -d build/classes @build/sources.txt
jar cf build/classes.jar -C build/classes .

echo "== dex =="
"$BT/d8" --release --min-api 26 --lib "$ANDROID_JAR" \
  --lib "$ROOT/libs/libxposed-api-102.jar" --output build/dex build/classes.jar
ls -lh build/dex
(cd build/dex && zip -qj "$ROOT/build/unsigned.apk" classes.dex)

echo "== package libxposed API 102 module metadata =="
rm -rf build/apkmeta
mkdir -p build/apkmeta
cp -r app/src/main/resources/META-INF build/apkmeta/META-INF
(cd build/apkmeta && zip -q -r "$ROOT/build/unsigned.apk" META-INF/xposed)

"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

echo "== sign =="
KS="$ROOT/signing/release.p12"
if [ ! -f "$KS" ]; then
  echo "No signing/release.p12; generating an ephemeral key (local builds only)"
  KS="$ROOT/build/signing.p12"
  keytool -genkeypair -keystore "$KS" -storetype PKCS12 \
    -storepass photosamap -keypass photosamap -alias photosamap \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Photos AMap LSPosed,O=Personal,C=CN" -noprompt >/dev/null 2>&1
fi
OUT="dist/photos-amap-lsposed-v1.3.0.apk"
"$BT/apksigner" sign --ks "$KS" --ks-key-alias photosamap \
  --ks-pass pass:photosamap --key-pass pass:photosamap \
  --out "$OUT" build/aligned.apk
"$BT/apksigner" verify --verbose --print-certs "$OUT"

echo "== validate libxposed API 102 registration =="
unzip -p "$OUT" META-INF/xposed/module.prop
unzip -p "$OUT" META-INF/xposed/scope.list
unzip -p "$OUT" META-INF/xposed/java_init.list
unzip -l "$OUT" | grep 'META-INF/xposed' || true
ls -lh "$OUT"
sha256sum "$OUT"
