package org.glavo.oruto.platform.xdg.tests;

import org.jetbrains.annotations.*;

import org.glavo.oruto.platform.xdg.internal.dbus.*;

import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static java.nio.charset.StandardCharsets.US_ASCII;

/// One local D-Bus peer with automatic EXTERNAL, Hello and match handling.
@NotNullByDefault
final class MockBus implements AutoCloseable {
    /// Socket path kept short for Windows sockaddr_un.
    private final Path path;
    /// Listening endpoint.
    private final ServerSocketChannel server;
    /// Accepted socket.
    private final CompletableFuture<SocketChannel> peer = new CompletableFuture<>();
    /// Application messages in arrival order.
    private final BlockingQueue<DbusMessage> messages = new LinkedBlockingQueue<>();
    /// Server serial allocator.
    private final AtomicInteger serial = new AtomicInteger();
    /// Reader task, joined on teardown.
    private final Thread worker;
    /// Unexpected protocol failures.
    private volatile @Nullable Throwable failure;
    /// Distinguishes local cancellation from authentication failures.
    private volatile boolean closing;

    /// Opens an isolated socket.
    MockBus() throws IOException {
        path = Path.of(System.getProperty("java.io.tmpdir"), "bus-" + Long.toHexString(System.nanoTime()));
        server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
        try {
            server.bind(UnixDomainSocketAddress.of(path));
        } catch (IOException e) {
            server.close();
            throw e;
        }
        worker = Thread.ofVirtual().start(this::serve);
    }

    /// Connects a real client with a deterministic auth identity.
    DbusConnection connect() throws IOException {
        return DbusConnection.connect(path, "1000");
    }

    /// Reads a fixed authentication command.
    private static void expect(SocketChannel socket, String text) throws IOException {
        var data = ByteBuffer.allocate(text.length());
        while (data.hasRemaining()) if (socket.read(data) < 0) throw new IOException("Missing command");
        if (!text.equals(new String(data.array(), US_ASCII))) throw new AssertionError("Unexpected command");
    }

    /// Authenticates and handles management traffic independently of the test.
    private void serve() {
        try (var socket = server.accept()) {
            peer.complete(socket);
            expect(socket, "\0AUTH EXTERNAL 31303030\r\n");
            write(socket, "OK 0123456789abcdef0123456789abcdef\r\n".getBytes(US_ASCII));
            expect(socket, "BEGIN\r\n");
            var hello = DbusCodec.read(socket);
            if (!hello.member().equals("Hello")) throw new AssertionError(hello);
            reply(hello, DbusValue.s(":1.42"));
            try {
                while (socket.isOpen()) {
                    var request = DbusCodec.read(socket);
                    switch (request.member()) {
                        case "AddMatch", "RemoveMatch" -> {
                            if ((request.flags() & DbusMessage.NO_REPLY_EXPECTED) == 0) reply(request);
                        }
                        default -> messages.add(request);
                    }
                }
            } catch (java.io.EOFException | java.net.SocketException ignored) {
                // The client closed the connection.
            }
        } catch (Throwable e) {
            if (!closing) failure = e;
            peer.completeExceptionally(e);
        }
    }

    /// Waits for a single non-management message.
    DbusMessage take() throws InterruptedException {
        var result = messages.poll(5, TimeUnit.SECONDS);
        if (result == null) throw new AssertionError("No D-Bus message", failure);
        return result;
    }

    /// Sends a method return.
    void reply(DbusMessage call, DbusValue... args) {
        send(2, call.serial(), "", "", "", "", args);
    }

    /// Sends a named error.
    void error(DbusMessage call, String name) {
        send(3, call.serial(), "", "", "", name);
    }

    /// Delivers an object method call.
    int call(String path, String iface, String member, DbusValue... args) {
        return send(1, 0, path, iface, member, "", args);
    }

    /// Broadcasts a signal.
    void signal(String path, String iface, String member, DbusValue... args) {
        send(4, 0, path, iface, member, "", args);
    }

    /// Sends a big-endian frame to exercise both wire byte orders.
    private int send(int type, int reply, String path, String iface, String member, String error, DbusValue... args) {
        var message = new DbusMessage(type, 0, serial.incrementAndGet(), reply, ":1.7", ":1.42",
                path, iface, member, error, List.of(args));
        try {
            write(peer.join(), DbusCodec.encode(message, ByteOrder.BIG_ENDIAN));
        } catch (IOException e) {
            if (!closing) throw new AssertionError(e);
        }
        return message.serial();
    }

    /// Prevents interleaving between test and broker writers.
    private synchronized void write(SocketChannel socket, byte[] data) throws IOException {
        var bytes = ByteBuffer.wrap(data);
        while (bytes.hasRemaining()) socket.write(bytes);
    }

    /// Stops both endpoints and removes the socket file.
    @Override
    public void close() {
        closing = true;
        try {
            server.close();
            worker.interrupt();
            worker.join(5000);
            Files.deleteIfExists(path);
            if (worker.isAlive() || failure != null) throw new AssertionError("Broker failed", failure);
        } catch (IOException | InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
