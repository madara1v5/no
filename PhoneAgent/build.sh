#!/usr/bin/env bash
# Builds PhoneAgent.apk from app/src/main (Java sources + resources + assets).
# Needs: JDK 17+, Android build-tools 35 (d8, zipalign, apksigner), android-35 platform jar, apktool 2.10.
# Point SDK at a folder holding: build-tools/ (d8, zipalign, apksigner), platform/android.jar, apktool.jar
#   SDK=/path/to/sdk ./build.sh            -> out/PhoneAgent.apk
#   ./build.sh compile                     -> only compiles (fast check)
set -euo pipefail
cd "$(dirname "$0")"
ROOT=$PWD
SDK=${SDK:-/tmp/claude-0/s/067287888229/scratchpad/sdk}
BT=$SDK/build-tools
AJAR=$SDK/platform/android.jar
OUT=$ROOT/out
SRC=$ROOT/app/src/main
mkdir -p "$OUT"

echo "== javac"
rm -rf "$OUT/classes" && mkdir -p "$OUT/classes"
find "$SRC/java" -name '*.java' > "$OUT/sources.txt"
javac -nowarn -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -bootclasspath "$AJAR" -d "$OUT/classes" @"$OUT/sources.txt"
[ "${1:-}" = compile ] && { echo "compile OK"; exit 0; }

echo "== d8"
rm -rf "$OUT/dex" && mkdir -p "$OUT/dex"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --debug --min-api 26 --lib "$AJAR" --output "$OUT/dex" @"$OUT/classes.txt"

echo "== resources (apktool)"
rm -rf "$OUT/res_build" && mkdir -p "$OUT/res_build"
cp -r "$SRC/AndroidManifest.xml" "$SRC/apktool.yml" "$SRC/res" "$SRC/assets" "$OUT/res_build/"
java -jar "$SDK/apktool.jar" b -f -o "$OUT/unsigned-nodex.apk" "$OUT/res_build" 2>&1 | grep -v -E 'JAVA_TOOL_OPTIONS|_JAVA_OPTIONS' || true
cp "$OUT/unsigned-nodex.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -X "$OUT/unsigned.apk" classes.dex)

echo "== zipalign + sign"
"$BT/zipalign" -p -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
KS=${KEYSTORE:-$ROOT/signing/phoneagent.jks}
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -alias phoneagent -keyalg RSA -keysize 3072 -validity 10000 \
    -storepass phoneagent -keypass phoneagent -dname "CN=PhoneAgent" 2>&1 | grep -v -E 'JAVA_TOOL_OPTIONS|_JAVA_OPTIONS' || true
fi
"$BT/apksigner" sign --ks "$KS" --ks-key-alias phoneagent --ks-pass pass:phoneagent --key-pass pass:phoneagent \
  --min-sdk-version 26 --out "$OUT/PhoneAgent.apk" "$OUT/aligned.apk" 2>&1 | grep -v -E 'JAVA_TOOL_OPTIONS|_JAVA_OPTIONS' || true
"$BT/apksigner" verify --print-certs "$OUT/PhoneAgent.apk" 2>&1 | grep -v -E 'JAVA_TOOL_OPTIONS|_JAVA_OPTIONS' | head -3
echo "BUILT $OUT/PhoneAgent.apk"
