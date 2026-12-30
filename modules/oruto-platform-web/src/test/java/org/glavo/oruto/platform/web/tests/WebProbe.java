package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One browser connection with independently consumable control and raster messages.
@NotNullByDefault
final class WebProbe implements WebSocket.Listener, AutoCloseable {
    /// Complete text messages in wire order.
    private final BlockingQueue<String> controls = new LinkedBlockingQueue<>();
    /// Complete frame packets including the binary header.
    private final BlockingQueue<byte[]> tiles = new LinkedBlockingQueue<>();
    /// Close status from the server, including application and capacity failures.
    private final CompletableFuture<Integer> closed = new CompletableFuture<>();

    /// Receives the server's final control frame.
    @Override public @Nullable CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
        closed.complete(status);
        return null;
    }

    /// Surfaces transport failures to callers awaiting an orderly close.
    @Override public void onError(WebSocket ws, Throwable failure) {
        closed.completeExceptionally(failure);
    }

    /// Waits for the server to close this socket.
    int closeStatus() { return closed.orTimeout(8, TimeUnit.SECONDS).join(); }

    /// Current fragmented control message.
    private final StringBuilder text = new StringBuilder();
    /// Current fragmented tile.
    private final ByteArrayOutputStream binary = new ByteArrayOutputStream();
    /// Client resources for this tab.
    private final HttpClient client = HttpClient.newHttpClient();
    /// Authenticated connection.
    private final WebSocket socket;

    /// Opens a same-origin WebSocket using the server's published endpoint.
    WebProbe(WebPlatformHost host) {
        this(Objects.requireNonNull(host.baseURI()), host.authToken() == null ? null : "oruto_session=" + host.authToken());
    }

    /// Connects using the specified navigation credential or session cookie.
    WebProbe(URI base, @Nullable String cookie) {
        String origin = base.getScheme() + "://" + base.getRawAuthority();
        var builder = client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5)).header("Origin", origin);
        if (cookie != null) builder.header("Cookie", cookie);
        try {
            socket = builder.buildAsync(URI.create("ws://" + base.getRawAuthority() + "/ws" + (base.getRawQuery() == null ? "" : "?" + base.getRawQuery())), this)
                    .orTimeout(8, TimeUnit.SECONDS).join();
        } catch (RuntimeException failure) {
            client.shutdownNow();
            throw failure;
        }
    }

    /// Runs a blocking browser script while this thread owns the event loop.
    static void run(WebPlatformHost host, Runnable test) {
        var result = new CompletableFuture<@Nullable Void>();
        Thread.startVirtualThread(() -> {
            try {
                test.run();
                result.complete(null);
            } catch (Throwable error) {
                result.completeExceptionally(error);
            } finally {
                host.eventLoop().requestExit();
            }
        });
        host.eventLoop().runLoop();
        result.join();
    }

    /// Serializes UI reads and mutations with incoming events.
    static <T> T call(WebPlatformHost host, Supplier<T> op) {
        if (host.eventLoop().isPlatformThread()) return op.get();
        return CompletableFuture.supplyAsync(op, host.eventLoop()::post).orTimeout(5, TimeUnit.SECONDS).join();
    }

    /// Awaits an observable UI state without blocking the server thread.
    static void until(WebPlatformHost host, BooleanSupplier ready) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!call(host, ready::getAsBoolean)) {
            if (System.nanoTime() >= deadline) throw new AssertionError("UI state timeout");
            LockSupport.parkNanos(1_000_000);
        }
    }

    /// Publishes only reassembled JSON messages.
    @Override public @Nullable CompletionStage<?> onText(WebSocket ws, CharSequence part, boolean last) {
        text.append(part);
        if (last) {
            controls.add(text.toString());
            text.setLength(0);
        }
        ws.request(1);
        return null;
    }

    /// Collects the full header and PNG even across multiple callbacks.
    @Override public @Nullable CompletionStage<?> onBinary(WebSocket ws, ByteBuffer part, boolean last) {
        var fragment = new byte[part.remaining()];
        part.get(fragment);
        binary.writeBytes(fragment);
        if (last) {
            tiles.add(binary.toByteArray());
            binary.reset();
        }
        ws.request(1);
        return null;
    }

    /// Fails on a missing message instead of indefinitely waiting for a stalled socket.
    private static <T> T take(BlockingQueue<T> queue, long deadline, String expected) {
        try {
            @Nullable T item = queue.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
            if (item == null) throw new AssertionError("Timeout waiting for " + expected);
            return item;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    /// Consumes control messages through the requested type.
    String await(String type) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            String json = take(controls, deadline, type);
            if (type.equals(((Map<?, ?>) JSONCodec.parse(json)).get("type"))) return json;
        }
        throw new AssertionError("Missing " + type);
    }

    /// Returns the next raster packet.
    byte[] tile() {
        return take(tiles, System.nanoTime() + TimeUnit.SECONDS.toNanos(8), "tile");
    }

    /// Writes one control message.
    void send(String json) {
        socket.sendText(json, true).orTimeout(5, TimeUnit.SECONDS).join();
    }

    /// Simulates a lost browser connection without a close handshake.
    void abort() {
        socket.abort();
    }

    /// Requests a normal close unless already aborted.
    @Override public void close() {
        try {
            if (!closed.isDone() && !socket.isOutputClosed()) {
                socket.sendClose(1000, "").orTimeout(5, TimeUnit.SECONDS).join();
            }
        } finally {
            client.shutdownNow();
        }
    }
}
