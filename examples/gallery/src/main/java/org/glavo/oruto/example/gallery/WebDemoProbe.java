package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.spi.host.PlatformHost;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Authenticated smoke client exercising the actual showcase presenter and fallback.
@NotNullByDefault
final class WebDemoProbe implements WebSocket.Listener {
    /// Whether the application permits acceleration.
    private final boolean accelerate;
    /// Completes after receiving a software frame following device loss.
    private final CompletableFuture<Boolean> done = new CompletableFuture<>();
    /// Fragments of a server control message.
    private final StringBuilder control = new StringBuilder();
    /// First fragment of the current binary packet.
    private int opcode;
    /// Server sent shader initialization.
    private boolean initialized;
    /// Optional Studio selection action, absent for mirror clients.
    private final @Nullable java.util.function.Consumer<String> switcher;
    /// Explicit switches already requested.
    private int transitions;
    /// Received a GPU submission.
    private boolean submitted;

    /// Runs with or without a remote adapter.
    private WebDemoProbe(boolean accelerate, @Nullable java.util.function.Consumer<String> switcher) {
        this.accelerate = accelerate;
        this.switcher = switcher;
    }

    /// Waits only during pre-loop smoke checks, when no UI events are needed.
    static void awaitPresentation(WindowHostSession session) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (session.presentedCommitVersion() < session.runtime().commitVersion()) {
            if (System.nanoTime() >= deadline) throw new IllegalStateException("Presentation timeout");
            LockSupport.parkNanos(1_000_000);
        }
    }

    /// Pumps the host normally while the JDK client handles all socket callbacks.
    static void run(PlatformHost host, URI uri, boolean accelerate) {
        run(host, uri, accelerate, null);
    }

    /// Verifies explicit raster and GPU requests before simulating loss of the second device.
    static void run(PlatformHost host, URI uri, boolean accelerate,
                    @Nullable java.util.function.Consumer<String> switcher) {
        var probe = new WebDemoProbe(accelerate, switcher);
        try (var client = HttpClient.newHttpClient()) {
            var ws = client.newWebSocketBuilder().header("Origin", "http://" + uri.getRawAuthority())
                    .buildAsync(URI.create("ws://" + uri.getRawAuthority() + "/ws"
                            + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery())), probe)
                    .orTimeout(10, TimeUnit.SECONDS).join();
            try {
                probe.done.orTimeout(20, TimeUnit.SECONDS).whenComplete((result, error) -> host.eventLoop().requestExit());
                host.eventLoop().runLoop();
                probe.done.join();
            } finally {
                ws.abort();
            }
        }
    }

    /// Negotiates after hello, keeping browser behavior independent of message fragmentation.
    @Override public @Nullable CompletionStage<?> onText(WebSocket socket, CharSequence text, boolean last) {
        control.append(text);
        if (last) {
            if (control.indexOf("\"hello\"") >= 0) socket.sendText("""
                    {"type":"client_caps","webgpu":true,"preferredFormat":"bgra8unorm","maxTextureDimension":8192}
                    """, true);
            if (control.indexOf("\"gpu_init\"") >= 0) initialized = true;
            control.setLength(0);
        }
        socket.request(1);
        return null;
    }

    /// Simulates device loss after the first batch and requires a fresh PNG.
    @Override public @Nullable CompletionStage<?> onBinary(WebSocket socket, ByteBuffer data, boolean last) {
        if (opcode == 0 && data.hasRemaining()) opcode = data.get() & 255;
        if (last) {
            if (opcode == 2 && !submitted) {
                if (!initialized || !accelerate) done.completeExceptionally(new AssertionError("Unexpected GPU batch"));
                if (switcher != null && transitions == 0) {
                    transitions++;
                    switcher.accept("raster");
                } else if (switcher == null || transitions == 2 && initialized) {
                    submitted = true;
                    socket.sendText("""
                            {"type":"client_caps","webgpu":false}
                            """, true);
                }
            } else if (opcode == 1 && switcher != null && transitions == 1) {
                initialized = false;
                transitions++;
                switcher.accept("webgpu");
            } else if (opcode == 1 && (!accelerate || submitted)) {
                done.complete(true);
            }
            opcode = 0;
        }
        socket.request(1);
        return null;
    }

    /// Propagates transport errors to the smoke task.
    @Override public void onError(WebSocket socket, Throwable failure) {
        done.completeExceptionally(failure);
    }
}
