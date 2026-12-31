#!/bin/bash
# Manual APK build (no Gradle): aapt2 + javac + d8 + zipalign + apksigner.
# Usage: bash build_apk.sh <versionCode> <versionName>
set -e
VC=${1:-13}; VN=${2:-3.1}
export JAVA_HOME=$HOME/jdk17
export PATH=$JAVA_HOME/bin:$PATH
BT=$HOME/android-sdk/build-tools/34.0.0
AJAR=$HOME/android-sdk/platforms/android-34/android.jar
APP=$HOME/workspace/canteen-app/app/src/main
OUT=$(mktemp -d)
mkdir -p $OUT/compiled $OUT/gen $OUT/classes $OUT/dex

# temp manifest with package + version (aapt2 link requires package attr)
sed "s|<manifest |<manifest package=\"com.mes.canteen\" android:versionCode=\"$VC\" android:versionName=\"$VN\" |" \
  $APP/AndroidManifest.xml > $OUT/AndroidManifest.xml

$BT/aapt2 compile --dir $APP/res -o $OUT/compiled/res.zip
$BT/aapt2 link -o $OUT/app-unsigned.apk -I $AJAR \
  --manifest $OUT/AndroidManifest.xml \
  --java $OUT/gen \
  --min-sdk-version 24 --target-sdk-version 34 \
  $OUT/compiled/res.zip

javac -encoding UTF-8 -source 17 -target 17 -cp $AJAR -d $OUT/classes \
  $(find $APP/java $OUT/gen -name '*.java')

$BT/d8 --lib $AJAR --min-api 24 --output $OUT/dex $(find $OUT/classes -name '*.class')
cd $OUT/dex && zip -q $OUT/app-unsigned.apk classes.dex && cd - >/dev/null

$BT/zipalign -f 4 $OUT/app-unsigned.apk $OUT/app-aligned.apk
$BT/apksigner sign --ks $HOME/.android/debug.keystore \
  --ks-pass pass:android --key-pass pass:android \
  --out $HOME/workspace/your_files/CanteenApp.apk $OUT/app-aligned.apk
rm -rf $OUT
echo "Built CanteenApp.apk v$VN (code $VC)"
ls -lh $HOME/workspace/your_files/CanteenApp.apk
