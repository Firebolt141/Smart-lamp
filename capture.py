"""Listen (receive only) for the Bluetooth broadcasts LampSmart Pro sends.

Run it, follow the prompts, and tap the matching button on the phone.
Results go to capture.json next to this script.
"""
import json
import sys
import threading
import time
from pathlib import Path

from winrt.windows.devices.bluetooth.advertisement import (
    BluetoothLEAdvertisementWatcher,
    BluetoothLEScanningMode,
)

MIN_RSSI = -75  # ignore weak signals, i.e. devices far from this PC
SECONDS = 8

STEPS = [
    ("baseline", "Do NOT touch the app or the remote"),
    ("on", "Tap ON once"),
    ("off", "Tap OFF once"),
    ("on_again", "Tap ON once"),
    ("brightness_low", "Set brightness to the LOWEST"),
    ("brightness_high", "Set brightness to the HIGHEST"),
    ("warm", "Set colour to the WARMEST"),
    ("cool", "Set colour to the COOLEST"),
]

lock = threading.Lock()
packets = {}  # (step, payload) -> record
current_step = None
total_seen = 0


def on_received(_watcher, args):
    global total_seen
    total_seen += 1
    step = current_step
    rssi = args.raw_signal_strength_in_dbm
    if step is None or rssi < MIN_RSSI:
        return
    sections = tuple(
        (s.data_type, bytes(s.data).hex()) for s in args.advertisement.data_sections
    )
    if not sections:
        return
    with lock:
        record = packets.setdefault(
            (step, sections),
            {"step": step, "sections": sections, "rssi": rssi, "count": 0,
             "address": f"{args.bluetooth_address:012x}"},
        )
        record["count"] += 1
        record["rssi"] = max(record["rssi"], rssi)


def main():
    global current_step
    watcher = BluetoothLEAdvertisementWatcher()
    watcher.scanning_mode = BluetoothLEScanningMode.ACTIVE
    watcher.add_received(on_received)
    watcher.start()

    if "--selftest" in sys.argv:
        time.sleep(4)
        watcher.stop()
        print(f"Bluetooth broadcasts heard in 4 s: {total_seen}")
        return

    print("Keep the phone within about 1 metre of this PC.")
    print("Open LampSmart Pro. Don't press the physical remote.\n")
    for name, instruction in STEPS:
        input(f"[{name}] Next: {instruction}. Press Enter here, then do it...")
        current_step = name
        time.sleep(SECONDS)
        current_step = None
        print("   done\n")

    watcher.stop()
    out = Path(__file__).with_name("capture.json")
    with lock:
        out.write_text(json.dumps(list(packets.values()), indent=1))
    print(f"Saved {len(packets)} distinct packets to {out}")


if __name__ == "__main__":
    main()
