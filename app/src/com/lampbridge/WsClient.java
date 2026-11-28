package com.lampbridge;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** A small blocking WebSocket (RFC 6455) client for text messages. */
public final class WsClient implements AutoCloseable {
    private static final int MAX_MESSAGE = 64 * 1024;

    private final SecureRandom random = new SecureRandom();
    private final Socket socket;
    /** Counts frames received, so the caller can tell a live link from a dead one. */
    public volatile int frames;
    private final DataInputStream in;
    private final OutputStream out;

    public WsClient(String url, Map<String, String> headers, int readTimeoutMs) throws IOException {
        URI uri = URI.create(url);
        boolean tls = uri.getScheme().equals("wss");
        int port = uri.getPort() > 0 ? uri.getPort() : tls ? 443 : 80;
        Socket plain = new Socket();
        boolean ready = false;
        try {
        plain.connect(new InetSocketAddress(uri.getHost(), port), 15000);
        plain.setSoTimeout(15000); // for the handshake
        if (tls) {
            SSLSocket secure = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(plain, uri.getHost(), port, true);
            SSLParameters parameters = secure.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            secure.setSSLParameters(parameters);
            secure.startHandshake();
            socket = secure;
        } else {
            socket = plain;
        }
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out = socket.getOutputStream();

        byte[] key = new byte[16];
        random.nextBytes(key);
        StringBuilder request = new StringBuilder("GET / HTTP/1.1\r\nHost: " + uri.getHost()
                + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\n"
                + "Sec-WebSocket-Key: " + Base64.getEncoder().encodeToString(key) + "\r\n");
        for (Map.Entry<String, String> header : headers.entrySet()) {
            if (header.getValue().contains("\r") || header.getValue().contains("\n")) {
                throw new IOException("line break in header " + header.getKey());
            }
            request.append(header.getKey()).append(": ").append(header.getValue()).append("\r\n");
        }
        out.write(request.append("\r\n").toString().getBytes(StandardCharsets.UTF_8));
        out.flush();

        String status = readLine();
        if (!status.contains(" 101 ")) {
            socket.close();
            throw new IOException("server refused: " + status);
        }
        while (!readLine().isEmpty()) {
            // skip the remaining response headers
        }
        plain.setSoTimeout(readTimeoutMs);
        ready = true;
        } finally {
            if (!ready) plain.close();
        }
    }

    private String readLine() throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int b; (b = in.readUnsignedByte()) != '\n'; ) {
            if (b != '\r') line.write(b);
            if (line.size() > 8192) throw new IOException("header too long");
        }
        return line.toString("UTF-8");
    }

    /** Blocks until a text message arrives, answering pings on the way. */
    public String receive() throws IOException {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        while (true) {
            int first = in.readUnsignedByte();
            int second = in.readUnsignedByte();
            frames++;
            int opcode = first & 0x0f;
            long length = second & 0x7f;
            if (length == 126) length = in.readUnsignedShort();
            else if (length == 127) length = in.readLong();
            if (length < 0 || length + message.size() > MAX_MESSAGE) {
                throw new IOException("message too large");
            }
            byte[] mask = new byte[4];
            if ((second & 0x80) != 0) in.readFully(mask);
            byte[] payload = new byte[(int) length];
            in.readFully(payload);
            if ((second & 0x80) != 0) {
                for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i % 4];
            }
            if (opcode == 8) throw new IOException("server closed the connection");
            if (opcode == 9) {
                write(10, payload);
            } else if (opcode <= 2) {
                message.write(payload);
                if ((first & 0x80) != 0) return message.toString("UTF-8");
            }
        }
    }

    public void send(String text) throws IOException {
        write(1, text.getBytes(StandardCharsets.UTF_8));
    }

    public void ping() throws IOException {
        write(9, new byte[0]);
    }

    private synchronized void write(int opcode, byte[] payload) throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(0x80 | opcode);
        if (payload.length < 126) {
            frame.write(0x80 | payload.length);
        } else {
            if (payload.length > 0xffff) throw new IOException("message too large");
            frame.write(0x80 | 126);
            frame.write(payload.length >> 8);
            frame.write(payload.length);
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        frame.write(mask);
        for (int i = 0; i < payload.length; i++) frame.write(payload[i] ^ mask[i % 4]);
        out.write(frame.toByteArray());
        out.flush();
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // already closed
        }
    }
}
