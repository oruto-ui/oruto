package org.glavo.oruto.widgets.osk.tests;

import java.util.function.BooleanSupplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.SystemBackCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceKind;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.osk.OSKHostWidget;
import org.glavo.oruto.widgets.osk.OSKTriggerPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies gamepad virtual cursor navigation and LIFO system Back dismissal via {@link WindowHostSession}.
@NotNullByDefault
final class OSKGamepadAndBackDismissTest {
    /// Moving the virtual keycap cursor and activating keys leaves UI focus on the target field;
    /// a system Back press dismisses the visible keyboard cleanly.
    @Test void gamepadCursorAndSystemBackDismiss() {
        var host = new StubPlatformHost();
        var window = new StubWindowSurface();
        var runtime = new UIRuntime();
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(new ResourceKey(ResourceKind.FONT, 1L), () -> {});
        var presenter = new SurfacePresenter() {
            @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                             @Nullable DamageRegion logicalDamage, long presentationId) {
                return true;
            }
        };

        try (var session = new WindowHostSession(host, window, runtime, presenter, tracker, RenderThreadingMode.INLINE)) {
            var field = TextFieldWidget.of("");
            var oskHost = OSKHostWidget.of(field).triggerPolicy(OSKTriggerPolicy.AUTO_WHEN_NO_NATIVE_IME);
            session.mount(oskHost, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));

            assertFalse(session.hasNativeIME());
            assertTrue(runtime.focusManager().requestFocus(new FocusTarget(field.input()), FocusOrigin.GAMEPAD));
            session.commit();

            // AUTO_WHEN_NO_NATIVE_IME opens automatically on a surface without native IME capability.
            assertTrue(oskHost.isVisible().peek());

            // Row 0 of QWERTY starts at "q"; move right twice to "e" and activate.
            var kb = oskHost.keyboard();
            assertEquals(0, kb.cursorRow());
            assertEquals(0, kb.cursorCol());
            kb.moveCursor(0, 2);
            assertEquals(0, kb.cursorRow());
            assertEquals(2, kb.cursorCol());
            kb.activateSelectedKey();
            // Move down to row 1 col 2 ("d") and activate.
            kb.moveCursor(1, 0);
            kb.activateSelectedKey();
            session.commit();

            assertEquals("ed", field.text());
            assertEquals(field.input(), runtime.focusManager().currentFocus().widget());

            // System Back consumes the event and dismisses the keyboard.
            assertNotNull(host.backHandler);
            assertTrue(host.backHandler.getAsBoolean());
            session.commit();
            assertFalse(oskHost.isVisible().peek());
        }
    }

    /// Minimal inline stub platform host exposing {@link SystemBackCapability} only.
    @NotNullByDefault
    private static final class StubPlatformHost implements PlatformHost, SystemBackCapability {
        /// Installed system Back callback.
        @Nullable BooleanSupplier backHandler;
        /// Synchronous single-thread event loop.
        private final HostEventLoop loop = new HostEventLoop() {
            @Override public boolean isPlatformThread() { return true; }
            @Override public void post(Runnable task) { task.run(); }
            @Override public void wakeUp() {}
            @Override public void requestExit() {}
            @Override public void runLoop() {}
        };

        @Override public String name() { return "stub-no-ime"; }
        @Override public HostEventLoop eventLoop() { return loop; }
        @Override public long nanoTime() { return System.nanoTime(); }
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
            throw new UnsupportedOperationException();
        }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == SystemBackCapability.class ? type.cast(this) : null;
        }
        @Override public void setBackHandler(@Nullable BooleanSupplier handler) {
            backHandler = handler;
        }
        @Override public void close() {}
    }

    /// Minimal stub window surface advertising no native IME capability.
    @NotNullByDefault
    private static final class StubWindowSurface implements WindowSurface {
        /// Current lifecycle state.
        private SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;

        @Override public long surfaceId() { return 1L; }
        @Override public long surfaceGeneration() { return 1L; }
        @Override public SurfaceLifecycleState lifecycleState() { return state; }
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(800, 600), new IntSize(800, 600), 1f, Rect.EMPTY);
        }
        @Override public void setFramePacing(FramePacingConfig config) {}
        @Override public void requestWakeup() {}
        @Override public void setTitle(String title) {}
        @Override public void setVisible(boolean visible) {}
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
            throw new UnsupportedOperationException();
        }
        @Override public <C> @Nullable C queryCapability(Class<C> type) { return null; }
        @Override public void close() { state = SurfaceLifecycleState.CLOSED; }
    }
}
