"""A local stand-in for Sinric Pro: sends signed requests, checks the replies."""
import asyncio
import base64
import hashlib
import hmac
import json
import subprocess
import sys

import websockets

SECRET = b"test-secret"


def sign(text):
    return base64.b64encode(hmac.new(SECRET, text.encode(), hashlib.sha256).digest()).decode()


def request(action, value, device="dev1", signature=None):
    payload = json.dumps({"action": action, "clientId": "c", "deviceId": device,
                          "replyToken": "r-" + action, "type": "request", "value": value},
                         separators=(",", ":"))
    return ('{"header":{"payloadVersion":2},"payload":%s,"signature":{"HMAC":"%s"}}'
            % (payload, signature or sign(payload)))


CASES = [  # message, expected (success, value), or None if it must be ignored
    (request("setPowerState", {"state": "On"}), (True, {"state": "On"})),
    (request("setBrightness", {"brightness": 40}), (True, {"brightness": 40})),
    (request("adjustBrightness", {"brightnessDelta": -50}), (True, {"brightness": 10})),
    (request("setColorTemperature", {"colorTemperature": 2200}), (True, {"colorTemperature": 2700})),
    (request("setColorTemperature", {"colorTemperature": 7000}), (True, {"colorTemperature": 6500})),
    (request("setColor", {"color": {"r": 1, "g": 2, "b": 3}}), (False, {})),
    (request("setPowerState", {"state": "Off"}), (True, {"state": "Off"})),
    (request("setPowerState", {"state": "On"}, device="ring1"), (True, {"state": "On"})),
    (request("setBrightness", {"brightness": 50}, device="ring1"), (False, {})),
    (request("setPowerState", {"state": "Off"}, device="ring1"), (True, {"state": "Off"})),
    (request("setPowerState", {"state": "On"}, signature="bm90IHZhbGlk"), None),
    (request("setPowerState", {"state": "On"}, device="someone-else"), None),
    ('{"timestamp":1}', None),
]
failures = []


async def serve(socket):
    if socket.request.headers.get("appkey") != "test-key":
        failures.append("appkey header missing")
    for message, expected in CASES:
        await socket.send(message)
        reply = await asyncio.wait_for(socket.recv(), 5)
        if expected is None:
            if reply != "ignored":
                failures.append(f"should ignore {message}")
            continue
        payload_text = reply[reply.index('"payload":') + 10:reply.rindex(',"signature"')]
        parsed = json.loads(reply)
        got = (parsed["payload"]["success"], parsed["payload"]["value"])
        if got != expected:
            failures.append(f"{message}: got {got}")
        if parsed["signature"]["HMAC"] != sign(payload_text):
            failures.append("bad reply signature")
    await socket.send("done")


async def main():
    async with websockets.serve(serve, "127.0.0.1", 8765):
        process = await asyncio.create_subprocess_exec(
            "java", "-cp", sys.argv[1], "BridgeTest", "ws://127.0.0.1:8765/")
        await asyncio.wait_for(process.wait(), 30)
    if process.returncode or failures:
        print("FAILED", process.returncode, failures)
        sys.exit(1)
    print(f"all {len(CASES)} protocol cases passed")


asyncio.run(main())
