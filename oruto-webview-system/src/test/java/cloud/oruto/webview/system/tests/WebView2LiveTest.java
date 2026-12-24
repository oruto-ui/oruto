package cloud.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.base.geometry.*;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.host.*;
import cloud.oruto.platform.win32.Win32PlatformHost;
import cloud.oruto.platform.win32.internal.Win32EventLoop;
import cloud.oruto.platform.xdg.XdgPlatformHost;
import cloud.oruto.spi.host.*;
import cloud.oruto.spi.nativeview.*;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.*;
import cloud.oruto.webview.*;
import cloud.oruto.webview.system.*;
import java.util.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Hidden window and live browser exercises with a bounded message pump.
@NotNullByDefault
class WebView2LiveTest {
    /// Slot contract is independent of the optional browser runtime.
    static void slot(PlatformHost host) {
        try (var window = host.createWindow(new WindowDescriptor("Slots", new Size(200, 160), true, true))) {
            var factory = Objects.requireNonNull(window.queryCapability(NativeViewHostCapability.class));
            assertNotEquals(0, factory.parentNativeHandle());
            var child = factory.createNativeViewSlot(new NativeViewSlotConfig("Test", false));
            try (child) {
                var handle = Objects.requireNonNull(child.queryCapability(NativeHandleCapability.class));
                assertNotEquals(0, handle.nativeHandle());
                assertNotEquals(factory.parentNativeHandle(), handle.nativeHandle());
                if (host.name().equals("Win32")) assertEquals(NativeSurfaceKind.WIN32_HWND, handle.nativeSurfaceKind());
                var area = new IntRect(4, 8, 120, 96);
                for (boolean modal : new boolean[]{false, true, false}) {
                    child.updatePlacement(new NativeViewPlacement(area, area, 1, true, modal));
                    child.updatePlacement(new NativeViewPlacement(area, new IntRect(10, 15, 48, 40), 1, true, modal));
                }
            }
            child.close();
            assertNull(child.queryCapability(NativeHandleCapability.class));
        }
    }
    /// Windows child window creation, clipping and disposal.
    @Test void windowsSlot() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost()) { slot(host); }
    }
    /// XDG slots require a display connection.
    @Test void xdgSlot() {
        Assumptions.assumeTrue(System.getProperty("os.name").matches("Linux|.*BSD")
                && (System.getenv("DISPLAY") != null || System.getenv("WAYLAND_DISPLAY") != null));
        try (var host = new XdgPlatformHost()) { slot(host); }
    }
    /// Exercises the installed Evergreen runtime.
    @Test void browser() throws Exception {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows") && Win32EventLoop.interactiveDesktop());
        try (var host = new Win32PlatformHost()) {
            Assumptions.assumeTrue(new WebView2EngineProvider().isAvailable(host));
            var before = profiles();
            run(host, "webview2");
            for (int i = 0; i < 135 && !before.containsAll(profiles()); i++) Thread.sleep(100);
            assertTrue(before.containsAll(profiles()), "Temporary Edge profile retained");
        }
    }
    /// Snapshots temporary browser directories without modifying them.
    private static @Unmodifiable Set<Path> profiles() throws Exception {
        try (var entries = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return entries.filter(p -> p.getFileName().toString().startsWith("oruto-webview2-"))
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
        }
    }
    /// Tests both directions of the bridge and an in-memory navigation.
    static void run(PlatformHost host, String id) {
        var config = WebViewConfig.builder().preferredEngineId(id).incognito(true).initialHtml("""
                <!doctype html><title>Oruto WebView2</title>
                <script>
                    window.addEventListener('oruto:message', e => oruto.postMessage('reply', e.detail.payload));
                    window.oruto.postMessage('ready','hello-from-edge');
                </script>
                """).build();
        var loop = host.eventLoop();
        var ready = new AtomicReference<String>();
        var reply = new AtomicReference<String>();
        var result = new AtomicReference<CompletableFuture<String>>();
        var failure = new AtomicReference<Throwable>();
        try (var window = host.createWindow(new WindowDescriptor("Browser", new Size(320, 200), true, true));
             var controller = new WebViewController(config);
             var session = new WindowHostSession(host, window, new UiRuntime(), (s,scene,r) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            controller.onMessage("ready", ready::set);
            controller.onMessage("reply", reply::set);
            controller.registerSchemeHandler("oruto", r -> switch (r.uri().toString()) {
                case "oruto://app/test" -> WebResourceResponse.html("<title>Pending</title><script src='title.js'></script>");
                case "oruto://app/title.js" -> new WebResourceResponse(200, "text/javascript",
                        "document.title='Custom Scheme'".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                default -> null;
            });
            session.mount(new WebViewWidget(controller));
            assertEquals(id, controller.activeEngineId());
            try (var timer = Executors.newSingleThreadScheduledExecutor()) {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                timer.scheduleWithFixedDelay(() -> loop.post(() -> {
                    try {
                        var state = controller.state().get();
                        if (System.nanoTime() >= deadline)
                            fail("Timed out " + state + " ready=" + ready + " reply=" + reply + " script=" + result);
                        if (state.loading()) return;
                        if (state.title().equals("Custom Scheme")) { loop.requestExit(); return; }
                        if (!state.title().equals("Oruto WebView2") || ready.get() == null) return;
                        if (result.get() == null) {
                            result.set(controller.evaluateJs("21 * 2"));
                            controller.postMessage("ping", "world");
                        } else if (result.get().isDone() && "world".equals(reply.get())) {
                            reply.set("done");
                            controller.loadUrl("oruto://app/test");
                        }
                    } catch (Throwable error) { failure.set(error); loop.requestExit(); }
                }), 20, 30, TimeUnit.MILLISECONDS);
                loop.runLoop();
            }
            if (failure.get() != null) throw new AssertionError(failure.get());
            assertEquals("hello-from-edge", ready.get());
            assertEquals("42", result.get().join());
            assertEquals("Custom Scheme", controller.state().get().title());
            assertEquals("oruto://app/test", controller.state().get().url());
        }
    }
}
