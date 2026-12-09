#!/bin/bash
set -eo pipefail
cd "$(dirname "$0")"
SDK=/home/claude/android-sdk; BT=$SDK/build-tools/35.0.0; AJ=$SDK/platforms/android-35/android.jar
rm -rf build assets && mkdir -p build/res build/classes build/dex build/gen assets && cp ../index.html assets/  # 인터넷 안 될 때 쓰는 화면 파일
$BT/aapt2 compile --dir res -o build/res/res.zip
$BT/aapt2 link -I $AJ --manifest AndroidManifest.xml -A assets -o build/base.apk build/res/res.zip --java build/gen --auto-add-overlay
javac -nowarn -source 8 -target 8 -bootclasspath $AJ:$BT/core-lambda-stubs.jar -classpath $AJ -d build/classes $(find src build/gen -name '*.java') 2>&1 | grep -v -E '^warning|^Note:|Picked up|source value|target value|To suppress' || true
$BT/d8 --min-api 26 --lib $AJ --output build/dex $(find build/classes -name '*.class')
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q -j ../unsigned.apk classes.dex)
$BT/zipalign -f -p 4 build/unsigned.apk build/aligned.apk
[ -f key.jks ] || keytool -genkeypair -keystore key.jks -alias gongju2 -keyalg RSA -keysize 2048 -validity 10000 -storepass gongjucam2 -keypass gongjucam2 -dname "CN=Gongju Cam 2" 2>/dev/null
$BT/apksigner sign --ks key.jks --ks-pass pass:gongjucam2 --key-pass pass:gongjucam2 --out build/gongju-cam2.apk build/aligned.apk
$BT/apksigner verify build/gongju-cam2.apk && ls -la build/gongju-cam2.apk
