#!/bin/bash
# Play용 AAB(서명 전). 패키지는 com.suastudio.gongjucam으로 바꿔서 만든다(수아 폰의 사이드로드판 kr.suazinabi.gongjucam2와 따로).
# 사용: SDK=안드로이드SDK BUNDLETOOL=bundletool.jar ./aab.sh
set -eo pipefail
cd "$(dirname "$0")"
BT=$SDK/build-tools/36.0.0; AJ=$SDK/platforms/android-36/android.jar
rm -rf build assets mod && mkdir -p build/res build/classes build/dex build/gen assets mod/manifest mod/dex && cp ../index.html assets/
$BT/aapt2 compile --dir res -o build/res/res.zip
$BT/aapt2 link --proto-format -I $AJ --manifest AndroidManifest.xml -A assets -o build/base.apk build/res/res.zip --java build/gen --auto-add-overlay --rename-manifest-package com.suastudio.gongjucam
javac -nowarn -source 8 -target 8 -bootclasspath $AJ:$BT/core-lambda-stubs.jar -classpath $AJ -d build/classes $(find src build/gen -name '*.java') 2>&1 | grep -v -E '^warning|^Note:|source value|target value|To suppress' || true
$BT/d8 --min-api 26 --release --lib $AJ --output build/dex $(find build/classes -name '*.class')
(cd mod && unzip -q ../build/base.apk && mv AndroidManifest.xml manifest/ && cp ../build/dex/classes.dex dex/ && zip -qr ../build/base.zip .)
java -jar "$BUNDLETOOL" build-bundle --modules=build/base.zip --output=build/gongjucam.aab
java -jar "$BUNDLETOOL" dump manifest --bundle=build/gongjucam.aab | head -4
ls -la build/gongjucam.aab
