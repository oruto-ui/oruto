package org.glavo.oruto.webview.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.webview.*;
import org.glavo.oruto.webview.spi.*;
import org.glavo.oruto.widgets.DialogWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Headless browser contract tests.
@NotNullByDefault
public class WebViewCoreTest {
    /// Creates a host with an inline renderer.
    private WindowHostSession session(VirtualOutputHost host, VirtualOutputSurface window) {
        return new WindowHostSession(host, window, new UIRuntime(), new CPUSurfacePresenter()::present,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE);
    }

    /// Simulates a runtime missing after a successful availability check.
    @NotNullByDefault
    public static class FailingProvider implements WebViewEngineProvider {
        /// Number of creation attempts.
        private int attempts;
        /// Test identifier.
        @Override public String id() { return "broken"; }
        /// Offscreen engine.
        @Override public WebViewPresentationMode presentationMode() { return WebViewPresentationMode.EXTERNAL_SURFACE_OSR; }
        /// Preferred during discovery.
        @Override public int priority() { return 1; }
        /// Discovery succeeds.
        @Override public boolean isAvailable(PlatformHost host) { return true; }
        /// Fails at creation time.
        @Override public WebViewEngine create(WebViewConfig config, PlatformHost host, WebViewHostCallbacks callbacks) {
            attempts++;
            throw new IllegalStateException("Engine unavailable");
        }
    }

    /// Discoverable fallback using the deterministic offscreen engine.
    @NotNullByDefault
    public static final class WorkingProvider extends FailingProvider {
        /// Installed fallback identifier.
        @Override public String id() { return "mock-osr"; }
        /// Creates a fresh offscreen engine.
        @Override public WebViewEngine create(WebViewConfig config, PlatformHost host, WebViewHostCallbacks callbacks) {
            return new MockOSRWebViewEngine.Provider().create(config, host, callbacks);
        }
    }

    /// Programmatic and named chains continue through creation failures.
    @Test void engineFallback() {
        var first = new FailingProvider();
        var selected = WebViewConfig.builder().engineSelector((all, host, env) ->
                List.of(first, new MockOSRWebViewEngine.Provider())).build();
        var named = WebViewConfig.builder().engineFallbackOrder("unknown", "broken", "mock-osr").build();
        for (var config : List.of(selected, named)) {
            try (var host = new VirtualOutputHost(); var controller = new WebViewController(config);
                 var session = session(host, host.createWindow(new WindowDescriptor("Test", new Size(64, 48), true, true)))) {
                session.mount(new WebViewWidget(controller));
                assertEquals("mock-osr", controller.activeEngineId());
            }
        }
        assertEquals(1, first.attempts);
    }

    /// Navigation, messages, pointer, keyboard and IME.
    @Test void offscreen() {
        var provider = new MockOSRWebViewEngine.Provider();
        var config = WebViewConfig.builder().initialURL("oruto://app/hello").build();
        try (var host = new VirtualOutputHost(); var controller = new WebViewController(config, provider);
             var session = session(host, host.createWindow(new WindowDescriptor("Test", new Size(320,180), true,true)))) {
            controller.registerSchemeHandler("ORUTO", request -> WebResourceResponse.html("Welcome"));
            assertThrows(IllegalArgumentException.class, () -> controller.registerSchemeHandler("HTTPS", request -> null));
            var view = new WebViewWidget(controller);
            session.mount(view);
            var engine = provider.engine();
            var channel = engine.channel();
            assertEquals("mock-osr", controller.activeEngineId());
            assertEquals("Welcome", controller.evaluateJs("document.body.innerHTML").join());
            assertEquals(320, session.resolveExternalPixelFrame(channel.viewId()).width());
            controller.loadHTML("Inline", null);
            assertTrue(controller.state().get().canGoBack());
            controller.goBack();
            assertEquals("oruto://app/hello", controller.state().get().url());
            var received = new ArrayList<String>();
            var unsubscribe = controller.onMessage("test", received::add);
            controller.postMessage("test", "first");
            unsubscribe.run();
            controller.postMessage("test", "second");
            assertEquals(List.of("first"), received);
            host.drainPending();
            session.commit();
            session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.DOWN,
                    20, 20, 0, 0, 1, 1, 0, 1));
            session.commit();
            assertNotNull(engine.lastPointer());
            assertNotNull(session.resolveExternalPixelFrame(channel.popupId()));
            var osr = (OSRWebViewHostWidget) view.children().getFirst();
            assertEquals(CursorShape.TEXT, osr.cursorShape(false, false));
            session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 65, 0, "a", 0, 2, 0x04, "a", "A", false));
            assertNotNull(engine.lastKey());
            for (var kind : List.of(IMEEventKind.UPDATE_PREEDIT, IMEEventKind.COMMIT)) {
                var event = new IMEEvent(kind,"abc",-1,-1,List.of(),3,3);
                osr.applyIMEEvent(event);
                assertSame(event, engine.lastIME());
                assertEquals(kind == IMEEventKind.UPDATE_PREEDIT, osr.hasPreedit());
            }
            assertEquals(36, osr.imeAnchor().caretLogical().x());
            channel.clearPopup();
            assertNull(session.resolveExternalPixelFrame(channel.popupId()));
        }
    }

    /// Mock native slot with committed placement.
    @NotNullByDefault
    private static final class Slot implements NativeViewHostCapability, NativeViewHandle {
        /// Last placement.
        @Nullable NativeViewPlacement placement;
        /// Disposal counter.
        int closes;
        /// Headless container.
        @Override public NativeViewContainerKind containerKind() { return NativeViewContainerKind.HEADLESS; }
        /// No OS handle.
        @Override public long parentNativeHandle() { return 0; }
        /// Returns this single slot.
        @Override public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) { return this; }
        /// No optional transport.
        @Override public <C> @Nullable C queryCapability(Class<C> type) { return null; }
        /// Test identity.
        @Override public long viewId() { return 1; }
        /// Records placement.
        @Override public void updatePlacement(NativeViewPlacement p) { placement = p; }
        /// No native focus.
        @Override public void requestFocus() {}
        /// No accelerators.
        @Override public void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> filter) {}
        /// Records teardown.
        @Override public void close() { closes++; }
    }

    /// Modal barriers hide embedded children.
    @Test void placement() {
        var slot = new Slot();
        try (var host = new VirtualOutputHost(System::nanoTime, 2)) {
            var surface = host.createWindow(new WindowDescriptor("Test", new Size(320,180), true,true));
            surface.setNativeViewHost(slot);
            try (var session = session(host, surface)) {
                var dialog = DialogWidget.of("Modal", BoxWidget.create());
                var view = new NativeViewWidget(new NativeViewSlotConfig("Slot", false));
                session.mount(org.glavo.oruto.core.widgets.StackWidget.create().children(view, dialog));
                assertEquals(new IntRect(0,0,640,360), slot.placement.physicalBounds());
                assertEquals(slot.placement.physicalBounds(), slot.placement.physicalClip());
                assertFalse(slot.placement.occludedByModal());
                session.runtime().runEventBatch(dialog::open);
                session.commit();
                assertTrue(slot.placement.occludedByModal());
            }
            assertEquals(1, slot.closes);
        }
    }

    /// Verifies OSRWebViewHostWidget releases pointer capture on unmount, ignores off-thread cursor updates after unmount,
    /// and WebViewWidget closes internally created controllers on disposal.
    @Test void unmountCaptureAndCursorSafetyAndIframeBase() {
        var provider = new MockOSRWebViewEngine.Provider();
        var config = WebViewConfig.builder().initialHTML("<html><head></head><body>Hi</body></html>").build();
        try (var host = new VirtualOutputHost();
             var session = session(host, host.createWindow(new WindowDescriptor("Test", new Size(320, 180), true, true)))) {
            var widget = new WebViewWidget(config, provider);
            var controller = widget.controller();
            var unsub = controller.onMessage("chan", msg -> {});
            unsub.run();
            assertDoesNotThrow(() -> controller.onMessageFromJs("chan", "ignored"));

            session.mount(widget);
            var osr = (OSRWebViewHostWidget) widget.children().getFirst();
            session.onPointerEvent(new HostPointerEvent(7, HostPointerKind.MOUSE, HostPointerAction.DOWN,
                    10, 10, 0, 0, 1, 1, 0, 1));
            session.commit();
            session.mount(BoxWidget.create());
            // Post-unmount worker-thread cursor change must be ignored safely.
            var workerError = new java.util.concurrent.atomic.AtomicReference<@Nullable Throwable>();
            var t = Thread.ofPlatform().start(() -> {
                try { osr.cursorShape(CursorShape.POINTER); }
                catch (Throwable ex) { workerError.set(ex); }
            });
            assertDoesNotThrow(() -> t.join(2000));
            assertNull(workerError.get());
            // Owned controller was closed on unmount so reopening rejects new loads.
            assertThrows(IllegalStateException.class, () -> controller.loadURL("about:blank"));
        }

        // Exercise WebIframeWebViewEngineProvider base-tag insertion.
        var htmlOut = new java.util.concurrent.atomic.AtomicReference<String>();
        var iframeSlot = new org.glavo.oruto.spi.nativeview.WebIframeSlotCapability() {
            @Override public void setURL(String url) {}
            @Override public void setHTML(String html) { htmlOut.set(html); }
            @Override public void postMessage(String channel, String payload) {}
            @Override public void setMessageListener(@Nullable java.util.function.BiConsumer<String, String> listener) {}
        };
        var iframeHandle = new NativeViewHandle() {
            @Override public long viewId() { return 2; }
            @Override public void updatePlacement(NativeViewPlacement p) {}
            @Override public void requestFocus() {}
            @Override public void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> filter) {}
            @Override public void close() {}
            @Override public <C> @Nullable C queryCapability(Class<C> type) {
                return type == org.glavo.oruto.spi.nativeview.WebIframeSlotCapability.class ? type.cast(iframeSlot) : null;
            }
        };
        var webHost = new org.glavo.oruto.spi.host.PlatformHost() {
            @Override public String name() { return "web"; }
            @Override public org.glavo.oruto.spi.host.HostEventLoop eventLoop() { throw new UnsupportedOperationException(); }
            @Override public org.glavo.oruto.spi.surface.WindowSurface createWindow(WindowDescriptor d) { throw new UnsupportedOperationException(); }
            @Override public long nanoTime() { return System.nanoTime(); }
            @Override public <C> @Nullable C queryCapability(Class<C> type) { return null; }
            @Override public void close() {}
        };
        var iframeProvider = new WebIframeWebViewEngineProvider();
        assertTrue(iframeProvider.isAvailable(webHost));
        try (var ctrl = new WebViewController(WebViewConfig.builder().build())) {
            var eng = (NativeHostWebViewEngine) iframeProvider.create(WebViewConfig.builder().build(), webHost, ctrl);
            eng.attach(iframeHandle);
            eng.loadHTML("<!DOCTYPE html><html><head><title>T</title></head><body>x</body></html>", "https://example.com/a/");
            assertTrue(htmlOut.get() != null && htmlOut.get().contains("<head><base href='https://example.com/a/'>"));
            eng.close();
        }
    }
}
