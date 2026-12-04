package com.lampbridge;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * TP-Link's KLAP local protocol, version 2, as used by newer Tapo devices.
 * Written from the description in python-kasa (klaptransport.py).
 *
 * Handshake 1 sends a random seed and gets the device's seed plus a hash that
 * proves the device knows the account; handshake 2 proves the same in return.
 * Requests are then AES-CBC encrypted with a counter, and signed.
 */
public final class Klap {
    private static final int TIMEOUT_MS = 6000;

    private final String base;
    private final byte[] authHash;
    private final SecureRandom random = new SecureRandom();

    private String cookie;
    private byte[] key, sig, iv;
    private int seq;
    private boolean ready;

    /** A link to the device at this address on the local network. */
    public static Klap forHost(String host, String email, String password)
            throws GeneralSecurityException {
        return new Klap("http://" + host + ":80", email, password);
    }

    /** Also used by tests, with a full base URL such as http://127.0.0.1:8080. */
    Klap(String baseUrl, String email, String password) throws GeneralSecurityException {
        base = baseUrl;
        authHash = sha256(concat(sha1(email.getBytes(StandardCharsets.UTF_8)),
                sha1(password.getBytes(StandardCharsets.UTF_8))));
    }

    /** Sends one JSON request and returns the JSON reply, reconnecting if needed. */
    public synchronized String query(String json) throws IOException, GeneralSecurityException {
        try {
            if (!ready) handshake();
            return send(json);
        } catch (IOException e) {
            if (e instanceof WrongLogin) throw e;
            /* The session may have expired or the device restarted: start over once. */
            ready = false;
            handshake();
            return send(json);
        }
    }

    /** The device refused our e-mail and password. */
    public static final class WrongLogin extends IOException {
        WrongLogin() {
            super("TP-Link e-mail or password not accepted");
        }
    }

    private void handshake() throws IOException, GeneralSecurityException {
        byte[] local = new byte[16];
        random.nextBytes(local);

        Response first = post("/app/handshake1", local, null);
        if (first.status != 200 || first.body.length != 48) {
            throw new IOException("handshake1 refused: HTTP " + first.status);
        }
        byte[] remote = Arrays.copyOfRange(first.body, 0, 16);
        byte[] serverHash = Arrays.copyOfRange(first.body, 16, 48);
        byte[] expected = sha256(concat(local, remote, authHash));
        if (!MessageDigest.isEqual(expected, serverHash)) throw new WrongLogin();
        if (first.cookie != null) cookie = first.cookie;

        Response second = post("/app/handshake2", sha256(concat(remote, local, authHash)), cookie);
        if (second.status != 200) throw new IOException("handshake2 refused: HTTP " + second.status);

        key = Arrays.copyOf(sha256(concat("lsk".getBytes(), local, remote, authHash)), 16);
        byte[] fullIv = sha256(concat("iv".getBytes(), local, remote, authHash));
        iv = Arrays.copyOf(fullIv, 12);
        seq = ByteBuffer.wrap(fullIv, 28, 4).getInt();
        sig = Arrays.copyOf(sha256(concat("ldk".getBytes(), local, remote, authHash)), 28);
        ready = true;
    }

    private String send(String json) throws IOException, GeneralSecurityException {
        seq++;
        byte[] ciphertext = crypt(Cipher.ENCRYPT_MODE, json.getBytes(StandardCharsets.UTF_8));
        byte[] signature = sha256(concat(sig, ByteBuffer.allocate(4).putInt(seq).array(), ciphertext));
        Response reply = post("/app/request?seq=" + seq, concat(signature, ciphertext), cookie);
        if (reply.status == 403) {
            ready = false;
            throw new IOException("session rejected");
        }
        if (reply.status != 200) throw new IOException("request refused: HTTP " + reply.status);
        byte[] body = reply.body;
        if (body.length < 48 || (body.length - 32) % 16 != 0) {
            throw new IOException("unexpected reply of " + body.length + " bytes");
        }
        byte[] expected = sha256(concat(sig, ByteBuffer.allocate(4).putInt(seq).array(),
                Arrays.copyOfRange(body, 32, body.length)));
        if (!MessageDigest.isEqual(expected, Arrays.copyOf(body, 32))) {
            throw new IOException("reply signature is wrong");
        }
        return new String(crypt(Cipher.DECRYPT_MODE, Arrays.copyOfRange(body, 32, body.length)),
                StandardCharsets.UTF_8);
    }

    private byte[] crypt(int mode, byte[] data) throws GeneralSecurityException {
        byte[] fullIv = concat(iv, ByteBuffer.allocate(4).putInt(seq).array());
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(fullIv));
        return cipher.doFinal(data);
    }

    private static final class Response {
        int status;
        byte[] body;
        String cookie;
    }

    private Response post(String path, byte[] body, String cookieIn) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(base + path).openConnection();
        try {
            http.setRequestMethod("POST");
            http.setConnectTimeout(TIMEOUT_MS);
            http.setReadTimeout(TIMEOUT_MS);
            http.setDoOutput(true);
            http.setFixedLengthStreamingMode(body.length);
            http.setRequestProperty("Content-Type", "application/octet-stream");
            if (cookieIn != null) http.setRequestProperty("Cookie", cookieIn);
            try (OutputStream out = http.getOutputStream()) {
                out.write(body);
            }
            Response response = new Response();
            response.status = http.getResponseCode();
            for (String header : http.getHeaderFields().getOrDefault("Set-Cookie",
                    java.util.Collections.emptyList())) {
                if (header.startsWith("TP_SESSIONID=")) response.cookie = header.split(";")[0];
            }
            InputStream in = response.status == 200 ? http.getInputStream() : http.getErrorStream();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (in != null) {
                byte[] chunk = new byte[1024];
                for (int n; (n = in.read(chunk)) > 0; ) bytes.write(chunk, 0, n);
            }
            response.body = bytes.toByteArray();
            return response;
        } finally {
            http.disconnect();
        }
    }

    private static byte[] sha256(byte[] data) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    private static byte[] sha1(byte[] data) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-1").digest(data);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part, 0, part.length);
        return out.toByteArray();
    }
}
