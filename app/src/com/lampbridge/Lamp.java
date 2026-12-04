package com.lampbridge;

import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * LampSmart Pro packet encoder (v1a and v3), following QB4-dev/esp-lampsmart-ble
 * and checked against packets recorded from LampSmart Pro 1.4.5.
 * Each method returns the 26 bytes that follow the AD type byte.
 */
public final class Lamp {
    public static final int ON = 0x10, OFF = 0x11, DIM = 0x21;
    public static final int RING_ON = 0x12, RING_OFF = 0x13;

    /* Identity recorded from this phone, which the lamp already accepts. */
    private static byte[] idV3 = hex("865da236");
    /* 0 is the "Living room" group, the one that controls this light. 1 is the "Lamp" entry. */
    public static int groupIndex = 0;

    private static final byte[] XBOXES_SALT2 = hex(
        "e0323a0a4906245cc2d3ac629195e479e7c8376d8dd54ea96c56f4ea657aae08");

    /** Sets which light is addressed: its 4-byte id as 8 hex digits, and its group number. */
    public static void configure(String idHex, int index) {
        if (idHex != null && idHex.length() == 8) idV3 = hex(idHex);
        groupIndex = index;
    }

    public static byte[] v3(int cmd, int cold, int warm, int tx, int seed) throws Exception {
        byte[] raw = new byte[31];
        put(raw, 5, hex("f008308200"));
        raw[10] = (byte) tx;
        raw[11] = 0x00;
        raw[12] = 0x01;
        put(raw, 13, idV3);
        raw[17] = (byte) groupIndex;
        raw[18] = (byte) cmd;
        raw[22] = (byte) cold;
        raw[23] = (byte) warm;
        raw[27] = (byte) seed;
        raw[28] = (byte) (seed >> 8);

        byte[] key = hex("0000000dbfe6426841992d0fb054bb16");
        key[0] = (byte) seed;
        key[1] = (byte) (seed >> 8);
        key[2] = (byte) tx;
        Cipher aes = Cipher.getInstance("AES/ECB/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
        byte[] sig = aes.doFinal(Arrays.copyOfRange(raw, 8, 24));
        if (sig[0] == 0 && sig[1] == 0) sig[0] = sig[1] = (byte) 0xff;
        raw[24] = sig[0];
        raw[25] = sig[1];

        for (int i = 0; i < 18; i++) {
            raw[9 + i] ^= (byte) (XBOXES_SALT2[(seed + i + 9) & 0x1f] ^ seed);
        }
        int crc = crc16(raw, 7, 22, ~seed & 0xffff);
        raw[29] = (byte) crc;
        raw[30] = (byte) (crc >> 8);
        return Arrays.copyOfRange(raw, 5, 31);
    }

    public static byte[] v1a(int cmd, int cold, int warm, int tx, int seed) {
        byte[] body = new byte[24];
        put(body, 0, hex("aa9843af0b464646"));
        body[8] = (byte) cmd;
        body[9] = idV3[0];
        body[10] = (byte) (0x50 | groupIndex);
        body[11] = (byte) cold;
        body[12] = (byte) warm;
        body[14] = (byte) tx;
        seed &= 0xff;
        body[16] = (byte) (seed ^ 0xfc);
        body[17] = (byte) seed;
        body[19] = (byte) seed;
        put16be(body, 20, crc16(body, 8, 12, ~seed & 0xffff));
        put16be(body, 22, crc16(body, 8, 14, crc16(body, 1, 5, 0xffff)));

        int lfsr = 83;
        byte[] out = new byte[26];
        out[0] = 0x77;
        out[1] = (byte) 0xf8;
        for (int i = 0; i < 15 + 24; i++) {
            int mask = 0;
            for (int bit = 0; bit < 8; bit++) {
                lfsr <<= 1;
                if ((lfsr & 0x80) != 0) {
                    lfsr ^= 0x11;
                    mask |= 1 << bit;
                }
                lfsr &= 0x7f;
            }
            if (i >= 15) {
                int reversed = Integer.reverse(body[i - 15] & 0xff) >>> 24;
                out[2 + i - 15] = (byte) (reversed ^ mask);
            }
        }
        return out;
    }

    private static int crc16(byte[] data, int from, int length, int crc) {
        for (int i = from; i < from + length; i++) {
            crc ^= (data[i] & 0xff) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = ((crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1) & 0xffff;
            }
        }
        return crc;
    }

    private static void put(byte[] target, int at, byte[] source) {
        System.arraycopy(source, 0, target, at, source.length);
    }

    private static void put16be(byte[] target, int at, int value) {
        target[at] = (byte) (value >> 8);
        target[at + 1] = (byte) value;
    }

    static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }
}
