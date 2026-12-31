#!/bin/bash
# Manual APK build (no Gradle): aapt2 + javac + d8 + zipalign + apksigner.
# Usage: bash build_apk.sh <versionCode> <versionName> [outputApk]
set -e
VC=${1:-16}
VN=${2:-5.1}
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
OUT_APK="${3:-$SCRIPT_DIR/CanteenApp.apk}"

if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JAVAC="$JAVA_HOME/bin/javac"
  KEYTOOL="$JAVA_HOME/bin/keytool"
elif [ -x "$PREFIX/lib/jvm/java-17-openjdk/bin/javac" ]; then
  export JAVA_HOME="$PREFIX/lib/jvm/java-17-openjdk"
  export PATH="$JAVA_HOME/bin:$PATH"
  JAVAC="$JAVA_HOME/bin/javac"
  KEYTOOL="$JAVA_HOME/bin/keytool"
elif [ -x "$HOME/jdk17/bin/javac" ]; then
  export JAVA_HOME="$HOME/jdk17"
  export PATH="$JAVA_HOME/bin:$PATH"
  JAVAC="$JAVA_HOME/bin/javac"
  KEYTOOL="$JAVA_HOME/bin/keytool"
else
  JAVAC="$(command -v javac)"
  KEYTOOL="$(command -v keytool)"
fi

BT="$HOME/android-sdk/build-tools/34.0.0"
[ -d "$BT" ] || BT="$HOME/android-sdk/build-tools/35.0.1"
AJAR="$HOME/android-sdk/platforms/android-34/android.jar"
[ -f "$AJAR" ] || AJAR="$(ls "$HOME"/android-sdk/platforms/android-*/android.jar | tail -n 1)"
APP="$SCRIPT_DIR/app/src/main"

AAPT2="$(command -v aapt2 || echo "$BT/aapt2")"
APKSIGNER="$(command -v apksigner || echo "$BT/apksigner")"
D8_JAR="$BT/lib/d8.jar"
ZIPALIGN="$(command -v zipalign || true)"

KS="$HOME/.android/debug.keystore"
if [ ! -f "$KS" ]; then
  mkdir -p "$HOME/.android"
  "$KEYTOOL" -genkey -v -keystore "$KS" -storepass android -alias androiddebugkey \
    -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US"
fi

OUT="$(mktemp -d)"
mkdir -p "$OUT/compiled" "$OUT/gen" "$OUT/classes" "$OUT/dex"

# temp manifest with package + version (aapt2 link requires package attr)
sed "s|<manifest |<manifest package=\"com.mes.canteen\" android:versionCode=\"$VC\" android:versionName=\"$VN\" |" \
  "$APP/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"

"$AAPT2" compile --dir "$APP/res" -o "$OUT/compiled/res.zip"
"$AAPT2" link -o "$OUT/app-unsigned.apk" -I "$AJAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 24 --target-sdk-version 34 \
  "$OUT/compiled/res.zip"

"$JAVAC" -encoding UTF-8 -source 17 -target 17 -cp "$AJAR" -d "$OUT/classes" \
  $(find "$APP/java" "$OUT/gen" -name '*.java')

if command -v d8 >/dev/null 2>&1; then
  d8 --lib "$AJAR" --min-api 24 --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
else
  "$JAVA_HOME/bin/java" -cp "$D8_JAR" com.android.tools.r8.D8 --lib "$AJAR" --min-api 24 --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
fi
cd "$OUT/dex" && zip -q "$OUT/app-unsigned.apk" classes.dex && cd - >/dev/null

if [ -n "$ZIPALIGN" ]; then
  "$ZIPALIGN" -f 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"
else
  cp "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"
fi
"$APKSIGNER" sign --ks "$KS" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$OUT_APK" "$OUT/app-aligned.apk"
rm -rf "$OUT"
echo "Built $OUT_APK v$VN (code $VC)"
ls -lh "$OUT_APK"
