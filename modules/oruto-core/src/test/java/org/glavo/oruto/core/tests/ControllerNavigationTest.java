package org.glavo.oruto.core.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Full routing from deterministic hardware through the real session.
@NotNullByDefault
class ControllerNavigationTest {
    /// Device changes, traversal, scrolling, activation and retirement.
    @Test void routing() {
        long[] time = {1};
        try (var host = new VirtualOutputHost(() -> time[0], 1)) {
            var pad = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var surface = host.createWindow(new WindowDescriptor("Test", new Size(200, 70), false, false));
            var ui = new UIRuntime();
            try (var session = new WindowHostSession(host, surface, ui, new CPUSurfacePresenter()::present,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var clicks = new AtomicInteger();
                var first = Button.of("First");
                var second = Button.of("Second", clicks::incrementAndGet);
                var third = Button.of("Third");
                var scroll = ScrollViewWidget.of(ColumnWidget.create().gap(8).children(first, second, third, Button.of("Fourth")));
                session.mount(scroll);
                pad.connect(new ControllerInfo(1, "PS5", 0, 0, "", ControllerKind.GAMEPAD, ControllerGlyphStyle.PLAYSTATION,
                        true, false, false, -1, false, "test"));
                pad.pressButton(1, GamepadButton.DPAD_DOWN);
                pad.releaseButton(1, GamepadButton.DPAD_DOWN);
                assertSame(first, ui.focusManager().currentFocus().widget());
                session.commit();
                pad.pressButton(1, GamepadButton.DPAD_DOWN);
                pad.releaseButton(1, GamepadButton.DPAD_DOWN);
                assertSame(second, ui.focusManager().currentFocus().widget());
                assertEquals(InputModality.GAMEPAD, session.inputModality());
                assertEquals(InputModality.GAMEPAD, scroll.environment().get(Environment.INPUT_MODALITY));
                assertEquals(ControllerGlyphStyle.PLAYSTATION, scroll.environment().get(Environment.CONTROLLER_GLYPH_STYLE));
                session.setControllerHapticsEnabled(true);
                pad.pressButton(1, GamepadButton.SOUTH);
                pad.releaseButton(1, GamepadButton.SOUTH);
                assertEquals(18, pad.lastRumble(1).durationMillis());
                session.setConfirmButtonPolicy(ConfirmButtonPolicy.EAST_CONFIRM);
                pad.pressButton(1, GamepadButton.SOUTH);
                pad.releaseButton(1, GamepadButton.SOUTH);
                pad.pressButton(1, GamepadButton.EAST);
                pad.releaseButton(1, GamepadButton.EAST);
                assertEquals(2, clicks.get());
                session.commit();
                pad.setAxis(1, GamepadAxis.LEFT_Y, 1);
                assertSame(third, ui.focusManager().currentFocus().widget());
                assertTrue(scroll.scrollY() > 0);
                time[0] += 350_000_000L;
                session.commit();
                host.drainPending();
                assertEquals("Fourth", ((Button) ui.focusManager().currentFocus().widget()).label());
                pad.setAxis(1, GamepadAxis.LEFT_Y, 0);
                scroll.scrollTo(0, 0);
                pad.setAxis(1, GamepadAxis.RIGHT_Y, 1);
                time[0] += 16_000_000;
                session.commit();
                host.drainPending();
                assertTrue(scroll.scrollY() > 0);
                pad.setAxis(1, GamepadAxis.RIGHT_Y, 0);
                session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 65, 0, null, 0, time[0], 0x04, "a", "A", false));
                assertEquals(InputModality.MOUSE_KEYBOARD, session.inputModality());
                pad.emitNavigationAction(1, UINavigationAction.MENU);
                assertEquals(InputModality.GAMEPAD, session.inputModality());
                session.onPointerEvent(new HostPointerEvent(0, HostPointerKind.MOUSE, HostPointerAction.MOVE,
                        12, 8, 0, 0, 0, 0, 0, time[0]));
                assertEquals(InputModality.MOUSE_KEYBOARD, session.inputModality());
                session.onPointerEvent(new HostPointerEvent(2, HostPointerKind.TOUCH, HostPointerAction.DOWN,
                        10, 4, 0, 0, 1, 1, 0, time[0]));
                assertEquals(InputModality.TOUCH, session.inputModality());
                pad.disconnect(1);
                assertEquals(0, ui.activeTickers());
            }
            assertFalse(pad.hasListener());
        }
    }

    /// Two windows share discovery while only the focused one handles movement.
    @Test void subscriptions() {
        try (var host = new VirtualOutputHost()) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var spec = new WindowDescriptor("Test", new Size(180, 120), true, true);
            try (var a = new WindowHostSession(host, host.createWindow(spec), new UIRuntime(),
                    new CPUSurfacePresenter()::present, new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                a.mount(Button.of("A"));
                a.onFocusChanged(false);
                try (var b = new WindowHostSession(host, host.createWindow(spec), new UIRuntime(),
                        new CPUSurfacePresenter()::present, new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                    var button = Button.of("B");
                    var route = new java.util.ArrayList<EventPhase>();
                    var root = ColumnWidget.create().children(button);
                    root.onNavigation(EventPhase.CAPTURING, cx -> route.add(cx.phase()));
                    button.onNavigation(cx -> route.add(cx.phase()));
                    root.onNavigation(cx -> { route.add(cx.phase()); cx.preventDefault(); });
                    b.mount(root);
                    assertTrue(b.runtime().focusManager().moveFocusNext());
                    pads.connect(new ControllerInfo(2, "Pad", 0, 0, "", ControllerKind.GAMEPAD, ControllerGlyphStyle.XBOX,
                            true, false, false, -1, false, "virtual"));
                    pads.emitNavigationAction(2, UINavigationAction.CONFIRM);
                    assertEquals(java.util.List.of(EventPhase.CAPTURING, EventPhase.AT_TARGET, EventPhase.BUBBLING), route);
                    assertEquals(InputModality.MOUSE_KEYBOARD, a.inputModality());
                    assertEquals(InputModality.GAMEPAD, b.inputModality());
                }
                assertTrue(pads.hasListener());
                a.onFocusChanged(true);
                pads.pressButton(2, GamepadButton.SOUTH);
                assertNotNull(a.runtime().focusManager().currentFocus());
            }
            assertFalse(pads.hasListener());
        }
    }
}
