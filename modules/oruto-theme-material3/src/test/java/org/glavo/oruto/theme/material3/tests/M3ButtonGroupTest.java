package org.glavo.oruto.theme.material3.tests;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.material3.component.M3ButtonGroupItem;
import org.glavo.oruto.theme.material3.component.M3ButtonGroupWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link M3ButtonGroupWidget} spring neighbor compression, corner morphing, RTL, keyboard,
/// disabled propagation, and reduced-motion zero-ticker guarantees.
@NotNullByDefault
final class M3ButtonGroupTest {
    /// Returns an Expressive Material 3 theme at comfortable density.
    private static org.glavo.oruto.theme.Theme expressive() {
        return Material3Theme.builder()
                .variant(Material3SchemeVariant.EXPRESSIVE)
                .motion(Material3MotionScheme.EXPRESSIVE)
                .density(Density.COMFORTABLE)
                .build();
    }

    /// Dispatches one pointer action at viewport-local logical coordinates.
    private static void pointer(HeadlessTestPlatform h, PointerAction action, float x, float y) {
        var hits = Objects.requireNonNull(h.runtime().lastHitTestSnapshot());
        h.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, action, x, y,
                h.nowNanos(), hits.surfaceGeneration(), hits.commitVersion()));
        h.commit();
    }

    /// Ensures pressing the middle item in a Standard Expressive group preserves exact total width.
    @Test
    void standardPressCompressionPreservesTotalWidth() {
        var clicked = new AtomicReference<String>("");
        var items = List.of(
                M3ButtonGroupItem.of("a", "Alpha"),
                M3ButtonGroupItem.of("b", "Beta"),
                M3ButtonGroupItem.of("c", "Gamma"));
        var group = M3ButtonGroupWidget.standard(items, clicked::set).size(ControlSize.M);

        try (var h = HeadlessTestPlatform.create(new Size(500f, 100f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(360f).child(group), expressive().environment());
            float rest0 = group.itemRect(0).width();
            float rest1 = group.itemRect(1).width();
            float rest2 = group.itemRect(2).width();
            float restSum = rest0 + rest1 + rest2;

            var mid = group.itemRect(1);
            pointer(h, PointerAction.DOWN, mid.centerX(), mid.centerY());
            h.advanceTime(Duration.ofMillis(80));
            h.commit();

            float pressedSum = group.itemRect(0).width() + group.itemRect(1).width() + group.itemRect(2).width();
            assertEquals(restSum, pressedSum, 0.05f);
            assertTrue(group.itemRect(1).width() > rest1, "Pressed item should expand");
            assertTrue(group.itemRect(0).width() < rest0, "Leading neighbor should compress");
            assertTrue(group.itemRect(2).width() < rest2, "Trailing neighbor should compress");

            pointer(h, PointerAction.UP, mid.centerX(), mid.centerY());
            assertEquals("b", clicked.get());
        }
    }

    /// Ensures Connected single/multi selection morphs selected item corners to full pill (`h / 2f`)
    /// and exposes `RADIO_GROUP` / `GROUP` roles.
    @Test
    void connectedSelectionMorphsCornerRadiiAndRoles() {
        var selected = Signal.of("week");
        var items = List.of(
                M3ButtonGroupItem.of("day", "Day"),
                M3ButtonGroupItem.of("week", "Week"),
                M3ButtonGroupItem.of("month", "Month"));
        var group = M3ButtonGroupWidget.connectedSingle(items, selected, selected::set).size(ControlSize.M);

        try (var h = HeadlessTestPlatform.create(new Size(400f, 100f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.START)
                    .children(BoxWidget.create().width(300f).child(group)), expressive().environment());
            assertEquals(SemanticRole.RADIO_GROUP, group.semanticRole());
            assertEquals(SemanticFlag.SELECTED.mask() | SemanticFlag.CHECKED.mask(),
                    group.semanticFlags(group.itemPart(1)));
            assertEquals(0, group.semanticFlags(group.itemPart(0)));

            // Middle selected item ("week") has full pill (20dp) on all four corners.
            var midRadii = group.itemCornerRadii(1);
            assertEquals(20f, midRadii.topLeft(), 0.2f);
            assertEquals(20f, midRadii.topRight(), 0.2f);
            assertEquals(20f, midRadii.bottomRight(), 0.2f);
            assertEquals(20f, midRadii.bottomLeft(), 0.2f);

            // First unselected item ("day") keeps outer left pill (20dp) and inner right small (8dp).
            var firstRadii = group.itemCornerRadii(0);
            assertEquals(20f, firstRadii.topLeft(), 0.2f);
            assertEquals(8f, firstRadii.topRight(), 0.2f);
        }

        var multi = Signal.of(Set.of("a"));
        var multiGroup = M3ButtonGroupWidget.connectedMulti(items.stream()
                .map(i -> M3ButtonGroupItem.of(i.key().equals("day") ? "a" : i.key(), i.label()))
                .toList(), multi, multi::set);
        try (var h = HeadlessTestPlatform.create(new Size(400f, 100f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(300f).child(multiGroup), expressive().environment());
            assertEquals(SemanticRole.GROUP, multiGroup.semanticRole());
            var r0 = multiGroup.itemRect(2);
            h.click(r0.centerX(), r0.centerY());
            h.commit();
            assertTrue(multi.peek().contains("a") && multi.peek().contains("month"));
        }
    }

    /// Ensures RTL layout mirrors item positions and outer/inner corner radii cleanly.
    @Test
    void rtlMirrorsLayoutAndCorners() {
        var selected = Signal.of("week");
        var items = List.of(
                M3ButtonGroupItem.of("day", "Day"),
                M3ButtonGroupItem.of("week", "Week"),
                M3ButtonGroupItem.of("month", "Month"));
        var group = M3ButtonGroupWidget.connectedSingle(items, selected, selected::set).size(ControlSize.M);
        var env = expressive().environment().with(Environment.TEXT_DIRECTION, TextDirection.RTL);

        try (var h = HeadlessTestPlatform.create(new Size(400f, 100f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.START)
                    .children(BoxWidget.create().width(300f).child(group)), env);
            assertTrue(group.itemRect(0).x() > group.itemRect(2).x());
            // In RTL, item 0 ("day") is at the right edge so outer right corners are pill (20dp).
            var firstRadii = group.itemCornerRadii(0);
            assertEquals(20f, firstRadii.topRight(), 0.2f);
            assertEquals(8f, firstRadii.topLeft(), 0.2f);
        }
    }

    /// Ensures reduced motion and disabled state register zero expansion tickers.
    @Test
    void reducedMotionAndDisabledRegisterZeroTickers() {
        var items = List.of(
                M3ButtonGroupItem.of("a", "One"),
                M3ButtonGroupItem.of("b", "Two"));
        var reducedGroup = M3ButtonGroupWidget.standard(items, _ -> {});
        var reducedEnv = Material3Theme.builder()
                .variant(Material3SchemeVariant.EXPRESSIVE)
                .motion(Material3MotionScheme.REDUCED)
                .density(Density.COMFORTABLE)
                .build()
                .environment()
                .with(Environment.REDUCED_MOTION, true);
        try (var h = HeadlessTestPlatform.create(new Size(300f, 100f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(240f).child(reducedGroup), reducedEnv);
            var rect = reducedGroup.itemRect(0);
            pointer(h, PointerAction.DOWN, rect.centerX(), rect.centerY());
            assertFalse(reducedGroup.hasActiveExpansionTicker());
            assertEquals(0, h.runtime().activeTickers());
        }

        var disabledGroup = M3ButtonGroupWidget.standard(items, _ -> {});
        disabledGroup.disabled(true);
        try (var h = HeadlessTestPlatform.create(new Size(300f, 100f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(240f).child(disabledGroup), expressive().environment());
            assertTrue(disabledGroup.isPartDisabled(disabledGroup.itemPart(0)));
            assertFalse(disabledGroup.hasActiveExpansionTicker());
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    /// Ensures constrained overflow menu collapses trailing items and keyboard arrow navigation activates selection.
    @Test
    void overflowMenuAndKeyboardActivation() {
        var selected = Signal.of("i0");
        var items = List.of(
                M3ButtonGroupItem.of("i0", "Alpha"),
                M3ButtonGroupItem.of("i1", "Bravo"),
                M3ButtonGroupItem.of("i2", "Charlie"),
                M3ButtonGroupItem.of("i3", "Delta"),
                M3ButtonGroupItem.of("i4", "Echo"));
        var group = M3ButtonGroupWidget.connectedSingle(items, selected, selected::set)
                .overflowMenu(true);

        try (var h = HeadlessTestPlatform.create(new Size(160f, 120f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(140f).child(group),
                    expressive().environment().with(TextWidget.FONTS, M3TestFonts.chain()));
            assertTrue(group.visibleItemCount() < items.size());
            assertFalse(group.overflowedItems().isEmpty());
            group.openOverflow();
            h.commit();
            assertTrue(group.isOverflowOpen());
            group.closeOverflow();
            h.commit();
            assertFalse(group.isOverflowOpen());
        }

        var navSelected = Signal.of("i0");
        var navGroup = M3ButtonGroupWidget.connectedSingle(
                List.of(M3ButtonGroupItem.of("i0", "One"), M3ButtonGroupItem.of("i1", "Two")),
                navSelected, navSelected::set);
        try (var h = HeadlessTestPlatform.create(new Size(300f, 100f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(240f).child(navGroup), expressive().environment());
            var r0 = navGroup.itemRect(0);
            h.click(r0.centerX(), r0.centerY());
            h.commit();
            h.pressKey(PhysicalKey.RIGHT, 0, null);
            h.pressKey(PhysicalKey.ENTER, 0, null);
            assertEquals("i1", navSelected.peek());
        }
    }
}
