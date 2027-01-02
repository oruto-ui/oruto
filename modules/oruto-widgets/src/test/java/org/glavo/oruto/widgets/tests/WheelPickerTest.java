package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.ScrollPhase;
import org.glavo.oruto.core.input.ScrollSource;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.semantics.ActionDispatchStatus;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.widgets.TimeFormat;
import org.glavo.oruto.widgets.TimePicker;
import org.glavo.oruto.widgets.TimePickerDisplayMode;
import org.glavo.oruto.widgets.TimePickerWidget;
import org.glavo.oruto.widgets.WheelFocusPolicy;
import org.glavo.oruto.widgets.WheelPicker;
import org.glavo.oruto.widgets.WheelPickerWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies {@link WheelPicker} / {@link WheelPickerWidget} drag/fling snapping, wrap-around,
/// row tap navigation, zero-allocation integer ranges, rotary detents, keyboard/gamepad stepping,
/// disabled blocking, semantics, label caching, reduced motion, and {@link TimePickerDisplayMode#WHEEL}.
@NotNullByDefault
final class WheelPickerTest {
    /// Creates an animated test environment with in-memory fonts.
    private static Environment animatedEnv(Density density) {
        Theme base = DefaultWidgetSkins.apply(Themes.light()).withDensity(density);
        return base.environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH);
    }

    /// Creates a reduced-motion test environment.
    private static Environment reducedEnv() {
        Theme base = DefaultWidgetSkins.apply(Themes.light());
        return base.environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.REDUCED_MOTION, true);
    }

    /// Advances the virtual clock until all active tickers settle (bounded to ~1s).
    private static void settle(HeadlessTestPlatform h) {
        var rt = h.runtime();
        for (int i = 0; i < 64; i++) {
            h.advanceTime(Duration.ofMillis(16));
            h.commit();
            if (rt.activeTickers() == 0 && !rt.hasPendingWork()) {
                return;
            }
        }
        assertEquals(0, rt.activeTickers(), "Expected wheel picker spring ticker to settle idle");
    }

    /// Sends a pointer event against the current hit-test snapshot.
    private static void send(HeadlessTestPlatform h, PointerEvent event) {
        h.runtime().inputDispatcher().dispatch(event);
        h.commit();
    }

    /// Constructs a drag event on pointer 1.
    private static PointerEvent dragEvent(HeadlessTestPlatform h, PointerAction action, float x, float y, long t) {
        var hits = h.runtime().lastHitTestSnapshot();
        long gen = hits == null ? 1L : hits.surfaceGeneration();
        long ver = hits == null ? 0L : hits.commitVersion();
        return new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, action,
                x, y, action == PointerAction.UP ? 0f : 1f, 0f, 0f, false,
                action == PointerAction.MOVE ? 0 : 1,
                action == PointerAction.UP ? 0 : 1,
                0, t, gen, ver);
    }

    /// Verifies density-aware row height, declarative factories, and zero-list integer range mode.
    @Test
    void factoriesDensityAndLargeZeroAllocationRange() {
        var value = Signal.ofInt(50_000);
        var last = new AtomicInteger(-1);
        var wheel = WheelPickerWidget.range(0, 100_000, value, v -> {
            last.set(v);
            value.set(v);
        }).visibleCount(5).wrapAround(false);

        assertEquals(100_001, wheel.itemCount());
        assertEquals(50_000, wheel.selectedIndex());
        assertEquals("50000", wheel.valueText());
        assertEquals("0", wheel.labelAt(0));
        assertEquals("100000", wheel.labelAt(100_000));

        // Invalid parameters are rejected eagerly.
        assertThrows(IllegalArgumentException.class, () -> wheel.visibleCount(4));
        assertThrows(IllegalArgumentException.class, () -> wheel.visibleCount(1));
        assertThrows(IllegalArgumentException.class, () -> WheelPickerWidget.of(List.of(), Object::toString, 0));
        assertThrows(IllegalArgumentException.class,
                () -> WheelPickerWidget.range(10, 5, Signal.ofInt(5), _ -> {}));

        try (var h = HeadlessTestPlatform.create(new Size(240, 260), 1f, Color.WHITE)) {
            h.mount(wheel, animatedEnv(Density.TOUCH));
            h.commit();
            assertEquals(WheelPickerWidget.DEFAULT_ITEM_HEIGHT_TOUCH, wheel.effectiveItemHeight(), 0.01f);
            assertEquals(0, h.runtime().activeTickers());
            h.renderFrame();
            assertTrue(wheel.labelCacheSize() > 0 && wheel.labelCacheSize() <= 64);

            wheel.step(3);
            assertEquals(50_003, last.get());
            assertEquals(50_003, value.peek());
        }

        // Declarative range factory builds a working WheelPickerWidget.
        var spec = WheelPicker.range(0, 10, Signal.ofInt(2), _ -> {}).visibleCount(3);
        assertInstanceOf(WheelPickerWidget.class, spec.materialize());
    }

    /// Verifies drag fling snaps to nearest integer index, fires onSelect once, and settles with zero tickers.
    @Test
    void dragFlingSnapsAndFiresOnSelectOnce() {
        var items = List.of("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun");
        var events = new ArrayList<Integer>();
        var wheel = WheelPickerWidget.of(items, s -> s, 1).itemHeight(36f).visibleCount(5);
        wheel.onSelect(events::add);

        try (var h = HeadlessTestPlatform.create(new Size(200, 200), 1f, Color.WHITE)) {
            h.mount(wheel, animatedEnv(Density.COMFORTABLE));
            h.commit();
            assertEquals(WheelPickerWidget.DEFAULT_ITEM_HEIGHT_COMFORTABLE, wheel.effectiveItemHeight(), 0.01f);

            // Drag upward by ~2 rows (72dp) quickly to trigger ballistic advance and spring snap.
            float cx = 100f;
            float cy = 90f;
            long t = 1_000_000_000L;
            send(h, dragEvent(h, PointerAction.DOWN, cx, cy, t));
            for (int i = 1; i <= 4; i++) {
                t += 16_000_000L;
                send(h, dragEvent(h, PointerAction.MOVE, cx, cy - i * 18f, t));
            }
            assertTrue(wheel.virtualOffset() > 1f, "Expected virtualOffset to track drag continuously");
            t += 16_000_000L;
            send(h, dragEvent(h, PointerAction.UP, cx, cy - 72f, t));
            assertTrue(h.runtime().activeTickers() > 0, "Expected spring settle ticker after drag release");

            settle(h);
            assertEquals(0, h.runtime().activeTickers());
            assertEquals(1, events.size(), "onSelect should fire once per committed drag change: " + events);
            assertTrue(wheel.selectedIndex() > 1, "Expected drag upward to advance index");
            assertEquals((float) wheel.selectedIndex(), wheel.virtualOffset(), 0.001f);
        }
    }

    /// Verifies circular wrap-around across index 0 <-> N-1, click-on-off-center row, and reduced motion.
    @Test
    void wrapAroundRowClickAndReducedMotion() {
        var items = List.of("A", "B", "C", "D", "E");
        var wheel = WheelPickerWidget.of(items, s -> s, 0)
                .itemHeight(36f)
                .visibleCount(5)
                .wrapAround(true);

        try (var h = HeadlessTestPlatform.create(new Size(160, 200), 1f, Color.WHITE)) {
            h.mount(wheel, reducedEnv());
            h.commit();
            assertEquals(0, h.runtime().activeTickers());

            // Stepping backward from 0 wraps seamlessly to N-1.
            wheel.step(-1);
            assertEquals(4, wheel.selectedIndex());
            assertEquals(4f, wheel.virtualOffset(), 0.001f);
            assertEquals(0, h.runtime().activeTickers(), "Reduced motion must snap with zero tickers");

            // Stepping forward from N-1 wraps seamlessly to 0.
            wheel.step(1);
            assertEquals(0, wheel.selectedIndex());
            assertEquals(0f, wheel.virtualOffset(), 0.001f);

            // Clicking two rows below center animates/jumps to index 2.
            var geom = wheel.layoutGeometry();
            assertNotNull(geom);
            float cx = geom.logicalBounds().centerX();
            float targetY = geom.logicalBounds().centerY() + 2 * 36f;
            send(h, dragEvent(h, PointerAction.DOWN, cx, targetY, 100L));
            send(h, dragEvent(h, PointerAction.UP, cx, targetY, 200L));
            assertEquals(2, wheel.selectedIndex());
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    /// Verifies keyboard, mouse wheel focus policy, gamepad, rotary delta, disabled blocking, and semantics.
    @Test
    void keyboardRotaryWheelSemanticsAndDisabled() {
        var items = List.of("Zero", "One", "Two", "Three", "Four", "Five");
        var wheel = WheelPickerWidget.of(items, s -> s, 1)
                .itemHeight(36f)
                .visibleCount(5)
                .wheelFocusPolicy(WheelFocusPolicy.STRONG_FOCUS);

        try (var h = HeadlessTestPlatform.create(new Size(160, 200), 1f, Color.WHITE)) {
            h.mount(wheel, reducedEnv());
            h.commit();

            // Semantics expose range values and valueText.
            var sem = h.findAll(n -> n.role() == SemanticRole.SLIDER).getFirst();
            assertEquals(0.0, sem.valueMin());
            assertEquals(5.0, sem.valueMax());
            assertEquals(1.0, sem.valueNow());
            assertEquals("One", wheel.valueText());
            assertEquals(ActionDispatchStatus.EXECUTED, h.performAction(sem, SemanticAction.INCREMENT));
            assertEquals(2, wheel.selectedIndex());
            assertEquals(ActionDispatchStatus.EXECUTED, h.performAction(sem, SemanticAction.DECREMENT));
            assertEquals(1, wheel.selectedIndex());

            // Unfocused wheel scroll is ignored under STRONG_FOCUS.
            var hits = h.runtime().lastHitTestSnapshot();
            long gen = hits == null ? 1L : hits.surfaceGeneration();
            long ver = hits == null ? 0L : hits.commitVersion();
            send(h, new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.SCROLL,
                    80f, 90f, 0f, 0f, 1f, ScrollSource.WHEEL, ScrollPhase.NONE, false, false,
                    0, 0, 0, 1000L, gen, ver, 0L, 0L, 1f, 0f));
            assertEquals(1, wheel.selectedIndex());

            // Focusing enables wheel, keyboard, gamepad, and rotary detents.
            h.runtime().focusManager().requestFocus(new FocusTarget(wheel), true);
            h.commit();
            send(h, new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.SCROLL,
                    80f, 90f, 0f, 0f, 1f, ScrollSource.WHEEL, ScrollPhase.NONE, false, false,
                    0, 0, 0, 2000L, gen, ver, 0L, 0L, 1f, 0f));
            assertEquals(2, wheel.selectedIndex());

            h.pressKey(PhysicalKey.DOWN, 0, null);
            assertEquals(3, wheel.selectedIndex());
            h.pressKey(PhysicalKey.UP, 0, null);
            assertEquals(2, wheel.selectedIndex());
            h.pressKey(PhysicalKey.END, 0, null);
            assertEquals(5, wheel.selectedIndex());
            h.pressKey(PhysicalKey.HOME, 0, null);
            assertEquals(0, wheel.selectedIndex());
            h.pressKey(PhysicalKey.PAGE_DOWN, 0, null);
            assertEquals(5, wheel.selectedIndex());
            h.pressKey(PhysicalKey.PAGE_UP, 0, null);
            assertEquals(0, wheel.selectedIndex());

            // Gamepad navigation steps cleanly.
            h.runtime().inputDispatcher().dispatch(new UINavigationEvent(UINavigationAction.DOWN, false, 1L, 3000L));
            assertEquals(1, wheel.selectedIndex());
            h.runtime().inputDispatcher().dispatch(new UINavigationEvent(UINavigationAction.UP, false, 1L, 4000L));
            assertEquals(0, wheel.selectedIndex());

            // Fractional rotary detents preview without premature commit, then commit on whole detent.
            assertTrue(wheel.handleRotaryDelta(null, 0.5f));
            assertEquals(0, wheel.selectedIndex());
            assertEquals(0.5f, wheel.virtualOffset(), 0.001f);
            assertTrue(wheel.handleRotaryDelta(null, 0.6f));
            assertEquals(1, wheel.selectedIndex());

            // Disabled blocks all interaction paths.
            wheel.disabled(true);
            h.commit();
            wheel.step(2);
            assertEquals(1, wheel.selectedIndex());
            assertFalse(wheel.supportsEditMode(null));
            assertFalse(wheel.handleEditStep(null, 1));
            assertFalse(wheel.handleRotaryDelta(null, 2f));
            assertNotEquals(ActionDispatchStatus.EXECUTED, h.performAction(sem, SemanticAction.INCREMENT));
        }
    }

    /// Verifies {@link TimePickerDisplayMode#WHEEL} composes {@link WheelPickerWidget} range columns cleanly.
    @Test
    void timePickerWheelDisplayModeComposesWheelPickers() {
        var time = Signal.of(LocalTime.of(9, 30));
        var tp = TimePicker.controlled(time, time::set)
                .format(TimeFormat.HOUR_24)
                .minuteStep(15)
                .inline(true)
                .displayMode(TimePickerDisplayMode.WHEEL)
                .materialize();
        try (var h = HeadlessTestPlatform.create(new Size(320, 200), 1f, Color.WHITE)) {
            h.mount(tp, reducedEnv());
            h.commit();
            var tpWidget = assertInstanceOf(TimePickerWidget.class, tp);
            assertEquals(TimePickerDisplayMode.WHEEL, tpWidget.displayMode());
            var wheels = h.findAll(n -> n.role() == SemanticRole.SLIDER);
            assertEquals(2, wheels.size());
            assertEquals(ActionDispatchStatus.EXECUTED, h.performAction(wheels.getFirst(), SemanticAction.INCREMENT));
            assertEquals(LocalTime.of(10, 30), time.peek());
            assertEquals(ActionDispatchStatus.EXECUTED, h.performAction(wheels.get(1), SemanticAction.INCREMENT));
            assertEquals(LocalTime.of(10, 45), time.peek());
        }
    }

    /// Verifies rapid repeated {@code step(1)} calls while animating under {@code wrapAround(true)}
    /// stay locked to exact integer targets and settle at the expected index with zero tickers.
    @Test
    void rapidRepeatedStepsUnderWrapAroundSettleAtExactIntegerTarget() {
        var items = List.of("A", "B", "C", "D", "E");
        var wheel = WheelPickerWidget.of(items, s -> s, 3)
                .itemHeight(36f)
                .visibleCount(5)
                .wrapAround(true);

        try (var h = HeadlessTestPlatform.create(new Size(160, 200), 1f, Color.WHITE)) {
            h.mount(wheel, animatedEnv(Density.COMFORTABLE));
            h.commit();

            wheel.step(1); // -> 4 (target 4.0)
            h.advanceTime(Duration.ofMillis(16));
            h.commit();
            assertTrue(wheel.isSettling(), "Expected spring to be mid-flight");

            wheel.step(1); // -> 0 (target 5.0)
            h.advanceTime(Duration.ofMillis(16));
            h.commit();

            wheel.step(1); // -> 1 (target 6.0)
            settle(h);
            assertEquals(1, wheel.selectedIndex());
            assertEquals(1f, wheel.virtualOffset(), 0.001f);
            assertEquals(0, h.runtime().activeTickers());
        }
    }
}
