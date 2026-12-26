package org.glavo.oruto.platform.xdg.internal.dbus;

import org.jetbrains.annotations.*;

import org.glavo.oruto.platform.xdg.internal.XdgCall;

import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SocketChannel;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

import static java.nio.charset.StandardCharsets.US_ASCII;

/// One authenticated Unix session. Reply callbacks must never block the reader.
@NotNullByDefault
public final class DbusConnection implements AutoCloseable {
    /// Bus management service and interface.
    private static final String BUS = "org.freedesktop.DBus";
    /// Standard management path.
    private static final String ROOT = "/org/freedesktop/DBus";
    /// Full-duplex transport.
    private final SocketChannel socket;
    /// Serial allocator shared by requests, replies and signals.
    private final AtomicInteger ids = new AtomicInteger();
    /// Calls waiting for replies.
    private final ConcurrentMap<Integer, CompletableFuture<DbusMessage>> pending = new ConcurrentHashMap<>();
    /// Bus-wide signal observers.
    private final CopyOnWriteArrayList<Consumer<DbusMessage>> listeners = new CopyOnWriteArrayList<>();
    /// Exported object subtrees.
    private final ConcurrentMap<String, Function<DbusMessage, CompletableFuture<List<DbusValue>>>> handlers =
            new ConcurrentHashMap<>();
    /// Connection termination notification.
    private final CompletableFuture<Void> disconnected = new CompletableFuture<>();
    /// Unique name assigned during Hello.
    private String name = "";

    /// Resolves the supported transport before probing native credentials.
    public static DbusConnection connect(String address) throws IOException {
        @Nullable var path = DbusAddress.parse(address);
        if (path == null) throw new IOException("No Unix path in D-Bus address");
        return connect(path, Integer.toUnsignedString(XdgCall.uid()));
    }

    /// Authenticates an explicit decimal identity, including on non-POSIX test hosts.
    public static DbusConnection connect(Path path, String identity) throws IOException {
        var socket = SocketChannel.open(StandardProtocolFamily.UNIX);
        var connection = new DbusConnection(socket);
        var timeout = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(5000);
                connection.close();
            } catch (InterruptedException ignored) {
                // Handshake completed.
            }
        });
        try {
            socket.connect(UnixDomainSocketAddress.of(path));
            connection.write(("\0AUTH EXTERNAL " + HexFormat.of().formatHex(identity.getBytes(US_ASCII))
                    + "\r\n").getBytes(US_ASCII));
            var line = ByteBuffer.allocate(1024);
            while (line.position() < 1024) {
                line.limit(line.position() + 1);
                if (socket.read(line) < 0) throw new IOException("D-Bus authentication closed");
                if (line.get(line.position() - 1) == '\n') break;
            }
            String result = new String(line.array(), 0, line.position(), US_ASCII);
            if (!result.startsWith("OK ") || !result.endsWith("\r\n")) throw new IOException("EXTERNAL rejected");
            connection.write("BEGIN\r\n".getBytes(US_ASCII));
            Thread.ofVirtual().name("xdg-dbus-reader").start(connection::receive);
            var reply = connection.call(BUS, ROOT, BUS, "Hello").get();
            if (reply.type() != 2) throw new IOException("D-Bus Hello rejected");
            connection.name = reply.body().getFirst().text();
            return connection;
        } catch (InterruptedException interrupted) {
            connection.close();
            Thread.currentThread().interrupt();
            throw new IOException("D-Bus connection interrupted", interrupted);
        } catch (IOException | ExecutionException | RuntimeException e) {
            connection.close();
            throw new IOException("D-Bus connection failed", e);
        } finally {
            timeout.interrupt();
        }
    }

    /// Owns a dedicated Unix socket.
    private DbusConnection(SocketChannel socket) { this.socket = socket; }

    /// Unique sender name for request handles and object references.
    public String uniqueName() { return name; }

    /// Completes on local close or peer disconnect.
    public CompletableFuture<Void> disconnected() { return disconnected; }

    /// Allocates a nonzero serial.
    private int next() { return ids.updateAndGet(n -> n == -1 ? 1 : n + 1); }

    /// Completes normally for either METHOD_RETURN or ERROR.
    public CompletableFuture<DbusMessage> call(String destination, String path, String iface, String member,
                                               DbusValue... args) {
        int id = next();
        var request = new DbusMessage(1, 0, id, 0, "", destination, path, iface, member, "", List.of(args));
        var future = new CompletableFuture<DbusMessage>();
        pending.put(id, future);
        future.whenComplete((_, _) -> pending.remove(id, future));
        if (!socket.isOpen()) future.completeExceptionally(new IOException("D-Bus closed"));
        else {
            try {
                send(request);
            } catch (RuntimeException e) {
                future.completeExceptionally(e);
            }
        }
        return future;
    }

    /// Adds a daemon match. Observers filter incoming signals locally, including directed signals.
    public CompletableFuture<Runnable> addSignalListener(String rule, Consumer<DbusMessage> observer) {
        listeners.add(observer);
        var match = DbusValue.s(rule);
        return call(BUS, ROOT, BUS, "AddMatch", match).<Runnable>thenApply(reply -> {
            if (reply.type() != 2) throw new IllegalStateException(reply.errorName());
            return () -> {
                if (listeners.remove(observer)) {
                    // Removal may be immediately followed by disconnect. No reply is consumed.
                    send(new DbusMessage(1, DbusMessage.NO_REPLY_EXPECTED, next(), 0, "", BUS,
                            ROOT, BUS, "RemoveMatch", "", List.of(match)));
                }
            };
        }).whenComplete((_, failure) -> {
            if (failure != null) listeners.remove(observer);
        });
    }

    /// Registers a path prefix and returns its removal action.
    public Runnable registerObjectHandler(String prefix,
            Function<DbusMessage, CompletableFuture<List<DbusValue>>> handler) {
        if (handlers.putIfAbsent(prefix, handler) != null) throw new IllegalArgumentException(prefix);
        return () -> handlers.remove(prefix, handler);
    }

    /// Broadcasts a signal.
    public void signal(String path, String iface, String member, DbusValue... args) {
        send(new DbusMessage(4, 0, next(), 0, "", "", path, iface, member, "", List.of(args)));
    }

    /// Serializes writers independently of the reader.
    private synchronized void write(byte[] bytes) throws IOException {
        var buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) socket.write(buffer);
    }

    /// Treats a partial write as a disconnect.
    private void send(DbusMessage message) {
        try {
            write(DbusCodec.encode(message, ByteOrder.LITTLE_ENDIAN));
        } catch (IOException e) {
            close();
        }
    }

    /// Dispatches incoming calls, signals and out-of-order replies.
    private void receive() {
        try {
            while (socket.isOpen()) {
                var message = DbusCodec.read(socket);
                switch (message.type()) {
                    case 1 -> invoke(message);
                    case 4 -> {
                        for (var listener : listeners) {
                            try {
                                listener.accept(message);
                            } catch (RuntimeException ignored) {
                                // Isolate malformed signals from tearing down the shared session bus.
                            }
                        }
                    }
                    default -> {
                        @Nullable var future = pending.remove(message.replySerial());
                        if (future != null) future.complete(message);
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // A malformed message or broken socket invalidates the stream.
        } finally {
            close();
        }
    }

    /// Routes to the longest matching prefix and respects NO_REPLY_EXPECTED.
    private void invoke(DbusMessage request) {
        var match = handlers.keySet().stream().filter(prefix ->
                request.path().equals(prefix) || request.path().startsWith(prefix.endsWith("/") ? prefix : prefix + "/"))
                .max(java.util.Comparator.comparingInt(String::length));
        try {
            var handler = match.map(handlers::get);
            if (handler.isEmpty()) respond(request, "UnknownObject", List.of());
            else handler.get().apply(request).whenComplete((values, failure) -> {
                if (failure != null) respond(request, "Failed", List.of());
                else respond(request, "", values);
            });
        } catch (RuntimeException ignored) {
            respond(request, "InvalidArgs", List.of());
        }
    }

    /// Addresses the return to the caller's unique name.
    private void respond(DbusMessage request, String error, List<DbusValue> values) {
        if ((request.flags() & DbusMessage.NO_REPLY_EXPECTED) == 0) {
            send(new DbusMessage(error.isEmpty() ? 2 : 3, 0, next(), request.serial(), "", request.sender(),
                    "", "", "", error.isEmpty() ? "" : BUS + ".Error." + error, values));
        }
    }

    /// Unblocks all I/O and resolves outstanding calls.
    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // Pending requests must still be failed.
        }
        if (disconnected.complete(null)) {
            pending.values().forEach(future -> future.completeExceptionally(new IOException("D-Bus closed")));
            handlers.clear();
            listeners.clear();
        }
    }
}
