#!/bin/sh
# Builds an APK with the Android SDK tools only (no Gradle).
#   sh build.sh            the OnePlus ceiling light and ring  -> build/lamp.apk
#   sh build.sh pixel      the Pixel's ceiling light and Tapo  -> build/lamp-pixel.apk
set -e
cd "$(dirname "$0")"
FLAVOR="${1:-oneplus}"
SDK="$(cygpath -u "$LOCALAPPDATA")/Android/Sdk"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
rm -rf build/classes build/dex && mkdir -p build/classes build/dex
rm -rf build/res.zip build/rjava && mkdir -p build/rjava
"$BT/aapt2.exe" compile --dir res -o build/res.zip
"$BT/aapt2.exe" link -o build/unsigned.apk -I "$JAR" --manifest AndroidManifest.xml --java build/rjava build/res.zip

# Built-in values come from a secrets file that stays on this PC.
if [ "$FLAVOR" = pixel ]; then SECRETS=../secrets.pixel.properties; else SECRETS=../secrets.properties; fi
value() { sed -n "s/^$1=//p" "$SECRETS" 2>/dev/null | tr -cd 'A-Za-z0-9-.'; }
rm -rf build/gen && mkdir -p build/gen
{
  echo 'package com.lampbridge;'
  echo 'final class Defaults {'
  for name in DEVICE_ID APP_KEY APP_SECRET LAMP_ID LAMP_INDEX TAPO_IP MIXING SWAP_CHANNELS; do
    echo "    static final String $name = \"$(value $name)\";"
  done
  RING="$(value RING_ID)"; [ -n "$RING" ] || RING="$(value TAPO_SINRIC_ID)"
  echo "    static final String RING_ID = \"$RING\";"
  echo '}'
} > build/gen/Defaults.java

SOURCES=$(ls src/com/lampbridge/*.java)
if [ "$FLAVOR" = pixel ]; then
  SOURCES="$(echo "$SOURCES" | grep -v -e '/MainActivity.java' -e '/Targets.java') $(ls flavors/pixel/*.java)"
fi
javac -encoding utf-8 -source 11 -target 11 -classpath "$JAR" -d build/classes $SOURCES build/gen/Defaults.java build/rjava/com/lampbridge/R.java
"$BT/d8.bat" --min-api 31 --lib "$JAR" --output build/dex $(find build/classes -name '*.class')
(cd build/dex && jar -uf ../unsigned.apk classes.dex)
"$BT/zipalign.exe" -f 4 build/unsigned.apk build/aligned.apk
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias debug -keyalg RSA -validity 10000 -dname "CN=Lamp Bridge debug"
OUT=build/lamp.apk; [ "$FLAVOR" = pixel ] && OUT=build/lamp-pixel.apk
"$BT/apksigner.bat" sign --ks debug.keystore --ks-pass pass:android --out "$OUT" build/aligned.apk
echo "built $OUT"
