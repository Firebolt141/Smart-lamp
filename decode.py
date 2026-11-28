"""Decode captured LampSmart Pro packets (formats as in QB4-dev/esp-lampsmart-ble)."""
import json
from pathlib import Path
from Crypto.Cipher import AES

XBOXES = bytes.fromhex(
 "B7FD9326363FF7CC34A5E5F171D8311504C723C31896059A071280E2EB27B275"
 "D0EFAAFB434D338545F9027F503C9FA851A3408F929D38F5BCB6DA2110FFF3D2"
 "E0323A0A4906245CC2D3AC629195E479E7C8376D8DD54EA96C56F4EA657AAE08"
 "E1F8981169D98E949B1E87E9CE5528DF8CA1890DBFE6426841992D0FB054BB16")

def crc16(data, crc):
    for b in data:
        crc ^= b << 8
        for _ in range(8):
            crc = ((crc << 1) ^ 0x1021 if crc & 0x8000 else crc << 1) & 0xFFFF
    return crc

def decode_v3(payload, salt=2):
    raw = bytearray(5) + bytearray(payload)
    seed = raw[27] | raw[28] << 8
    crc_ok = crc16(raw[7:29], ~seed & 0xFFFF) == (raw[29] | raw[30] << 8)
    for i in range(18):
        raw[9 + i] ^= XBOXES[((seed + i + 9) & 0x1F) + salt * 0x20] ^ (seed & 0xFF)
    sign = raw[24] | raw[25] << 8
    key = bytearray.fromhex("0000000DBFE6426841992D0FB054BB16")
    key[0], key[1], key[2] = seed & 0xFF, seed >> 8, raw[10]
    unsigned = bytearray(raw[8:24])
    expect = int.from_bytes(AES.new(bytes(key), AES.MODE_ECB).encrypt(bytes(unsigned))[:2], "little") or 0xFFFF
    return dict(format="v3" if sign else "v2", crc_ok=crc_ok, sign_ok=sign == expect,
                head=raw[7:9].hex(), tx=raw[10], type=raw[11:13].hex(), id=raw[13:17].hex(),
                index=raw[17], cmd=hex(raw[18]), ch=(raw[22], raw[23]))

def decode_v1a(payload):
    raw = bytearray(5) + bytearray(payload)
    lfsr, mask = 83, []
    for _ in range(15 + 24):
        m = 0
        for bit in range(8):
            lfsr <<= 1
            if lfsr & 0x80:
                lfsr ^= 0x11
                m |= 1 << bit
            lfsr &= 0x7F
        mask.append(m)
    body = bytes(int(f"{raw[7 + i] ^ mask[15 + i]:08b}"[::-1], 2) for i in range(24))
    seed = body[18] << 8 | body[19]
    return dict(format="v1a", header_ok=body[:8].hex() == "aa9843af0b464646",
                crc_ok=crc16(body[8:20], ~seed & 0xFFFF) == (body[20] << 8 | body[21]),
                cmd=hex(body[8]), group=body[9:11].hex(), args=tuple(body[11:14]), tx=body[14])

def decode(payload):
    if payload[:2] == b"\xf0\x08":
        return decode_v3(payload)
    if payload[:2] == b"\x77\xf8":
        return decode_v1a(payload)

if __name__ == "__main__":
    recs = json.loads((Path(__file__).parent / "capture.json").read_text())
    seen = set()
    for r in recs:
        for kind, data in r["sections"]:
            if kind != 3 or len(data) != 52 or data in seen:
                continue
            seen.add(data)
            result = decode(bytes.fromhex(data))
            if result:
                print(f"{r['step']:15s}", result)
