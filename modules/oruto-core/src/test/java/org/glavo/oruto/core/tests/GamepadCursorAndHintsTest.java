package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualControllerCapability;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.CursorCapability;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.glavo.oruto.spi.surface.HostScrollPhase;
import org.glavo.oruto.spi.surface.HostScrollSource;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Verifies gamepad cursor auto-hiding in {@link WindowHostSession} and additive merging of
/// {@link FocusedValues#GAMEPAD_HINTS} along the active focus chain.
@NotNullByDefault
final class GamepadCursorAndHintsTest {
    /// Creates a standard Xbox controller descriptor.
    private static ControllerInfo xboxPad(long id) {
        return new ControllerInfo(id, "Xbox Pad", 0x045e, 0x028e, "xbox-" + id,
                ControllerKind.GAMEPAD, ControllerGlyphStyle.XBOX, true, false, false, -1, false, "test");
    }

    /// Creates a mouse move host event at the specified logical coordinates.
    private static HostPointerEvent mouseMove(float x, float y, long nanos) {
        return new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.MOVE,
                x, y, 0f, 0f, 0, 0, 0, nanos,
                HostScrollSource.UNKNOWN, HostScrollPhase.NONE, false, false);
    }

    /// Forwarding {@link WindowSurface} exposing a recording {@link CursorCapability}.
    @NotNullByDefault
    private static final class CursorTrackingWindow implements WindowSurface {
        private final WindowSurface delegate;
        final AtomicReference<CursorShape> cursor = new AtomicReference<>(CursorShape.DEFAULT);
        private final CursorCapability cap = cursor::set;

        CursorTrackingWindow(WindowSurface delegate) {
            this.delegate = delegate;
        }

        @Override public long surfaceId() { return delegate.surfaceId(); }
        @Override public long surfaceGeneration() { return delegate.surfaceGeneration(); }
        @Override public SurfaceLifecycleState lifecycleState() { return delegate.lifecycleState(); }
        @Override public SurfaceMetrics metrics() { return delegate.metrics(); }
        @Override public void setFramePacing(FramePacingConfig config) { delegate.setFramePacing(config); }
        @Override public void setEventListener(@Nullable SurfaceEventListener listener) {
            delegate.setEventListener(listener);
        }
        @Override public void requestWakeup() { delegate.requestWakeup(); }
        @Override public void setTitle(String title) { delegate.setTitle(title); }
        @Override public void setVisible(boolean visible) { delegate.setVisible(visible); }
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
            return delegate.createPopup(anchor, size);
        }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            if (type == CursorCapability.class) return type.cast(cap);
            return delegate.queryCapability(type);
        }
        @Override public void close() { delegate.close(); }
    }

    /// Entering gamepad modality hides the cursor; sub-threshold jitter stays hidden, >= 4dp restores it.
    @Test void cursorAutoHidesInGamepadModeAndRestoresOnMouseMove() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1)) {
            var window = new CursorTrackingWindow(
                    host.createWindow(new WindowDescriptor("Cursor", new Size(300, 200), false, false)));
            try (var session = new WindowHostSession(host, window,
                    new UIRuntime(), new CPUSurfacePresenter()::present,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
                session.mount(Button.of("Play"));
                assertTrue(session.hideCursorInGamepadMode());

                // Establish initial mouse coordinate at (50, 50).
                session.onPointerEvent(mouseMove(50f, 50f, time[0] += 1_000_000L));
                assertEquals(CursorShape.DEFAULT, window.cursor.get());

                // Gamepad input switches modality and hides cursor immediately.
                pads.connect(xboxPad(1L));
                pads.pressButton(1L, GamepadButton.DPAD_DOWN);
                pads.releaseButton(1L, GamepadButton.DPAD_DOWN);
                assertEquals(InputModality.GAMEPAD, session.inputModality());
                assertEquals(CursorShape.NONE, window.cursor.get());

                // Sub-threshold mouse movement (2dp) must keep cursor hidden.
                session.onPointerEvent(mouseMove(52f, 50f, time[0] += 1_000_000L));
                assertEquals(InputModality.GAMEPAD, session.inputModality());
                assertEquals(CursorShape.NONE, window.cursor.get());

                // Movement >= 4dp restores mouse modality and cursor shape.
                session.onPointerEvent(mouseMove(60f, 50f, time[0] += 1_000_000L));
                assertEquals(InputModality.MOUSE_KEYBOARD, session.inputModality());
                assertNotEquals(CursorShape.NONE, window.cursor.get());

                // Opting out prevents hiding even in gamepad mode.
                session.setHideCursorInGamepadMode(false);
                pads.pressButton(1L, GamepadButton.DPAD_DOWN);
                pads.releaseButton(1L, GamepadButton.DPAD_DOWN);
                assertEquals(InputModality.GAMEPAD, session.inputModality());
                assertNotEquals(CursorShape.NONE, window.cursor.get());
            }
        }
    }

    /// Additive merge collects ancestor hints while letting the innermost widget win on duplicate triggers.
    @Test void gamepadHintsMergeAlongFocusChainWithInnermostPrecedence() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(320, 200), 1f, org.glavo.oruto.base.color.Color.WHITE);
        var child = Button.of("Open");
        child.focusedValue(FocusedValues.GAMEPAD_HINTS, List.of(
                GamepadHint.of(UINavigationAction.CONFIRM, "Open Item")));
        var container = ColumnWidget.create().children(child);
        container.focusedValue(FocusedValues.GAMEPAD_HINTS, List.of(
                GamepadHint.of(UINavigationAction.CONFIRM, "Container Confirm"),
                GamepadHint.of(UINavigationAction.PAGE_PREV, "Prev Page"),
                GamepadHint.of(UINavigationAction.CANCEL, "Back")));
        ui.mount(container);
        ui.commitFrame(1_000_000L);

        assertTrue(ui.focusManager().requestFocus(new FocusTarget(child), FocusOrigin.GAMEPAD));
        var merged = ui.focusManager().focusedValues().get(FocusedValues.GAMEPAD_HINTS);
        assertNotNull(merged);
        assertEquals(List.of(
                GamepadHint.of(UINavigationAction.CONFIRM, "Open Item"),
                GamepadHint.of(UINavigationAction.PAGE_PREV, "Prev Page"),
                GamepadHint.of(UINavigationAction.CANCEL, "Back")), merged);

        ui.focusManager().clearFocus();
        assertNull(ui.focusManager().focusedValues().get(FocusedValues.GAMEPAD_HINTS));
    }
}
