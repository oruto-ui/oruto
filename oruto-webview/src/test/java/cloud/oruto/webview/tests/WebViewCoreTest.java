package cloud.oruto.webview.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.base.geometry.*;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.host.*;
import cloud.oruto.core.input.*;
import cloud.oruto.core.widgets.*;
import cloud.oruto.render.cpu.CpuSurfacePresenter;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.ime.*;
import cloud.oruto.spi.nativeview.*;
import cloud.oruto.spi.surface.*;
import cloud.oruto.webview.*;
import cloud.oruto.webview.spi.*;
import cloud.oruto.widgets.Dialog;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Headless browser contract tests.
@NotNullByDefault
class WebViewCoreTest {
    /// Creates a host with an inline renderer.
    private WindowHostSession session(VirtualOutputHost host, VirtualOutputSurface window) {
        return new WindowHostSession(host, window, new UiRuntime(), new CpuSurfacePresenter()::present,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE);
    }

    /// Navigation, messages, pointer, keyboard and IME.
    @Test void offscreen() {
        var provider = new MockOsrWebViewEngine.Provider();
        var config = WebViewConfig.builder().initialUrl("oruto://app/hello").build();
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
            controller.loadHtml("Inline", null);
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
            var osr = (OsrWebViewHost) view.children().getFirst();
            assertEquals(CursorShape.TEXT, osr.cursorShape(false, false));
            session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 65, 0, "a", 0, 2));
            assertNotNull(engine.lastKey());
            for (var kind : List.of(ImeEventKind.UPDATE_PREEDIT, ImeEventKind.COMMIT)) {
                var event = new ImeEvent(kind,"abc",-1,-1,List.of(),3,3);
                osr.applyImeEvent(event);
                assertSame(event, engine.lastIme());
                assertEquals(kind == ImeEventKind.UPDATE_PREEDIT, osr.hasPreedit());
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
                var dialog = Dialog.of("Modal", Box.create());
                var view = new NativeViewWidget(new NativeViewSlotConfig("Slot", false));
                session.mount(cloud.oruto.core.widgets.Stack.create().children(view, dialog));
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
}
