"""A stand-in Tapo bulb for testing Klap.java, using python-kasa's own KLAP v2 code
to derive the keys, so the Java client is checked against an independent implementation.

Run: python mock_tapo.py <java classpath>
"""
import hashlib
import json
import secrets
import struct
import subprocess
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from cryptography.hazmat.primitives import padding
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
from kasa.credentials import Credentials
from kasa.transports.klaptransport import KlapEncryptionSession, KlapTransportV2

EMAIL, PASSWORD = "tester@example.com", "correct horse battery"
state = {"device_on": False, "brightness": 50, "color_temp": 3000}
log = []
session = {}


def sha256(data):
    return hashlib.sha256(data).digest()


class Bulb(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, status, body=b"", cookie=None):
        self.send_response(status)
        if cookie:
            self.send_header("Set-Cookie", cookie)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"]))
        path = urlparse(self.path)
        auth = KlapTransportV2.generate_auth_hash(Credentials(EMAIL, PASSWORD))
        if path.path == "/app/handshake1":
            local, remote = body, secrets.token_bytes(16)
            session.clear()
            session.update(local=local, remote=remote)
            digest = KlapTransportV2.handshake1_seed_auth_hash(local, remote, auth)
            return self.reply(200, remote + digest, "TP_SESSIONID=ABC123; TIMEOUT=86400")
        if path.path == "/app/handshake2":
            want = KlapTransportV2.handshake2_seed_auth_hash(session["local"], session["remote"], auth)
            if body != want or "TP_SESSIONID=ABC123" not in (self.headers.get("Cookie") or ""):
                return self.reply(403)
            klap = KlapEncryptionSession(session["local"], session["remote"], auth)
            session.update(klap=klap, seq=klap._seq)
            return self.reply(200)
        if path.path == "/app/request":
            klap = session.get("klap")
            seq = int(parse_qs(path.query)["seq"][0])
            if klap is None or seq != session["seq"] + 1 or not klap.is_signed(body, seq):
                log.append(f"rejected seq {seq}")
                return self.reply(403)
            session["seq"] = seq
            iv = klap._iv + struct.pack(">l", seq)
            cipher = Cipher(algorithms.AES(klap._key), modes.CBC(iv))
            decryptor = cipher.decryptor()
            unpadder = padding.PKCS7(128).unpadder()
            request = json.loads((unpadder.update(decryptor.update(body[32:]) + decryptor.finalize())
                                  + unpadder.finalize()).decode())
            log.append(request["method"])
            if request["method"] == "set_device_info":
                state.update(request["params"])
            reply = json.dumps({"error_code": 0, "result": dict(state)}).encode()
            padder = padding.PKCS7(128).padder()
            encryptor = Cipher(algorithms.AES(klap._key), modes.CBC(iv)).encryptor()
            encrypted = encryptor.update(padder.update(reply) + padder.finalize()) + encryptor.finalize()
            signature = sha256(klap._sig + struct.pack(">l", seq) + encrypted)
            return self.reply(200, signature + encrypted)
        self.reply(404)


server = ThreadingHTTPServer(("127.0.0.1", 0), Bulb)
threading.Thread(target=server.serve_forever, daemon=True).start()
url = f"http://127.0.0.1:{server.server_port}"

java = subprocess.run(["java", "-cp", sys.argv[1], "com.lampbridge.TapoTest", url, EMAIL, PASSWORD],
                      capture_output=True, text=True, timeout=60)
print(java.stdout.strip())
if java.returncode:
    print(java.stderr.strip())
failures = []
if state != {"device_on": True, "brightness": 20, "color_temp": 5000}:
    failures.append(f"bulb ended in state {state}")
if any("rejected" in entry for entry in log):
    failures.append(f"server rejected a request: {log}")
if java.returncode or failures:
    print("FAILED", failures)
    sys.exit(1)
print("Klap client works against python-kasa's key derivation:", log)
