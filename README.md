# Smart Lamp (Lamp Bridge)

Google Assistant control for a Bluetooth ceiling light that normally only works with the
LampSmart Pro app. An Android phone near the light is the bridge; no extra hardware.

"Hey Google" -> Sinric Pro -> this app on the phone -> Bluetooth advertisement -> light

## What works
- **OnePlus version** (`sh app/build.sh`): a Bluetooth ceiling light and its ring light. On/off,
  brightness (10-100%), warm to cool.
- **Pixel version** (`sh app/build.sh pixel`): a Bluetooth ceiling light and a Tapo L535 bulb on the
  local network (KLAP v2), each controlled on its own, plus "both on/off" and "match colour".
  The Tapo needs **Third-Party Compatibility** switched on in the Tapo app (it makes new firmware
  use KLAP instead of TPAP). The TP-Link login is typed into the app on the phone and never stored
  in this repo or in the APK.

## Build
Needs Windows with Git Bash, JDK 17 and the Android SDK (build-tools 34.0.0, android-34).

1. Copy `secrets.example.properties` to `secrets.properties` (or `secrets.pixel.properties` for the
   Pixel version, which also takes `LAMP_ID`, `LAMP_INDEX`, `TAPO_IP`, `MIXING` and `SWAP_CHANNELS`)
   and fill in your Sinric Pro values
   (a Smart Light device, optionally a Switch device for the ring, App Key and App Secret).
2. `sh app/build.sh`
3. `adb install -r app/build/lamp.apk`

The built APK contains your Sinric Pro keys, so do not share it.

## Using it with another lamp
`app/src/com/lampbridge/Lamp.java` holds the identity recorded from one particular phone
(`ID_V3`, `ID_V1`, `groupIndex`). Yours will differ: record your own with `capture.py`
(needs `bleak`) and read it with `decode.py` (needs `pycryptodome`). There is no pairing
feature.

## Phone notes
- Keep the phone within Bluetooth range, with Bluetooth and internet on.
- Allow the app to run in the background.
- Some phones have very few advertising slots. The app holds one, which can leave other
  apps (including LampSmart Pro) unable to send.

## Tests
`app/test/` checks the encoder against recorded packets (`LampTest` with `vectors.txt`) and
the Sinric Pro protocol against a local mock (`mock_sinric.py`, needs `websockets` and the
`org.json` jar in `app/test/lib/`).

## Credits
Packet formats follow [QB4-dev/esp-lampsmart-ble](https://github.com/QB4-dev/esp-lampsmart-ble)
and the community work it cites. Message handling follows
[sinricpro/python-sdk](https://github.com/sinricpro/python-sdk).
