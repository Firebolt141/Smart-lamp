#!/bin/sh
# Builds build/lamp.apk with the Android SDK tools only (no Gradle).
set -e
cd "$(dirname "$0")"
SDK="$(cygpath -u "$LOCALAPPDATA")/Android/Sdk"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
rm -rf build/classes build/dex && mkdir -p build/classes build/dex
rm -rf build/res.zip build/rjava && mkdir -p build/rjava
"$BT/aapt2.exe" compile --dir res -o build/res.zip
"$BT/aapt2.exe" link -o build/unsigned.apk -I "$JAR" --manifest AndroidManifest.xml --java build/rjava build/res.zip
# Built-in Sinric Pro values come from ../secrets.properties, which stays on this PC.
value() { sed -n "s/^$1=//p" ../secrets.properties 2>/dev/null | tr -cd 'A-Za-z0-9-'; }
rm -rf build/gen && mkdir -p build/gen
{
  echo 'package com.lampbridge;'
  echo 'final class Defaults {'
  for name in DEVICE_ID APP_KEY RING_ID APP_SECRET; do
    echo "    static final String $name = \"$(value $name)\";"
  done
  echo '}'
} > build/gen/Defaults.java
javac -encoding utf-8 -source 11 -target 11 -classpath "$JAR" -d build/classes src/com/lampbridge/*.java build/gen/Defaults.java build/rjava/com/lampbridge/R.java
"$BT/d8.bat" --min-api 31 --lib "$JAR" --output build/dex $(find build/classes -name '*.class')
(cd build/dex && jar -uf ../unsigned.apk classes.dex)
"$BT/zipalign.exe" -f 4 build/unsigned.apk build/aligned.apk
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias debug -keyalg RSA -validity 10000 -dname "CN=Lamp Bridge debug"
"$BT/apksigner.bat" sign --ks debug.keystore --ks-pass pass:android --out build/lamp.apk build/aligned.apk
