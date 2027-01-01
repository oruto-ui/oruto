package org.glavo.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.external.ExternalSharedFrame;
import org.glavo.oruto.spi.external.SharedTextureImportCapability;
import org.glavo.oruto.spi.gpu.GPUReadbackCapability;
import org.glavo.oruto.spi.output.SharedTextureExportCapability;
import org.glavo.oruto.spi.output.SharedTextureHandleKind;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.Win32EventLoop;
import org.glavo.oruto.platform.xdg.XDGPlatformHost;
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
                if (host.name().equals("win32")) assertEquals(NativeSurfaceKind.WIN32_HWND, handle.nativeSurfaceKind());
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
        try (var host = new Win32PlatformHost()) {
            assertEquals("win32", host.name());
            slot(host);
        }
    }
    /// XDG slots require a display connection.
    @Test void xdgSlot() {
        Assumptions.assumeTrue(System.getProperty("os.name").matches("Linux|.*BSD")
                && (System.getenv("DISPLAY") != null || System.getenv("WAYLAND_DISPLAY") != null));
        try (var host = new XDGPlatformHost()) { slot(host); }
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
        var config = WebViewConfig.builder().preferredEngineId(id).incognito(incognito).initialHTML("""
                <!doctype html><title>Oruto WebView2</title>
                <style>html { background: red }</style>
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
             var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            controller.onMessage("ready", ready::set);
            controller.onMessage("reply", reply::set);
            controller.registerSchemeHandler("oruto", r -> switch (r.uri().toString()) {
                case "oruto://app/test" -> WebResourceResponse.html("<title>Pending</title><script src='title.js'></script>");
                case "oruto://app/title.js" -> new WebResourceResponse(200, "text/javascript",
                        "document.title='Custom Scheme'".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                default -> null;
            });
            var browser = new WebViewWidget(controller);
            boolean offscreen = id.equals("webview2-osr");
            session.mount(offscreen ? org.glavo.oruto.core.widgets.StackWidget.create().children(browser,
                    BoxWidget.create().size(32, 32).style(s -> s.background(Color.BLACK))) : browser);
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
                            if (offscreen && !composited(session)) return;
                            timeout.pageReady();
                            result.set(controller.evaluateJS("21 * 2"));
                            controller.postMessage("ping", "world");
                        } else if (result.get().isDone() && "world".equals(reply.get())) {
                            reply.set("done");
                            if (customSchemes) controller.loadURL("oruto://app/test");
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

    /// Waits for the red document in the mounted scene and checks that the Oruto overlay covers it.
    private static boolean composited(WindowHostSession session) {
        session.commit();
        var scene = Objects.requireNonNull(session.runtime().lastScene());
        var resources = new SceneRenderResources(SceneRenderResources.EMPTY.images(), SceneRenderResources.EMPTY.glyphs(),
                SceneRenderResources.EMPTY.colors(), id -> {
                    @Nullable var frame = session.resolveExternalPixelFrame(id);
                    return frame == null ? null : new SceneImageView(frame.pixels(), frame.width(), frame.height(),
                            frame.strideBytes(), ScenePixelFormat.BGRA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
                });
        int w = Math.round(scene.viewportSize().width() * scene.scaleFactor());
        int h = Math.round(scene.viewportSize().height() * scene.scaleFactor());
        var pixels = MemorySegment.ofArray(new int[w * h]);
        var target = CPURenderTarget.of(pixels, w, h, w * 4, ScenePixelFormat.BGRA8_UNORM,
                SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
        new CPURenderer().render(scene, target, resources);
        if (pixels.getAtIndex(ValueLayout.JAVA_INT, w * (h / 2) + w / 2) != 0xffff0000) return false;
        assertEquals(0xff000000, pixels.getAtIndex(ValueLayout.JAVA_INT, 8 * w + 8));
        CompletableFuture.runAsync(() -> sharedComposite(session, scene, w, h)).join();
        return true;
    }

    /// Samples the captured texture on another thread and device, rejecting any upload fallback.
    private static void sharedComposite(WindowHostSession session, Scene scene, int w, int h) {
        try (var device = D3D11GPUBackend.createDefault()) {
            var imports = Objects.requireNonNull(device.queryCapability(SharedTextureImportCapability.class));
            if (!imports.supportsSharedImport()) return;
            var downloads = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));
            var empty = GPURenderResources.EMPTY;
            var releases = new java.util.concurrent.atomic.AtomicInteger();
            var resources = new GPURenderResources(empty.images(), empty.glyphs(), empty.colors(), id -> {
                var lease = Objects.requireNonNull(session.resolveExternalSharedFrame(id), "Missing shared WebView2 frame");
                assertEquals(SharedTextureHandleKind.DXGI_SHARED_HANDLE, lease.descriptor().kind());
                assertEquals(GPUTextureFormat.BGRA8_UNORM, lease.descriptor().format());
                var release = Objects.requireNonNull(lease.onGPURelease());
                return new GPUExternalSurface.SharedSurface(new ExternalSharedFrame(lease.revision(), lease.descriptor(),
                        lease.premultipliedAlpha(), () -> {
                            release.run();
                            releases.incrementAndGet();
                        }, () -> fail("Unexpected WebView2 CPU fallback")));
            });
            try (var output = device.createTexture(SharedTextureExportCapability.renderDescriptor(
                    w, h, GPUTextureFormat.BGRA8_UNORM, "Browser output")); var renderer = new GPURenderer(device)) {
                var pixels = MemorySegment.ofArray(new int[w * h]);
                for (int i = 0; i < 2; i++) {
                    renderer.renderToTexture(scene, output, resources, null);
                    downloads.readback(output, pixels, w * 4);
                    assertEquals(0xffff0000, pixels.getAtIndex(ValueLayout.JAVA_INT, w * (h / 2) + w / 2));
                    assertEquals(0xff000000, pixels.getAtIndex(ValueLayout.JAVA_INT, 8 * w + 8));
                }
            }
            assertEquals(2, releases.get(), "Both the cached and replay leases must retire");
        }
    }

    /// Exercises service discovery, attachment, message exchange and custom resources through the OSR widget.
    @Test void offscreenBrowser() throws Exception {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows") && Win32EventLoop.interactiveDesktop());
        try (var host = new Win32PlatformHost()) {
            Assumptions.assumeTrue(new WebView2OSREngineProvider().isAvailable(host));
            var before = profiles();
            run(host, "webview2-osr");
            for (int i = 0; i < 135 && !before.containsAll(profiles()); i++) Thread.sleep(100);
            assertTrue(before.containsAll(profiles()), "Temporary offscreen profile retained");
        }
    }

    /// Captures a live DOM change from mouse input and recreates the frame pool at a new scale.
    @Test void offscreenPixels() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows") && Win32EventLoop.interactiveDesktop());
        try (var host = new Win32PlatformHost()) {
            var provider = new WebView2OSREngineProvider();
            Assumptions.assumeTrue(provider.isAvailable(host));
            var loop = host.eventLoop();
            var config = WebViewConfig.builder().incognito(true).build();
            var held = new AtomicReference<@Nullable ExternalSharedFrame>();
            try (var window = host.createWindow(new WindowDescriptor("Offscreen", new Size(320, 200), true, true));
                 var controller = new WebViewController(config);
                 var channel = new ExternalSurfaceChannel();
                 var engine = provider.create(config, host, controller)) {
                long hwnd = Objects.requireNonNull(window.queryCapability(NativeViewHostCapability.class)).parentNativeHandle();
                engine.attach(channel, hwnd);
                engine.resize(200, 140, 1);
                engine.loadHTML("""
                        <!doctype html><style>html{background:red}</style>
                        <input id="editor">
                        <script>
                        onclick = () => {
                            editor.focus();
                            document.documentElement.style.background = 'blue';
                        };
                        editor.oninput = () => {
                            if (editor.value === 'a b') document.documentElement.style.background = 'lime';
                        };
                        </script>
                        """, null);
                int[] stage = {0};
                var failure = new AtomicReference<Throwable>();
                var cancel = loop.scheduleAt(host.nanoTime() + TimeUnit.SECONDS.toNanos(30), loop::requestExit);
                channel.setFrameAvailableListener(() -> loop.post(() -> {
                    try {
                        var frame = Objects.requireNonNull(channel.pixelFrame());
                        assertEquals(GPUTextureFormat.BGRA8_UNORM, frame.format());
                        int argb = frame.pixels().get(ValueLayout.JAVA_INT_UNALIGNED, 0);
                        if (stage[0] == 0 && argb == 0xffff0000) {
                            assertEquals(200, frame.width());
                            assertEquals(140, frame.height());
                            held.set(channel.sharedFrame());
                            stage[0]++;
                            engine.setFocused(true);
                            for (var action : List.of(PointerAction.MOVE, PointerAction.DOWN, PointerAction.UP))
                                engine.sendPointerEvent(new PointerEvent(1, PointerKind.MOUSE, action, 40, 40, host.nanoTime(), 1, 1));
                        } else if (stage[0] == 1 && argb == 0xff0000ff) {
                            stage[0]++;
                            engine.resize(160, 100, 1.5f);
                        } else if (stage[0] == 2 && argb == 0xff0000ff && frame.width() == 240) {
                            assertEquals(150, frame.height());
                            stage[0]++;
                            engine.sendKeyEvent(new KeyEvent(KeyAction.DOWN, PhysicalKey.UNKNOWN, null, null, false, "a", 0, host.nanoTime()));
                            engine.sendKeyEvent(new KeyEvent(KeyAction.DOWN, PhysicalKey.SPACE, null, null, false, null, 0, host.nanoTime()));
                            engine.sendIMEEvent(new IMEEvent(IMEEventKind.COMMIT, "b", -1, -1, List.of(), 1, 1));
                        } else if (stage[0] == 3 && argb == 0xff00ff00) {
                            stage[0]++;
                            loop.requestExit();
                        }
                    } catch (Throwable error) { failure.set(error); loop.requestExit(); }
                }));
                loop.runLoop();
                cancel.run();
                if (failure.get() != null) throw new AssertionError(failure.get());
                assertEquals(4, stage[0], "Expected initial, clicked, resized and edited frames");
            } finally {
                @Nullable var red = held.get();
                if (red != null) {
                    try { verifyRetiredFrame(red); }
                    finally { Objects.requireNonNull(red.onGPURelease()).run(); }
                }
            }
        }
    }

    /// The original red frame survives subsequent edits, a resize and producer shutdown.
    private static void verifyRetiredFrame(ExternalSharedFrame frame) {
        try (var device = D3D11GPUBackend.createDefault()) {
            var imports = Objects.requireNonNull(device.queryCapability(SharedTextureImportCapability.class));
            if (!imports.supportsSharedImport()) return;
            try (var old = imports.importSharedTexture(frame.descriptor())) {
                var copy = MemorySegment.ofArray(new int[200 * 140]);
                Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class))
                        .readback(old.texture(), copy, 200 * 4);
                assertEquals(0xffff0000, copy.get(ValueLayout.JAVA_INT, 0));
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
                    .initialURL("oruto://app/test").build();
            var modal = org.glavo.oruto.base.reactive.Signal.of(false);
            var sizedBefore = new AtomicReference<CompletableFuture<String>>();
            var sizedAfter = new AtomicReference<CompletableFuture<String>>();
            var failure = new AtomicReference<Throwable>();
            try (var window = host.createWindow(new WindowDescriptor("BrowserZOrder", new Size(360, 240), true, true));
                 var controller = new WebViewController(config);
                 var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                         new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var reset = Objects.requireNonNull(window.queryCapability(PresentationSurfaceResetCapability.class));
                assertTrue(reset.resetPresentationSurface());
                long renderHwnd = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
                long parentHwnd = Objects.requireNonNull(window.queryCapability(NativeViewHostCapability.class)).parentNativeHandle();
                controller.registerSchemeHandler("oruto", r ->
                        WebResourceResponse.html("<title>Visible Check</title><body style='margin:0'>OK</body>"));
                var webView = new WebViewWidget(controller);
                var root = org.glavo.oruto.core.widgets.StackWidget.create().children(
                        webView,
                        org.glavo.oruto.core.component.SwitchWidget.of(modal, open -> open
                                ? org.glavo.oruto.core.widgets.BoxWidget.create().size(360f, 240f)
                                        .hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.MODAL_BARRIER)
                                : org.glavo.oruto.core.widgets.BoxWidget.create()));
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
                                sizedBefore.set(controller.evaluateJS("innerWidth > 0 && innerHeight > 0"));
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
                                sizedAfter.set(controller.evaluateJS("innerWidth > 0 && innerHeight > 0"));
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
