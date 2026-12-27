package org.glavo.oruto.platform.web.internal.net;

import org.glavo.oruto.platform.web.WebMirrorRole;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// RFC 6455 endpoint with a single ordered, bounded outbound lane and non-blocking control frames.
@NotNullByDefault
final class WebSocketPeer implements Connection {
    /// An immutable message or control frame.
    @NotNullByDefault
    private record Packet(int opcode, byte @Unmodifiable [] bytes) {}

    /// Maximum fragmented frames permitted for a single message (guards zero-byte continuation spins).
    private static final int MAX_FRAGMENTS = 1024;
    /// Wakes an idle writer when a control frame is queued.
    private static final Packet WAKE = new Packet(-2, new byte[0]);
    /// Wakes an idle writer during shutdown or close handshake.
    private static final Packet STOP = new Packet(-1, new byte[0]);
    /// Maximum number of queued data packets and tiles.
    private final ArrayBlockingQueue<Packet> output = new ArrayBlockingQueue<>(128);
    /// Priority lane for Pong replies so control frames never stall behind data writes.
    private final ArrayBlockingQueue<Packet> control = new ArrayBlockingQueue<>(32);
    /// Single pending Close frame written exclusively by writeLoop.
    private final AtomicReference<@Nullable Packet> closing = new AtomicReference<>();
    /// Completed once writeLoop finishes sending the Close frame or exits.
    private final CountDownLatch closeSent = new CountDownLatch(1);
    /// Peer transport.
    private final ByteTransport peer;
    /// Incoming message limit after reassembly.
    private final int limit;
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

    /// Queues a Pong reply without blocking the reader thread on socket backpressure.
    private void enqueueControl(Packet packet) {
        if (stopped) return;
        if (!control.offer(packet)) {
            close();
            return;
        }
        output.offer(WAKE);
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
        control.clear();
        output.offer(STOP);
        try { peer.close(); } catch (IOException ignored) { /* Already disconnected. */ }
        closeSent.countDown();
    }

    /// Writes Close, control, and data frames in priority order on a single writer thread.
    void writeLoop() {
        try {
            while (!stopped) {
                @Nullable Packet closeFrame = closing.getAndSet(null);
                if (closeFrame != null) {
                    send(closeFrame.opcode, closeFrame.bytes);
                    break;
                }
                @Nullable Packet pong = control.poll();
                if (pong != null) {
                    send(pong.opcode, pong.bytes);
                    continue;
                }
                var packet = output.take();
                if (packet == STOP) {
                    closeFrame = closing.getAndSet(null);
                    if (closeFrame != null) send(closeFrame.opcode, closeFrame.bytes);
                    break;
                }
                if (packet == WAKE) continue;
                send(packet.opcode, packet.bytes);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
            // Peer disappeared before receiving the frame.
        } finally {
            closeSent.countDown();
            close();
        }
    }

    /// Sends an unmasked, final frame with canonical payload length (writer thread only).
    private void send(int opcode, byte[] bytes) throws IOException {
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

    /// Schedules a Close frame without blocking indefinitely if the peer is stalled.
    private void sendClose(byte[] bytes) {
        if (stopped) return;
        closing.compareAndSet(null, new Packet(8, bytes));
        output.offer(STOP);
        try {
            if (!closeSent.await(300, TimeUnit.MILLISECONDS)) {
                close();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            close();
        }
    }

    /// Stops the reader with a WebSocket close status.
    @Override public void close(int code) {
        sendClose(new byte[]{(byte) (code >>> 8), (byte) code});
    }

    /// Validates the optional close code and UTF-8 reason.
    private void finish(byte[] bytes) throws IOException {
        if (bytes.length == 1) { close(1002); return; }
        if (bytes.length > 1) {
            var data = ByteBuffer.wrap(bytes);
            int code = Short.toUnsignedInt(data.getShort());
            if (code < 1000 || code == 1004 || code == 1005 || code == 1006
                    || code > 1014 && code < 3000 || code > 4999) {
                close(1002);
                return;
            }
            StandardCharsets.UTF_8.newDecoder().decode(data);
        }
        sendClose(bytes);
    }

    /// Reassembles fragmented messages and processes interleaved control frames.
    void readLoop(DataInputStream in, BiConsumer<Connection, String> message) throws IOException {
        @Nullable ByteArrayOutputStream fragments = null;
        int fragmentCount = 0;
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
                    close(1002);
                    return;
                }
                if (length == 126) {
                    length = in.readUnsignedShort();
                    if (length < 126) { close(1002); return; }
                } else if (length == 127) {
                    length = in.readLong();
                    if (length < 65536) { close(1002); return; }
                }
                int previous = opcode == 0 ? fragments.size() : 0;
                if (length > limit - previous) { close(1009); return; }
                if (opcode == 2) { close(1003); return; }
                var mask = new byte[4];
                in.readFully(mask);
                byte[] payload = new byte[(int) length];
                in.readFully(payload);
                for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];
                if (opcode == 8) { finish(payload); return; }
                if (opcode == 9) { enqueueControl(new Packet(10, payload)); continue; }
                if (opcode == 10) continue;
                if (!fin || fragments != null) {
                    if (++fragmentCount > MAX_FRAGMENTS) { close(1009); return; }
                    if (fragments == null) fragments = new ByteArrayOutputStream();
                    fragments.writeBytes(payload);
                    if (!fin) continue;
                    payload = fragments.toByteArray();
                    fragments = null;
                    fragmentCount = 0;
                }
                message.accept(this, StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload)).toString());
            }
        } catch (CharacterCodingException badUtf8) {
            close(1007);
        }
    }
}
