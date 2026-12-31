package org.glavo.oruto.app.tests;

import org.glavo.oruto.app.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.Themes;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises external UI loops, session-local resources and borrowed server infrastructure.
@NotNullByDefault
@Timeout(60)
final class MultiContextConcurrencyTest {
    /// Offscreen viewport used by all clients.
    private static final Size SIZE = new Size(160, 60);

    /// Provides an opaque source pixel.
    private static MemorySegment pixel(int red) {
        return MemorySegment.ofArray(new byte[]{(byte) red, 0, 0, -1});
    }

    /// Closing the first context reclaims its local image while seven peers continue drawing.
    @Test void parallelContexts() throws Exception {
        var threads = ConcurrentHashMap.<Thread>newKeySet();
        var ready = new CyclicBarrier(8);
        var retired = new CountDownLatch(1);
        MemorySegment pinned;
        try (var shared = new SharedAppAssets(null, ImageCodecRegistry.createDefault()); var pool = RenderExecutor.sharedPool(2);
             var clients = Executors.newFixedThreadPool(8)) {
            var preload = shared.registerPixels(1, 1, 4, ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, pixel(255));
            assertEquals(1, preload.value());
            pinned = Objects.requireNonNull(shared.image(preload)).segment();
            var config = AppLaunchConfig.builder("Clients", SIZE).sharedAssets(shared).renderExecutor(pool).build();
            var results = new ArrayList<Future<Void>>();
            for (int i = 0; i < 8; i++) {
                int id = i;
                results.add(clients.submit(() -> {
                    try (var host = new VirtualOutputHost()) {
                        var surface = host.createWindow(config.windowDescriptor());
                        surface.setFrameSink((frame, width, height, stride, bgra, pixels, damage) ->
                                threads.add(Thread.currentThread()));
                        var text = Signal.of("Initial");
                        MemorySegment local;
                        try (var session = OrutoApp.attachAdopted(host, surface, config, context -> {
                            var image = context.assets().registerPixels(1, 1, 4,
                                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, pixel(id));
                            assertEquals(1_000_000, image.value());
                            return RowWidget.create().children(ImageWidget.of(preload, new Size(1, 1)),
                                    ImageWidget.of(image, new Size(1, 1)), TextWidget.bind(text::get));
                        })) {
                            var context = session.context();
                            var assets = context.assets();
                            var window = context.primaryWindow();
                            assertSame(shared.fontManager(), assets.fontManager());
                            assertSame(shared.codecs(), assets.codecs());
                            var image = new ImageResourceId(1_000_000);
                            local = Objects.requireNonNull(assets.resolveImage(image)).segment();
                            window.session().runOnPresentBarrier(() -> {});
                            assertTrue(surface.presentedFrameCount() > 0);
                            ready.await(20, TimeUnit.SECONDS);
                            if (id != 0) assertTrue(retired.await(20, TimeUnit.SECONDS));
                            assets.releaseImage(preload);
                            assertSame(pinned, Objects.requireNonNull(assets.image(preload)).segment());
                            assertTrue(pinned.scope().isAlive());
                            assertTrue(local.scope().isAlive());
                            text.set("Client " + id);
                            context.theme().set(id % 2 == 0 ? Themes.dark() : Themes.light());
                            session.commitAll();
                            window.session().runOnPresentBarrier(() -> {});
                            assertNull(window.runtime().lastFailure());
                            assertTrue(surface.presentedFrameCount() >= 2);
                            assertEquals("Client " + id, text.get());
                            assertEquals(id % 2 == 0 ? ThemeAppearance.DARK : ThemeAppearance.LIGHT,
                                    context.theme().get().appearance());
                        }
                        assertFalse(local.scope().isAlive());
                        if (id == 0) retired.countDown();
                    }
                    return null;
                }));
            }
            for (var result : results) result.get(45, TimeUnit.SECONDS);
            assertTrue(pinned.scope().isAlive());
            assertEquals(2, threads.size());
            assertTrue(threads.stream().allMatch(thread -> thread.getName().startsWith("Oruto-RenderPool-")));
        }
        assertFalse(pinned.scope().isAlive());
    }

    /// Two independent contexts can share an event loop without one shutdown exiting the other.
    @Test void sameThread() {
        var a = Signal.of("A");
        var b = Signal.of("B");
        try (var host = new VirtualOutputHost(); var shared = new SharedAppAssets(null, ImageCodecRegistry.createDefault())) {
            var config = AppLaunchConfig.builder("EDT", SIZE).sharedAssets(shared).build();
            try (var second = OrutoApp.attach(host, config, ctx -> TextWidget.bind(b::get))) {
                second.context().theme().set(Themes.light());
                try (var first = OrutoApp.attach(host, config, ctx -> TextWidget.bind(a::get))) {
                    assertNotSame(first.windows(), second.windows());
                    first.context().theme().set(Themes.dark());
                    a.set("A changed");
                    b.set("B changed");
                    first.commitAll();
                    second.commitAll();
                    assertEquals(ThemeAppearance.LIGHT, second.context().theme().peek().appearance());
                    assertEquals(ThemeAppearance.DARK, first.context().theme().peek().appearance());
                }
                assertFalse(host.isExiting());
                var window = second.context().primaryWindow();
                long before = window.session().presentationCount();
                b.set("Still live");
                second.commitAll();
                assertTrue(window.session().presentationCount() > before);
                assertNull(window.runtime().lastFailure());
            }
        }
    }

    /// Environment changes before and after adoption reach the same mounted root.
    @Test void adoptedEnvironment() throws Exception {
        var shutdown = new AtomicInteger();
        var config = AppLaunchConfig.builder("External", SIZE).onShutdown(shutdown::incrementAndGet).build();
        try (var host = new VirtualOutputHost(); var session = OrutoApp.attachWindowless(host, config)) {
            assertNull(session.primaryWindow());
            var context = session.context();
            context.setLocale(Locale.JAPAN);
            context.themeMode().set(AppThemeMode.DARK);
            var surface = host.createWindow(config.windowDescriptor());
            var root = TextWidget.of("Adopted");
            var managed = session.adoptWindow(surface, config.windowDescriptor(), ignored -> root);
            assertSame(managed, session.primaryWindow());
            assertSame(surface, managed.surface());
            assertSame(context, root.environment().get(AppContext.CURRENT));
            assertSame(context.assets().fontManager(), root.environment().get(Environment.FONT_MANAGER));
            assertEquals(Locale.JAPAN, root.environment().get(Environment.LOCALE));
            assertEquals(ThemeAppearance.DARK, Theme.from(root.environment()).appearance());
            context.setLocale(Locale.FRANCE);
            context.themeMode().set(AppThemeMode.LIGHT);
            session.commitAll();
            assertEquals(Locale.FRANCE, root.environment().get(Environment.LOCALE));
            assertEquals(ThemeAppearance.LIGHT, Theme.from(root.environment()).appearance());
            assertTrue(surface.presentedFrameCount() >= 2);
            try (var other = Executors.newSingleThreadExecutor()) {
                other.submit(() -> {
                    assertThrows(IllegalStateException.class, session::close);
                    assertThrows(IllegalStateException.class, () -> OrutoApp.attachWindowless(host, config));
                }).get();
            }
            assertTrue(managed.isOpen());
        }
        assertEquals(1, shutdown.get());
    }

    /// Supplies the capability through a virtual server loop with one synthetic connection.
    @NotNullByDefault
    private static final class Server implements PlatformHost, MultiSessionHostCapability {
        /// Caller-owned server event loop.
        private final VirtualOutputHost loop = new VirtualOutputHost();
        /// Current connection count on this loop.
        private int count;

        /// Creates an isolated host after the server starts driving the loop.
        @Override public void setSessionHandler(BiFunction<PlatformHost, WindowSurface, AutoCloseable> handler) {
            loop.post(() -> {
                count++;
                try (var client = new VirtualOutputHost()) {
                    var surface = client.createWindow(new WindowDescriptor("Session", SIZE, false, false));
                    try (var session = (OrutoSession) handler.apply(client, surface)) {
                        var window = session.context().primaryWindow();
                        assertTrue(window.session().renderExecutor() instanceof SharedRenderPool);
                        assertSame(surface, window.surface());
                        window.session().runOnPresentBarrier(() -> {});
                        assertTrue(surface.presentedFrameCount() > 0);
                    }
                } finally {
                    count--;
                    loop.requestExit();
                }
            });
        }

        /// Reports connected clients.
        @Override public int activeSessionCount() { return count; }

        /// Advertises multi-session support.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == MultiSessionHostCapability.class ? type.cast(this) : null;
        }

        /// Identifies the test server.
        @Override public String name() { return "server"; }

        /// Drives synthetic connections.
        @Override public HostEventLoop eventLoop() { return loop; }

        /// Only session hosts create windows.
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { throw new AssertionError(); }

        /// Uses the virtual host clock.
        @Override public long nanoTime() { return loop.nanoTime(); }

        /// Releases the caller-owned loop.
        @Override public void close() { loop.close(); }
    }

    /// Server shutdown leaves supplied infrastructure usable and closes each client once.
    @Test void serverOwnership() throws Exception {
        var exits = new AtomicInteger();
        var builder = AppLaunchConfig.builder("Server", SIZE).onShutdown(exits::incrementAndGet);
        try (var host = new VirtualOutputHost(); var server = new Server(); var shared = new SharedAppAssets(null, ImageCodecRegistry.createDefault());
             var pool = RenderExecutor.sharedPool(1)) {
            assertThrows(UnsupportedOperationException.class,
                    () -> OrutoApp.runMultiSessionWithHost(host, builder.build(), ctx -> BoxWidget.create()));
            try (var defaults = new Server()) {
                OrutoApp.runMultiSessionWithHost(defaults, builder.build(), ctx -> TextWidget.of("Default"));
            }
            var config = builder.renderExecutor(pool).sharedAssets(shared).build();
            OrutoApp.runMultiSessionWithHost(server, config, context -> {
                assertEquals(1, server.activeSessionCount());
                assertSame(shared.fontManager(), context.assets().fontManager());
                return TextWidget.of("Borrowed");
            });
            assertEquals(2, exits.get());
            assertEquals(0, server.activeSessionCount());
            assertThrows(IllegalStateException.class, () -> OrutoApp.attach(host, config, ctx -> {
                throw new IllegalStateException("Failed mount");
            }));
            assertEquals(3, exits.get());
            try (var session = OrutoApp.attach(host, config, ctx -> TextWidget.of("Still live"))) {
                session.commitAll();
            }
            assertEquals(4, exits.get());
        }
    }
}
