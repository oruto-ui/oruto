package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.DeviceMatcher;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.NavigationBinding;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualControllerCapability;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.input.NavigationActionPhase;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.controller.ConfirmButtonPolicy;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Verifies Slice 126A gamepad state tracking, raw focus-chain events, D-pad repeat, triggers,
/// anti-drift deadzones, synthetic release on focus loss/disconnect, sticky slots, and AUTO_BY_GLYPH.
@NotNullByDefault
final class GamepadRouterAndRawEventsTest {
    private static final NavigationGroupId P1_GROUP = NavigationGroupId.of("p1");
    private static final NavigationGroupId P2_GROUP = NavigationGroupId.of("p2");

    private static ControllerInfo pad(long id, ControllerGlyphStyle style) {
        return new ControllerInfo(id, "Pad " + id, 0x045e, 0x028e, "pad-" + id,
                ControllerKind.GAMEPAD, style, true, false, false, -1, false, "test");
    }

    /// Minimal editable widget for disconnect edit-mode cleanup tests.
    @NotNullByDefault
    private static final class EditableWidget extends Widget implements FocusEditable {
        EditableWidget() { focusable(true); }
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            return LayoutMetrics.of(60f, 30f);
        }
        @Override public boolean handleEditStep(@Nullable PartId part, int delta) { return true; }
    }

    @Test
    void dpadHoldRepeatAndStopOnRelease() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("DPad", new Size(200, 200), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var b0 = Button.of("0");
            var b1 = Button.of("1");
            var b2 = Button.of("2");
            var b3 = Button.of("3");
            session.mount(ColumnWidget.create().gap(4).children(b0, b1, b2, b3));
            pads.connect(pad(1L, ControllerGlyphStyle.XBOX));

            pads.pressButton(1L, GamepadButton.DPAD_DOWN);
            assertSame(b0, session.runtime().focusManager().currentFocus().widget());
            assertEquals(1, session.runtime().activeTickers());

            time[0] += 350_000_000L;
            session.commit();
            host.drainPending();
            assertSame(b1, session.runtime().focusManager().currentFocus().widget());

            time[0] += 90_000_000L;
            session.commit();
            host.drainPending();
            assertSame(b2, session.runtime().focusManager().currentFocus().widget());

            // Holding left stick in same direction simultaneously must not double-step on the next interval.
            pads.setAxis(1L, GamepadAxis.LEFT_Y, 1f);
            time[0] += 90_000_000L;
            session.commit();
            host.drainPending();
            assertSame(b3, session.runtime().focusManager().currentFocus().widget());

            pads.releaseButton(1L, GamepadButton.DPAD_DOWN);
            pads.setAxis(1L, GamepadAxis.LEFT_Y, 0f);
            assertEquals(0, session.runtime().activeTickers());
        }
    }

    @Test
    void rawEventsPreemptDefaultNavigationAndSynthesizeReleaseOnBlurAndDisconnect() {
        long[] time = {10_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Raw", new Size(200, 120), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var rawButtons = new ArrayList<String>();
            var rawAxes = new ArrayList<String>();
            var observerEvents = new ArrayList<String>();
            var widget = new EditableWidget();
            widget.onGamepadButton(ctx -> {
                rawButtons.add(ctx.event().button() + ":" + ctx.event().pressed());
                if (ctx.event().button() == GamepadButton.DPAD_RIGHT) ctx.preventDefault();
            });
            widget.onGamepadAxis(ctx -> {
                rawAxes.add(ctx.event().axis() + ":" + ctx.event().value());
                if (ctx.event().axis() == GamepadAxis.LEFT_X) ctx.preventDefault();
            });
            var sibling = Button.of("Sibling");
            session.mount(FlexWidget.create(FlexDirection.INLINE).gap(8).children(widget, sibling));
            session.runtime().focusManager().requestFocus(new FocusTarget(widget), FocusOrigin.GAMEPAD);
            session.setControllerListener(new ControllerListener() {
                @Override public void onButtonChanged(long id, GamepadButton b, boolean p, long ts) {
                    observerEvents.add("B:" + b + ":" + p);
                }
                @Override public void onAxisChanged(long id, GamepadAxis a, float v, long ts) {
                    observerEvents.add("A:" + a + ":" + v);
                }
            });
            pads.connect(pad(1L, ControllerGlyphStyle.XBOX));

            pads.pressButton(1L, GamepadButton.DPAD_RIGHT);
            assertSame(widget, session.runtime().focusManager().currentFocus().widget(),
                    "preventDefault() on raw GamepadButtonEvent must suppress directional focus move");
            pads.setAxis(1L, GamepadAxis.LEFT_X, 0.8f);
            assertSame(widget, session.runtime().focusManager().currentFocus().widget(),
                    "preventDefault() on raw GamepadAxisEvent must suppress stick focus move");
            assertTrue(session.gamepadState(1L).isPressed(GamepadButton.DPAD_RIGHT));
            assertEquals(0.8f, session.gamepadState(1L).leftX(), 1e-4f);

            // Window blur synthesizes button-up and axis-zero.
            session.onFocusChanged(false);
            host.drainPending();
            assertTrue(rawButtons.contains("DPAD_RIGHT:false"));
            assertTrue(rawAxes.contains("LEFT_X:0.0"));
            assertTrue(observerEvents.contains("B:DPAD_RIGHT:false"));
            assertTrue(observerEvents.contains("A:LEFT_X:0.0"));

            // Re-focus, enter edit mode via gamepad CONFIRM, hold a button, then disconnect -> exits edit mode & releases.
            session.onFocusChanged(true);
            host.drainPending();
            pads.pressButton(1L, GamepadButton.SOUTH);
            pads.releaseButton(1L, GamepadButton.SOUTH);
            pads.pressButton(1L, GamepadButton.WEST);
            assertTrue(session.runtime().focusManager().isEditing());
            pads.disconnect(1L);
            assertFalse(session.runtime().focusManager().isEditing(),
                    "Disconnect must exit active primary edit mode");
            assertTrue(observerEvents.contains("B:WEST:false"));
        }
    }

    @Test
    void stickyPlayerSlotsPreventPeerHijackOnP1Disconnect() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Slots", new Size(300, 120), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var p1Hits = new AtomicInteger();
            var p2Hits = new AtomicInteger();
            var p1 = BoxWidget.create().fixedSize(80f, 40f).focusable(true).navigationGroup(P1_GROUP)
                    .onNavigation(ctx -> { if (ctx.event().action() == UINavigationAction.CONFIRM && ctx.event().isPressedOrRepeat()) p1Hits.incrementAndGet(); });
            var p2 = BoxWidget.create().fixedSize(80f, 40f).focusable(true).navigationGroup(P2_GROUP)
                    .onNavigation(ctx -> { if (ctx.event().action() == UINavigationAction.CONFIRM && ctx.event().isPressedOrRepeat()) p2Hits.incrementAndGet(); });
            session.mount(FlexWidget.create(FlexDirection.INLINE).gap(16).children(p1, p2));
            session.navigationBindings().bind(NavigationBinding.primary(DeviceMatcher.byKindAndSlot(ControllerKind.GAMEPAD, 0), P1_GROUP));
            session.navigationBindings().bind(NavigationBinding.primary(DeviceMatcher.byKindAndSlot(ControllerKind.GAMEPAD, 1), P2_GROUP));

            pads.connect(pad(10L, ControllerGlyphStyle.XBOX));
            pads.connect(pad(20L, ControllerGlyphStyle.XBOX));
            var fm = session.runtime().focusManager();
            assertTrue(fm.requestGroupFocus(P1_GROUP, new FocusTarget(p1), FocusOrigin.GAMEPAD));
            assertTrue(fm.requestGroupFocus(P2_GROUP, new FocusTarget(p2), FocusOrigin.GAMEPAD));

            // Disconnect P1 -> P2 must stay in slot 1 (P2_GROUP), never hijacking P1_GROUP.
            pads.disconnect(10L);
            pads.pressButton(20L, GamepadButton.SOUTH);
            assertEquals(0, p1Hits.get(), "P2 must not hijack P1's group after P1 disconnects");
            assertEquals(1, p2Hits.get(), "P2 must stay bound to slot 1");

            // A new controller reclaims the vacant slot 0 (P1_GROUP).
            pads.connect(pad(30L, ControllerGlyphStyle.XBOX));
            assertTrue(fm.requestGroupFocus(P1_GROUP, new FocusTarget(p1), FocusOrigin.GAMEPAD));
            pads.pressButton(30L, GamepadButton.SOUTH);
            assertEquals(1, p1Hits.get(), "Newly connected controller must reclaim vacant slot 0");
        }
    }

    @Test
    void triggersEmitHysteresisNavAndDriftBelowDeadzoneStaysIdle() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Triggers", new Size(200, 120), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var phases = new ArrayList<String>();
            var box = BoxWidget.create().fixedSize(80f, 40f).focusable(true).onNavigation(ctx -> {
                phases.add(ctx.event().action() + ":" + ctx.event().phase());
            });
            session.mount(box);
            session.runtime().focusManager().requestFocus(new FocusTarget(box), FocusOrigin.KEYBOARD);
            pads.connect(pad(1L, ControllerGlyphStyle.NINTENDO));

            // Micro-drift below modalityWakeDeadzone (0.35) must not switch modality or activate tickers.
            pads.setAxis(1L, GamepadAxis.LEFT_X, 0.16f);
            pads.setAxis(1L, GamepadAxis.RIGHT_Y, 0.18f);
            assertEquals(InputModality.MOUSE_KEYBOARD, session.inputModality());
            assertEquals(0, session.runtime().activeTickers());

            // Nintendo under default AUTO_BY_GLYPH resolves EAST as CONFIRM.
            assertEquals(ConfirmButtonPolicy.AUTO_BY_GLYPH, box.environment().get(Environment.CONFIRM_BUTTON_POLICY));
            pads.pressButton(1L, GamepadButton.EAST);
            assertEquals(InputModality.GAMEPAD, session.inputModality());
            assertTrue(phases.contains("CONFIRM:" + NavigationActionPhase.PRESSED));

            // Analog RIGHT_TRIGGER crosses press (0.50), holds above release (0.30), then releases.
            pads.setAxis(1L, GamepadAxis.RIGHT_TRIGGER, 0.65f);
            pads.setAxis(1L, GamepadAxis.RIGHT_TRIGGER, 0.40f);
            pads.setAxis(1L, GamepadAxis.RIGHT_TRIGGER, 0.70f);
            pads.setAxis(1L, GamepadAxis.RIGHT_TRIGGER, 0.20f);
            assertEquals(1, phases.stream().filter(s -> s.equals("PAGE_NEXT:PRESSED")).count());
            assertEquals(1, phases.stream().filter(s -> s.equals("PAGE_NEXT:RELEASED")).count());
        }
    }
}
