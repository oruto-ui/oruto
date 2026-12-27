package org.glavo.oruto.platform.web;

import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.platform.web.internal.net.WebServer;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Admits isolated browser connections and joins their UI writers before server resources retire.
@NotNullByDefault
final class WebSessions {
    /// The reader waits only for construction of the UI queue, never for application setup.
    @NotNullByDefault
    private record Handle(Thread thread, CompletableFuture<@Nullable WebSessionHost> ready) {
        /// Stops an existing or starting UI writer.
        void stop() {
            ready.thenAccept(host -> {
                if (host != null) host.close();
            });
        }
    }

    /// Atomic admission and removal share a monitor. Message lookup never takes it.
    private final ConcurrentHashMap<Connection, Handle> live = new ConcurrentHashMap<>();
    /// Shared immutable listener settings.
    private final WebServerConfig config;
    /// Application factory installed before acceptance starts.
    private final BiFunction<PlatformHost, WindowSurface, AutoCloseable> handler;
    /// Receives failures without running on the coordinator loop.
    private final BiConsumer<Long, Throwable> failure;
    /// Unique session number across reconnections.
    private long sequence;
    /// Refuses new sessions during server shutdown.
    private boolean stopping;

    /// Creates an admission gate for one server.
    WebSessions(WebServerConfig config, BiFunction<PlatformHost, WindowSurface, AutoCloseable> handler,
                BiConsumer<Long, Throwable> failure) {
        this.config = config;
        this.handler = Objects.requireNonNull(handler);
        this.failure = failure;
    }

    /// Includes both starting and closing applications.
    int size() { return live.size(); }

    /// Admits at most the configured number of simultaneous sessions.
    void open(Connection peer, WebServer server) {
        synchronized (live) {
            if (!stopping && live.size() < config.maxConcurrentSessions()) {
                long id = ++sequence;
                var ready = new CompletableFuture<@Nullable WebSessionHost>();
                Thread.Builder builder = config.useVirtualSessionThreads()
                        ? Thread.ofVirtual() : Thread.ofPlatform().daemon(true);
                var thread = builder.name("Oruto-WebSession-" + id).unstarted(() -> run(id, peer, server, ready));
                live.put(peer, new Handle(thread, ready));
                try {
                    thread.start();
                } catch (RuntimeException | Error error) {
                    live.remove(peer);
                    throw error;
                }
                return;
            }
        }
        peer.close(1013);
    }

    /// Contains application, input and cleanup failures within the originating connection.
    private void run(long id, Connection peer, WebServer server, CompletableFuture<@Nullable WebSessionHost> ready) {
        try {
            var host = new WebSessionHost(id, peer, config, server);
            ready.complete(host);
            host.run(handler);
        } catch (Throwable cause) {
            ready.complete(null);
            peer.close(1011);
            failure.accept(id, cause);
        } finally {
            peer.close();
            synchronized (live) {
                live.remove(peer);
            }
        }
    }

    /// Preserves wire order even when the browser sends input immediately after upgrade.
    void route(Connection peer, Wire wire) {
        @Nullable var handle = live.get(peer);
        if (handle == null) return;
        @Nullable var session = handle.ready.join();
        if (session != null) session.post(wire);
    }

    /// Stops just the departing session.
    void disconnect(Connection peer) {
        @Nullable var handle = live.get(peer);
        if (handle != null) handle.stop();
    }

    /// Stops accepting before closing sockets and gives all writers one shared grace period.
    void shutdown(WebServer server) {
        @Unmodifiable List<Handle> snapshot;
        synchronized (live) {
            stopping = true;
            snapshot = List.copyOf(live.values());
        }
        try {
            server.close();
        } finally {
            snapshot.forEach(Handle::stop);
            if (!join(snapshot, 5)) {
                for (var handle : snapshot) if (handle.thread.isAlive()) handle.thread.interrupt();
                if (!join(snapshot, 1)) throw new IllegalStateException("Web sessions did not stop in time");
            }
        }
    }

    /// Preserves interruption without abandoning teardown of sibling sessions.
    private static boolean join(@Unmodifiable List<Handle> handles, int seconds) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        boolean interrupted = false;
        try {
            for (var handle : handles) {
                while (handle.thread.isAlive()) {
                    long left = deadline - System.nanoTime();
                    if (left <= 0) return false;
                    try {
                        TimeUnit.NANOSECONDS.timedJoin(handle.thread, left);
                    } catch (InterruptedException ignored) {
                        interrupted = true;
                    }
                }
            }
            return true;
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
