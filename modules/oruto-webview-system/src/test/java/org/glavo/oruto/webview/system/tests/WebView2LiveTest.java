package org.glavo.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.Win32EventLoop;
import org.glavo.oruto.platform.xdg.XdgPlatformHost;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.webview.*;
import org.glavo.oruto.webview.system.*;
import java.util.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Hidden window and live browser exercises with a bounded message pump.
@NotNullByDefault
class WebView2LiveTest {
    /// Allows a cold browser profile to start without extending the checks on a loaded page.
    @NotNullByDefault
    private static final class PageTimeout {
        /// Deadline on the event loop's monotonic clock.
        private long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);

        /// Starts the interaction timeout once the initial document is ready.
        void pageReady() {
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        }

        /// Whether the current phase has timed out.
        boolean expired() {
            return System.nanoTime() - deadline >= 0;
        }
    }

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
        run(host, id, true, true);
    }

    /// Exercises inline HTML and script messaging even when legacy WebKit lacks optional features.
    static void run(PlatformHost host, String id, boolean incognito, boolean customSchemes) {
        var config = WebViewConfig.builder().preferredEngineId(id).incognito(incognito).initialHtml("""
                <!doctype html><title>Oruto WebView2</title>
                <script>
                    window.addEventListener('oruto:message', function (e) { oruto.postMessage('reply', e.detail.payload); });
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
                var timeout = new PageTimeout();
                timer.scheduleWithFixedDelay(() -> loop.post(() -> {
                    try {
                        var state = controller.state().get();
                        if (timeout.expired())
                            fail("Timed out " + state + " ready=" + ready + " reply=" + reply + " script=" + result);
                        if (state.loading()) return;
                        if (state.title().equals("Custom Scheme")) { loop.requestExit(); return; }
                        if (!state.title().equals("Oruto WebView2") || ready.get() == null) return;
                        if (result.get() == null) {
                            timeout.pageReady();
                            result.set(controller.evaluateJs("21 * 2"));
                            controller.postMessage("ping", "world");
                        } else if (result.get().isDone() && "world".equals(reply.get())) {
                            reply.set("done");
                            if (customSchemes) controller.loadUrl("oruto://app/test");
                            else loop.requestExit();
                        }
                    } catch (Throwable error) { failure.set(error); loop.requestExit(); }
                }), 20, 30, TimeUnit.MILLISECONDS);
                loop.runLoop();
            }
            if (failure.get() != null) throw new AssertionError(failure.get());
            assertEquals("hello-from-edge", ready.get());
            assertEquals("42", result.get().join());
            assertEquals("done", reply.get());
            if (customSchemes) {
                assertEquals("Custom Scheme", controller.state().get().title());
                assertEquals("oruto://app/test", controller.state().get().url());
            }
        }
    }

    /// Ensures WebView2 stays above a presentation child and handles modal occlusion visibility toggles.
    @Test void presentationChildAndVisibility() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows") && Win32EventLoop.interactiveDesktop());
        try (var host = new Win32PlatformHost()) {
            Assumptions.assumeTrue(new WebView2EngineProvider().isAvailable(host));
            var loop = (Win32EventLoop) host.eventLoop();
            var config = WebViewConfig.builder().preferredEngineId("webview2").incognito(true)
                    .initialUrl("oruto://app/test").build();
            var modal = org.glavo.oruto.base.reactive.Signal.of(false);
            var sizedBefore = new AtomicReference<CompletableFuture<String>>();
            var sizedAfter = new AtomicReference<CompletableFuture<String>>();
            var failure = new AtomicReference<Throwable>();
            try (var window = host.createWindow(new WindowDescriptor("BrowserZOrder", new Size(360, 240), true, true));
                 var controller = new WebViewController(config);
                 var session = new WindowHostSession(host, window, new UiRuntime(), (s, scene, r) -> true,
                         new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var reset = Objects.requireNonNull(window.queryCapability(PresentationSurfaceResetCapability.class));
                assertTrue(reset.resetPresentationSurface());
                long renderHwnd = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
                long parentHwnd = Objects.requireNonNull(window.queryCapability(NativeViewHostCapability.class)).parentNativeHandle();
                controller.registerSchemeHandler("oruto", r ->
                        WebResourceResponse.html("<title>Visible Check</title><body style='margin:0'>OK</body>"));
                var webView = new WebViewWidget(controller);
                var root = org.glavo.oruto.core.widgets.Stack.create().children(
                        webView,
                        org.glavo.oruto.core.component.Switch.of(modal, open -> open
                                ? org.glavo.oruto.core.widgets.Box.create().size(360f, 240f)
                                        .hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.MODAL_BARRIER)
                                : org.glavo.oruto.core.widgets.Box.create()));
                session.mount(root);
                assertEquals("webview2", controller.activeEngineId());
                var order = loop.childOrder(parentHwnd);
                assertEquals(renderHwnd, order.getLast());
                assertTrue(order.size() >= 2, "Expected WebView child slot above presentation child");
                int[] stage = {0};
                try (var timer = Executors.newSingleThreadScheduledExecutor()) {
                    var timeout = new PageTimeout();
                    timer.scheduleWithFixedDelay(() -> loop.post(() -> {
                        try {
                            var state = controller.state().get();
                            if (timeout.expired()) {
                                fail("Timed out stage=" + stage[0] + " state=" + state
                                        + " before=" + sizedBefore + " after=" + sizedAfter);
                            }
                            if (state.loading() || !state.title().equals("Visible Check")) return;
                            if (stage[0] == 0) {
                                timeout.pageReady();
                                sizedBefore.set(controller.evaluateJs("innerWidth > 0 && innerHeight > 0"));
                                stage[0] = 1;
                            } else if (stage[0] == 1 && sizedBefore.get().isDone()) {
                                assertEquals("true", sizedBefore.get().join());
                                session.runtime().runEventBatch(() -> modal.set(true));
                                session.commit();
                                var hits = Objects.requireNonNull(session.runtime().lastHitTestSnapshot());
                                assertTrue(hits.isBlocked(webView.children().getFirst(), null),
                                        "Expected modal barrier to occlude the native WebView slot");
                                stage[0] = 2;
                            } else if (stage[0] == 2) {
                                session.runtime().runEventBatch(() -> modal.set(false));
                                session.commit();
                                var hits = Objects.requireNonNull(session.runtime().lastHitTestSnapshot());
                                assertFalse(hits.isBlocked(webView.children().getFirst(), null),
                                        "Expected WebView slot to become unblocked after modal dismissal");
                                sizedAfter.set(controller.evaluateJs("innerWidth > 0 && innerHeight > 0"));
                                stage[0] = 3;
                            } else if (stage[0] == 3 && sizedAfter.get().isDone()) {
                                assertEquals("true", sizedAfter.get().join());
                                var currentOrder = loop.childOrder(parentHwnd);
                                assertEquals(renderHwnd, currentOrder.getLast());
                                loop.requestExit();
                            }
                        } catch (Throwable error) {
                            failure.set(error);
                            loop.requestExit();
                        }
                    }), 20, 30, TimeUnit.MILLISECONDS);
                    loop.runLoop();
                }
                if (failure.get() != null) throw new AssertionError(failure.get());
                assertEquals("true", sizedBefore.get().join());
                assertEquals("true", sizedAfter.get().join());
            }
        }
    }
}
