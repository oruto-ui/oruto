package cloud.oruto.platform.web.internal.net;

import cloud.oruto.platform.web.WebMirrorRole;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// RFC 6455 endpoint with a single ordered, bounded outbound lane.
@NotNullByDefault
final class WebSocketPeer implements Connection {
    /// An immutable message or control frame.
    @NotNullByDefault
    private record Packet(int opcode, byte @Unmodifiable [] bytes) {}

    /// Wakes an idle writer during shutdown.
    private static final Packet STOP = new Packet(-1, new byte[0]);
    /// Maximum number of queued control packets and tiles.
    private final ArrayBlockingQueue<Packet> output = new ArrayBlockingQueue<>(128);
    /// Peer transport.
    private final ByteTransport peer;
    /// Incoming message limit after reassembly.
    private final int limit;
    /// Serializes close replies with frame writes.
    private final Object sendLock = new Object();
    /// Stops further deliveries and writes.
    private volatile boolean stopped;

    /// Immutable upgrade authority.
    private final WebMirrorRole role;

    /// Role established by the authenticated upgrade.
    @Override public WebMirrorRole role() { return role; }

    /// Creates a role-bound connection.
    WebSocketPeer(ByteTransport peer, int limit, WebMirrorRole role) {
        this.peer = peer;
        this.limit = limit;
        this.role = role;
    }

    /// Creates an upgraded connection.
    WebSocketPeer(ByteTransport peer, int limit) {
        this(peer, limit, WebMirrorRole.INTERACTIVE);
    }

    /// Never waits for the writer to catch up.
    private void enqueue(Packet packet) {
        if (!stopped && !output.offer(packet)) close();
    }

    /// Queues UTF-8 text.
    @Override public void text(String message) {
        enqueue(new Packet(1, message.getBytes(StandardCharsets.UTF_8)));
    }

    /// Transfers immutable image bytes.
    @Override public void binary(byte @Unmodifiable [] packet) { enqueue(new Packet(2, packet)); }

    /// Releases pending frame references and unblocks workers.
    @Override public void close() {
        stopped = true;
        output.clear();
        output.offer(STOP);
        try { peer.close(); } catch (IOException ignored) { /* Already disconnected. */ }
    }

    /// Writes complete packets in FIFO order on a dedicated virtual thread.
    void writeLoop() {
        try {
            while (!stopped) {
                var packet = output.take();
                if (packet == STOP) break;
                send(packet.opcode, packet.bytes);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
            // Peer disappeared before receiving the frame.
        } finally {
            close();
        }
    }

    /// Sends an unmasked, final frame with canonical payload length.
    private void send(int opcode, byte[] bytes) throws IOException {
        synchronized (sendLock) {
            if (stopped) return;
            var header = ByteBuffer.allocate(10);
            header.put((byte) (128 | opcode));
            if (bytes.length < 126) header.put((byte) bytes.length);
            else if (bytes.length <= 65535) header.put((byte) 126).putShort((short) bytes.length);
            else header.put((byte) 127).putLong(bytes.length);
            peer.write(header.array(), 0, header.position());
            peer.write(bytes, 0, bytes.length);
            if (opcode == 8) stopped = true;
        }
    }

    /// Stops the reader with a WebSocket close status.
    private void fail(int code) throws IOException {
        send(8, new byte[]{(byte) (code >>> 8), (byte) code});
    }

    /// Validates the optional close code and UTF-8 reason.
    private void finish(byte[] bytes) throws IOException {
        if (bytes.length == 1) { fail(1002); return; }
        if (bytes.length > 1) {
            var data = ByteBuffer.wrap(bytes);
            int code = Short.toUnsignedInt(data.getShort());
            if (code < 1000 || code == 1004 || code == 1005 || code == 1006
                    || code > 1014 && code < 3000 || code > 4999) {
                fail(1002);
                return;
            }
            StandardCharsets.UTF_8.newDecoder().decode(data);
        }
        send(8, bytes);
    }

    /// Reassembles fragmented messages and processes interleaved control frames.
    void readLoop(DataInputStream in, BiConsumer<Connection, String> message) throws IOException {
        @Nullable ByteArrayOutputStream fragments = null;
        try {
            while (!stopped) {
                int first = in.readUnsignedByte(), second = in.readUnsignedByte();
                int opcode = first & 15;
                boolean fin = (first & 128) != 0;
                long length = second & 127;
                if ((first & 112) != 0 || (second & 128) == 0
                        || opcode > 2 && opcode < 8 || opcode > 10
                        || opcode >= 8 && (!fin || length > 125)
                        || opcode < 8 && (opcode == 0) != (fragments != null)) {
                    fail(1002);
                    return;
                }
                if (length == 126) {
                    length = in.readUnsignedShort();
                    if (length < 126) { fail(1002); return; }
                } else if (length == 127) {
                    length = in.readLong();
                    if (length < 65536) { fail(1002); return; }
                }
                int previous = opcode == 0 ? fragments.size() : 0;
                if (length > limit - previous) { fail(1009); return; }
                if (opcode == 2) { fail(1003); return; }
                var mask = new byte[4];
                in.readFully(mask);
                byte[] payload = new byte[(int) length];
                in.readFully(payload);
                for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];
                if (opcode == 8) { finish(payload); return; }
                if (opcode == 9) { send(10, payload); continue; }
                if (opcode == 10) continue;
                if (!fin || fragments != null) {
                    if (fragments == null) fragments = new ByteArrayOutputStream();
                    fragments.writeBytes(payload);
                    if (!fin) continue;
                    payload = fragments.toByteArray();
                    fragments = null;
                }
                message.accept(this, StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload)).toString());
            }
        } catch (CharacterCodingException badUtf8) {
            fail(1007);
        }
    }
}
