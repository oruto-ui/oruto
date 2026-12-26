package org.glavo.oruto.platform.web.tests;

import java.io.*;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import org.jetbrains.annotations.NotNullByDefault;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.*;

/// A small synchronous client for checking frame boundaries and error replies.
@NotNullByDefault
final class ProtocolPeer implements AutoCloseable {
    /// Connected test channel.
    private final SocketChannel channel;

    /// Connects directly to a TCP or Unix endpoint.
    ProtocolPeer(SocketAddress address) throws IOException {
        channel = SocketChannel.open(address);
    }

    /// Writes all bytes even on a short channel write.
    void write(byte[] bytes) throws IOException {
        var buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) channel.write(buffer);
    }

    /// Reads an exact number of bytes, preserving packet boundaries.
    byte[] read(int count) throws IOException {
        var buffer = ByteBuffer.allocate(count);
        while (buffer.hasRemaining()) if (channel.read(buffer) < 0) throw new EOFException();
        return buffer.array();
    }

    /// Returns only the response headers.
    String request(String request) throws IOException {
        write((request + "\r\n\r\n").getBytes(US_ASCII));
        int suffix = 0;
        var header = new ByteArrayOutputStream();
        do {
            int b = read(1)[0] & 255;
            header.write(b);
            suffix = (suffix << 8) | b;
        } while (suffix != 0x0d0a0d0a);
        return header.toString(US_ASCII);
    }

    /// Uses the RFC 6455 example nonce.
    String upgrade(String host, String originHeader, String cookieHeader) throws IOException {
        return request("GET /ws HTTP/1.1\r\nHost: " + host + "\r\nUpgrade: websocket\r\n"
                + "Connection: keep-alive, Upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"
                + "Sec-WebSocket-Version: 13" + originHeader + cookieHeader);
    }

    /// Next message with the requested opcode, skipping unrelated notifications.
    byte[] frame(int opcode) throws IOException {
        for (int i = 0; i < 16; i++) {
            var header = read(2);
            assertEquals(0, header[1] & 128);
            int length = header[1];
            if (length == 126) length = Short.toUnsignedInt(ByteBuffer.wrap(read(2)).getShort());
            else if (length == 127) length = Math.toIntExact(ByteBuffer.wrap(read(8)).getLong());
            var payload = read(length);
            if ((header[0] & 15) == opcode) return payload;
        }
        throw new AssertionError("Missing frame");
    }

    /// Closes the peer even if the server already disconnected.
    @Override public void close() throws IOException { channel.close(); }
}
