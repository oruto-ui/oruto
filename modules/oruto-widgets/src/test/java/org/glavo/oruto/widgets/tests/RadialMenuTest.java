package org.glavo.oruto.widgets.tests;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.GamepadAxisEvent;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadState;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.widgets.RadialMenu;
import org.glavo.oruto.widgets.RadialMenuController;
import org.glavo.oruto.widgets.RadialMenuItem;
import org.glavo.oruto.widgets.RadialMenuTriggerMode;
import org.glavo.oruto.widgets.RadialMenuWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link RadialMenu} sector mapping, dead-zone cancellation, infinite-ray flick mode,
/// submenu drill-down and back navigation, viewport clamping, gamepad/keyboard routing,
/// disabled item skipping, and zero idle tickers.
@NotNullByDefault
final class RadialMenuTest {
    /// Dispatches a single key-down event to {@code ui}.
    private static void pressKey(UIRuntime ui, PhysicalKey key) {
        ui.inputDispatcher().dispatchConsumed(
                new KeyEvent(KeyAction.DOWN, key, null, null, false, null, 0, 10L));
    }

    /// Dispatches a semantic controller navigation action.
    private static void nav(UIRuntime ui, UINavigationAction action) {
        ui.inputDispatcher().dispatch(new UINavigationEvent(action, false, 1L, 10L));
    }

    /// Advances frames until {@code ui} has zero active tickers or {@code maxFrames} is reached.
    private static void settleFrames(UIRuntime ui, int maxFrames) {
        long t = 16_000_000L;
        for (int i = 0; i < maxFrames && ui.activeTickers() > 0; i++) {
            t += 16_666_667L;
            ui.commitFrame(t);
        }
    }

    /// Verifies 4-way and 8-way sector angle mapping with North (-90 deg) index 0.
    @Test void fourWayAndEightWaySectorAngleMapping() {
        var controller = new RadialMenuController();
        var four = RadialMenuWidget.of(controller, List.of(
                RadialMenuItem.of("n", "North", null),
                RadialMenuItem.of("e", "East", null),
                RadialMenuItem.of("s", "South", null),
                RadialMenuItem.of("w", "West", null)));
        assertEquals(0, four.sectorIndexForVector(0f, -1f));
        assertEquals(1, four.sectorIndexForVector(1f, 0f));
        assertEquals(2, four.sectorIndexForVector(0f, 1f));
        assertEquals(3, four.sectorIndexForVector(-1f, 0f));

        // Annular hit shapes exclude center dead zone and outside radius.
        var northMask = four.sectorHitShape(0, 200f, 200f);
        assertFalse(northMask.contains(200f, 200f, 400f, 400f));
        assertTrue(northMask.contains(200f, 130f, 400f, 400f));
        assertFalse(northMask.contains(200f, 50f, 400f, 400f));

        var eight = RadialMenuWidget.of(controller, List.of(
                RadialMenuItem.of("n", "N", null),
                RadialMenuItem.of("ne", "NE", null),
                RadialMenuItem.of("e", "E", null),
                RadialMenuItem.of("se", "SE", null),
                RadialMenuItem.of("s", "S", null),
                RadialMenuItem.of("sw", "SW", null),
                RadialMenuItem.of("w", "W", null),
                RadialMenuItem.of("nw", "NW", null)));
        assertEquals(0, eight.sectorIndexForVector(0f, -1f));
        assertEquals(1, eight.sectorIndexForVector(1f, -1f));
        assertEquals(2, eight.sectorIndexForVector(1f, 0f));
        assertEquals(3, eight.sectorIndexForVector(1f, 1f));
        assertEquals(4, eight.sectorIndexForVector(0f, 1f));
        assertEquals(5, eight.sectorIndexForVector(-1f, 1f));
        assertEquals(6, eight.sectorIndexForVector(-1f, 0f));
        assertEquals(7, eight.sectorIndexForVector(-1f, -1f));
    }

    /// Verifies dead-zone cancellation and infinite-ray selection past outerRadius in HOLD_RELEASE mode.
    @Test void deadZoneCancellationAndInfiniteRayHoldRelease() {
        List<String> selected = new ArrayList<>();
        var controller = new RadialMenuController();
        var menu = RadialMenuWidget.of(controller, List.of(
                RadialMenuItem.of("n", "North", () -> selected.add("n")),
                RadialMenuItem.of("e", "East", () -> selected.add("e")),
                RadialMenuItem.of("s", "South", () -> selected.add("s")),
                RadialMenuItem.of("w", "West", () -> selected.add("w"))));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(600, 600), 1f, Color.WHITE);
            ui.mount(menu, Environment.empty().with(Environment.REDUCED_MOTION, true));
            ui.commitFrame(0L);

            // Flick far past outerRadius (108dp) to the East.
            controller.openAt(300f, 300f, RadialMenuTriggerMode.HOLD_RELEASE);
            ui.commitFrame(16_000_000L);
            assertEquals("e", menu.updateHoverForPointer(580f, 300f));
            assertEquals("e", controller.hoveredItemIdSignal().peek());
            assertTrue(controller.releaseTrigger());
            assertFalse(controller.isOpen());
            assertEquals(List.of("e"), selected);

            // Returning inside innerRadius cancels cleanly on release.
            controller.openAt(300f, 300f, RadialMenuTriggerMode.HOLD_RELEASE);
            ui.commitFrame(32_000_000L);
            assertEquals("w", menu.updateHoverForPointer(50f, 300f));
            assertNull(menu.updateHoverForPointer(305f, 300f));
            assertFalse(controller.releaseTrigger());
            assertFalse(controller.isOpen());
            assertEquals(List.of("e"), selected);
        }
    }

    /// Verifies submenu drill-down, center back return via Escape/CANCEL, and viewport-edge clamping.
    @Test void submenuDrillDownBackAndViewportClamping() {
        List<String> selected = new ArrayList<>();
        var controller = new RadialMenuController();
        var menu = RadialMenuWidget.of(controller, List.of(
                RadialMenuItem.submenu("sub", "Transform", null, List.of(
                        RadialMenuItem.of("move", "Move", () -> selected.add("move")),
                        RadialMenuItem.of("scale", "Scale", () -> selected.add("scale")))),
                RadialMenuItem.of("done", "Done", () -> selected.add("done"))))
                .outerRadius(100f)
                .viewportMargin(12f);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(500, 400), 1f, Color.WHITE);
            ui.mount(menu, Environment.empty().with(Environment.REDUCED_MOTION, true));
            ui.commitFrame(0L);

            // Clamp anchor near top-left corner inside [112, 500-112] x [112, 400-112].
            Point clamped = menu.clampedCenter(10f, 5f, 500f, 400f);
            assertEquals(112f, clamped.x(), 1e-4f);
            assertEquals(112f, clamped.y(), 1e-4f);
            Point clampedMax = menu.clampedCenter(495f, 398f, 500f, 400f);
            assertEquals(388f, clampedMax.x(), 1e-4f);
            assertEquals(288f, clampedMax.y(), 1e-4f);

            controller.openCentered(RadialMenuTriggerMode.CLICK);
            ui.commitFrame(16_000_000L);
            assertFalse(menu.isInSubmenu());

            // Key '1' drills into Transform submenu.
            pressKey(ui, PhysicalKey.DIGIT_1);
            assertTrue(menu.isInSubmenu());
            assertTrue(menu.isOpen());

            // Escape pops submenu back to parent ring without closing.
            pressKey(ui, PhysicalKey.ESCAPE);
            assertFalse(menu.isInSubmenu());
            assertTrue(menu.isOpen());

            // Drill in again and activate '2' (Scale).
            pressKey(ui, PhysicalKey.DIGIT_1);
            pressKey(ui, PhysicalKey.DIGIT_2);
            assertFalse(menu.isOpen());
            assertEquals(List.of("scale"), selected);
        }
    }

    /// Verifies keyboard arrow stepping skips disabled items and gamepad stick + CONFIRM/CANCEL work.
    @Test void keyboardAndGamepadNavigationSkipDisabledItems() {
        List<String> selected = new ArrayList<>();
        var controller = new RadialMenuController();
        var menu = RadialMenuWidget.of(controller, List.of(
                RadialMenuItem.of("a", "A", () -> selected.add("a")),
                RadialMenuItem.disabled("b", "B", null),
                RadialMenuItem.of("c", "C", () -> selected.add("c")),
                RadialMenuItem.of("d", "D", () -> selected.add("d"))));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(600, 600), 1f, Color.WHITE);
            ui.mount(menu, Environment.empty().with(Environment.REDUCED_MOTION, true));
            ui.commitFrame(0L);

            controller.openCentered(RadialMenuTriggerMode.CLICK);
            ui.commitFrame(16_000_000L);
            // Flush scheduleAfterCommit focus request.
            ui.commitFrame(17_000_000L);

            // Arrow right steps 0 ("a") -> skips disabled 1 ("b") -> 2 ("c").
            pressKey(ui, PhysicalKey.RIGHT);
            assertEquals("a", menu.hoveredItemId());
            pressKey(ui, PhysicalKey.RIGHT);
            assertEquals("c", menu.hoveredItemId());
            pressKey(ui, PhysicalKey.LEFT);
            assertEquals("a", menu.hoveredItemId());

            // Analog stick right aims at disabled sector "b" -> deselected.
            var stickRight = GamepadState.neutral(1L, 20L).withAxis(GamepadAxis.LEFT_X, 1f, 20L);
            ui.inputDispatcher().dispatch(new GamepadAxisEvent(1L, GamepadAxis.LEFT_X, 1f, 1f, stickRight, 20L));
            assertNull(menu.hoveredItemId());

            // Analog stick down aims at enabled sector "c", then CONFIRM activates it.
            var stickDown = GamepadState.neutral(1L, 21L).withAxis(GamepadAxis.LEFT_Y, 1f, 21L);
            ui.inputDispatcher().dispatch(new GamepadAxisEvent(1L, GamepadAxis.LEFT_Y, 1f, 1f, stickDown, 21L));
            assertEquals("c", menu.hoveredItemId());
            nav(ui, UINavigationAction.CONFIRM);
            assertFalse(menu.isOpen());
            assertEquals(List.of("c"), selected);

            // CANCEL closes open menu.
            controller.openCentered(RadialMenuTriggerMode.CLICK);
            ui.commitFrame(32_000_000L);
            ui.commitFrame(33_000_000L);
            nav(ui, UINavigationAction.CANCEL);
            assertFalse(menu.isOpen());
        }
    }

    /// Verifies zero active tickers when closed, under reduced motion, and once open spring settles.
    @Test void zeroActiveTickersWhenClosedReducedOrSettled() {
        var controller = new RadialMenuController();
        var items = List.of(
                RadialMenuItem.of("one", "One", null),
                RadialMenuItem.of("two", "Two", null));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(480, 480), 1f, Color.WHITE);
            var menu = RadialMenu.of(controller, items)
                    .innerRadius(24f)
                    .outerRadius(96f)
                    .startAngleDegrees(-90f)
                    .sectorGapDegrees(4f)
                    .showDirectionArrow(false);
            ui.mount(menu, Environment.empty().with(Environment.ANIMATIONS_ENABLED, true));
            ui.commitFrame(0L);
            assertEquals(0, ui.activeTickers());

            // Open with animations enabled -> spring settles to zero active tickers.
            controller.openCentered();
            ui.commitFrame(16_000_000L);
            settleFrames(ui, 180);
            assertEquals(0, ui.activeTickers());

            // Close -> zero active tickers.
            controller.close();
            ui.commitFrame(100_000_000L);
            assertEquals(0, ui.activeTickers());
        }

        // Under reduced motion, opening never activates a ticker.
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(480, 480), 1f, Color.WHITE);
            var menu = RadialMenuWidget.of(controller, items);
            ui.mount(menu, Environment.empty().with(Environment.REDUCED_MOTION, true));
            ui.commitFrame(0L);
            controller.openCentered();
            ui.commitFrame(16_000_000L);
            assertEquals(0, ui.activeTickers());
            assertEquals(1f, menu.entranceProgress(), 1e-4f);
        }
    }

    /// Validates item count bounds [2, 8].
    @Test void rejectsInvalidItemCounts() {
        var controller = new RadialMenuController();
        assertThrows(IllegalArgumentException.class, () -> RadialMenu.of(controller, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> RadialMenu.of(controller, List.of(RadialMenuItem.of("only", "Only", null))));
        var nine = List.of(
                RadialMenuItem.of("1", "1", null),
                RadialMenuItem.of("2", "2", null),
                RadialMenuItem.of("3", "3", null),
                RadialMenuItem.of("4", "4", null),
                RadialMenuItem.of("5", "5", null),
                RadialMenuItem.of("6", "6", null),
                RadialMenuItem.of("7", "7", null),
                RadialMenuItem.of("8", "8", null),
                RadialMenuItem.of("9", "9", null));
        assertThrows(IllegalArgumentException.class, () -> RadialMenu.of(controller, nine));
    }
}
