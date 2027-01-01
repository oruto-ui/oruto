package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.FlipView;
import org.glavo.oruto.widgets.FlipViewWidget;
import org.glavo.oruto.widgets.InfoLabel;
import org.glavo.oruto.widgets.InfoLabelWidget;
import org.glavo.oruto.widgets.PipsPager;
import org.glavo.oruto.widgets.PipsPagerWidget;
import org.glavo.oruto.widgets.Rating;
import org.glavo.oruto.widgets.RatingPrecision;
import org.glavo.oruto.widgets.RatingWidget;
import org.glavo.oruto.widgets.TimeFormat;
import org.glavo.oruto.widgets.TimePicker;
import org.glavo.oruto.widgets.TimePickerWidget;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies common {@link TimePickerWidget}, {@link RatingWidget}, {@link PipsPagerWidget},
/// {@link FlipViewWidget}, and {@link InfoLabelWidget} behavior and accessibility contracts.
@NotNullByDefault
final class PickersRatingAndPagerTest {
    private static Environment testEnv() {
        return DefaultWidgetSkins.apply(Theme.from(Environment.empty())).environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.REDUCED_MOTION, true);
    }

    @Test
    void timePickerFormatsNormalizesClampsAndSupportsPopupAndInline() {
        var picker24 = TimePickerWidget.of(LocalTime.of(14, 22, 45))
                .format(TimeFormat.HOUR_24)
                .minuteStep(15)
                .range(LocalTime.of(9, 0), LocalTime.of(18, 0));
        assertEquals(LocalTime.of(14, 15), picker24.value());
        assertEquals("14:15", picker24.formatTime(picker24.value(), Locale.US));
        assertEquals(LocalTime.of(9, 0), picker24.normalize(LocalTime.of(7, 30)));
        assertEquals(LocalTime.of(18, 0), picker24.normalize(LocalTime.of(22, 0)));
        assertTrue(picker24.handleEditStep(null, 1));
        assertEquals(LocalTime.of(14, 30), picker24.value());

        var picker12 = TimePickerWidget.of(LocalTime.of(14, 30)).format(TimeFormat.HOUR_12);
        assertTrue(picker12.uses12HourClock(Locale.GERMANY));
        assertTrue(picker12.formatTime(LocalTime.of(14, 30), Locale.US).contains("02:30"));
        var localePicker = TimePickerWidget.of(LocalTime.of(14, 30));
        assertTrue(localePicker.uses12HourClock(Locale.US));
        assertFalse(localePicker.uses12HourClock(Locale.GERMANY));

        var committed = Signal.of(LocalTime.of(10, 0));
        try (var h = HeadlessTestPlatform.create(new Size(420, 360), 1f, Color.WHITE)) {
            var tp = TimePickerWidget.controlled(committed, committed::set)
                    .format(TimeFormat.HOUR_24)
                    .minuteStep(15);
            h.mount(tp, testEnv());
            h.commit();

            var trigger = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.COMBO_BOX, "Time picker"));
            assertFalse(trigger.hasFlag(SemanticFlag.EXPANDED));
            h.click(trigger);
            h.commit();
            assertTrue(tp.isOpen());
            trigger = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.COMBO_BOX, "Time picker"));
            assertTrue(trigger.hasFlag(SemanticFlag.EXPANDED));

            // Adjust hour column via keyboard and confirm -> commits new value and closes.
            var hourCol = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.SLIDER, "Hour"));
            h.performAction(hourCol, SemanticAction.INCREMENT);
            h.commit();
            assertEquals(LocalTime.of(11, 0), tp.draftValue());
            assertEquals(LocalTime.of(10, 0), committed.peek(), "Draft must not commit before confirm");

            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            h.commit();
            assertFalse(tp.isOpen());
            assertEquals(LocalTime.of(10, 0), committed.peek(), "Escape must cancel draft changes");
            assertSame(tp.trigger(), Objects.requireNonNull(h.runtime().focusManager().currentFocus()).widget());

            // Reopen, edit via semantic action and numeric typing, then click Confirm.
            tp.open();
            h.commit();
            hourCol = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.SLIDER, "Hour"));
            h.performAction(hourCol, SemanticAction.SET_VALUE, 14);
            h.commit();
            var confirmBtn = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Confirm time"));
            h.click(confirmBtn);
            h.commit();
            assertFalse(tp.isOpen());
            assertEquals(LocalTime.of(14, 0), committed.peek());
        }

        // Inline mode auto-commits directly.
        var inlineValue = Signal.of(LocalTime.of(8, 0));
        try (var h = HeadlessTestPlatform.create(new Size(320, 160), 1f, Color.WHITE)) {
            var tp = TimePickerWidget.controlled(inlineValue, inlineValue::set)
                    .format(TimeFormat.HOUR_24)
                    .inline(true);
            h.mount(tp, testEnv());
            h.commit();
            var minCol = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.SLIDER, "Minute"));
            h.performAction(minCol, SemanticAction.SET_VALUE, 45);
            h.commit();
            assertEquals(LocalTime.of(8, 45), inlineValue.peek());
        }
    }

    @Test
    void ratingSupportsHalfPrecisionRtlClearableReadOnlyPlaceholderAndSemantics() {
        var value = Signal.ofDouble(0.0);
        try (var h = HeadlessTestPlatform.create(new Size(320, 80), 1f, Color.WHITE)) {
            var rating = RatingWidget.controlled(value, value::set)
                    .maxRating(5)
                    .precision(RatingPrecision.HALF)
                    .placeholderValue(3.5)
                    .clearable(true)
                    .caption("3.5 avg");
            h.mount(rating, testEnv());
            h.commit();
            assertTrue(rating.isShowingPlaceholder());
            assertEquals(3.5, rating.displayedValue(), 1e-6);

            // Click left half of first star -> 0.5.
            var node = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.SLIDER, "Rating"));
            h.click(node.bounds().x() + 4f, node.bounds().centerY());
            h.commit();
            assertEquals(0.5, value.peek(), 1e-6);
            assertFalse(rating.isShowingPlaceholder());

            // Clicking exact same rating with clearable=true resets to 0.
            h.click(node.bounds().x() + 4f, node.bounds().centerY());
            h.commit();
            assertEquals(0.0, value.peek(), 1e-6);

            // Semantic actions and rotary stepping.
            h.performAction(node, SemanticAction.SET_VALUE, 3.0);
            h.performAction(node, SemanticAction.INCREMENT);
            h.performAction(node, SemanticAction.DECREMENT);
            assertEquals(3.0, value.peek(), 1e-6);
            assertTrue(rating.handleEditStep(null, 2));
            assertEquals(4.0, value.peek(), 1e-6);

            // Keyboard arrows / Home / End.
            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(rating), FocusOrigin.KEYBOARD));
            h.pressKey(PhysicalKey.END, 0, null);
            assertEquals(5.0, value.peek(), 1e-6);
            h.pressKey(PhysicalKey.HOME, 0, null);
            assertEquals(0.0, value.peek(), 1e-6);
            h.pressKey(PhysicalKey.RIGHT, 0, null);
            assertEquals(0.5, value.peek(), 1e-6);

            // Read-only ignores edits.
            rating.readOnly(true);
            assertFalse(rating.supportsEditMode(null));
            rating.handleEditStep(null, 1);
            assertEquals(0.5, value.peek(), 1e-6);
        }

        // Verify RTL arrow inversion.
        var rtlVal = Signal.ofDouble(2.0);
        try (var h = HeadlessTestPlatform.create(new Size(320, 80), 1f, Color.WHITE)) {
            var rating = RatingWidget.controlled(rtlVal, rtlVal::set);
            h.mount(rating, testEnv().with(Environment.TEXT_DIRECTION, org.glavo.oruto.text.TextDirection.RTL));
            h.commit();
            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(rating), FocusOrigin.KEYBOARD));
            h.pressKey(PhysicalKey.LEFT, 0, null);
            assertEquals(3.0, rtlVal.peek(), 1e-6);
            h.pressKey(PhysicalKey.RIGHT, 0, null);
            assertEquals(2.0, rtlVal.peek(), 1e-6);
        }
    }

    @Test
    void pipsPagerHandlesOverflowWindowArrowsAndVerticalOrientation() {
        var page = Signal.ofInt(0);
        try (var h = HeadlessTestPlatform.create(new Size(320, 80), 1f, Color.WHITE)) {
            var pager = PipsPagerWidget.of(9, page, page::set)
                    .maxVisiblePips(5)
                    .showNavigationButtons(true);
            h.mount(pager, testEnv());
            h.commit();
            assertEquals(0, pager.windowStart());
            assertTrue(pager.pipScaleFor(4) < 1f, "Trailing overflow edge pip should shrink");

            page.set(4);
            h.commit();
            assertEquals(2, pager.windowStart());
            assertTrue(pager.pipScaleFor(2) < 1f);
            assertTrue(pager.pipScaleFor(6) < 1f);

            var node = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.TAB_LIST, "Page indicator"));
            // Click trailing next chevron button on the pager.
            h.click(node.bounds().maxX() - 8f, node.bounds().centerY());
            h.commit();
            assertEquals(5, page.peek());
            // Click leading previous chevron button on the pager.
            h.click(node.bounds().x() + 8f, node.bounds().centerY());
            h.commit();
            assertEquals(4, page.peek());

            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(pager), FocusOrigin.KEYBOARD));
            h.pressKey(PhysicalKey.END, 0, null);
            assertEquals(8, page.peek());
            h.pressKey(PhysicalKey.HOME, 0, null);
            assertEquals(0, page.peek());
            h.pressKey(PhysicalKey.RIGHT, 0, null);
            assertEquals(1, page.peek());
        }

        var vPage = Signal.ofInt(1);
        try (var h = HeadlessTestPlatform.create(new Size(80, 240), 1f, Color.WHITE)) {
            var pager = PipsPagerWidget.of(5, vPage, vPage::set).orientation(ScrollAxis.VERTICAL);
            h.mount(pager, testEnv());
            h.commit();
            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(pager), FocusOrigin.KEYBOARD));
            h.pressKey(PhysicalKey.DOWN, 0, null);
            assertEquals(2, vPage.peek());
            h.pressKey(PhysicalKey.UP, 0, null);
            assertEquals(1, vPage.peek());
        }
    }

    @Test
    void flipViewHandlesNavigationRtlIntegratedPagerAndZeroIdleTickers() {
        var index = Signal.ofInt(0);
        try (var h = HeadlessTestPlatform.create(new Size(360, 180), 1f, Color.WHITE)) {
            var flip = FlipViewWidget.of(3, index, index::set, i -> Box.create().size(360f, 180f))
                    .showNavigationButtons(true)
                    .showPipsPager(true)
                    .wrapAround(true);
            h.mount(flip, testEnv());
            h.commit();
            assertEquals(0, h.runtime().activeTickers());

            var nextBtn = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Next page"));
            h.click(nextBtn);
            h.commit();
            assertEquals(1, index.peek());

            // Drag past threshold flips forward cleanly.
            h.drag(260f, 90f, 80f, 90f, 4, org.glavo.oruto.core.input.PointerKind.MOUSE);
            h.commit();
            assertEquals(2, index.peek());

            // Wrap around forward -> 0.
            h.click(nextBtn);
            h.commit();
            assertEquals(0, index.peek());
            assertEquals(0, h.runtime().activeTickers());

            // Integrated pager syncs cleanly via pointer click on trailing pip.
            var pager = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.TAB_LIST, "Page indicator"));
            h.click(pager.bounds().maxX() - 6f, pager.bounds().centerY());
            h.commit();
            assertEquals(2, index.peek());
        }

        // Verify RTL arrow flip.
        var rtlIndex = Signal.ofInt(1);
        try (var h = HeadlessTestPlatform.create(new Size(320, 160), 1f, Color.WHITE)) {
            var flip = FlipViewWidget.of(3, rtlIndex, rtlIndex::set, i -> Box.create().size(320f, 160f));
            h.mount(flip, testEnv().with(Environment.TEXT_DIRECTION, org.glavo.oruto.text.TextDirection.RTL));
            h.commit();
            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(flip.children().getFirst()), FocusOrigin.KEYBOARD));
            h.pressKey(PhysicalKey.LEFT, 0, null);
            assertEquals(2, rtlIndex.peek());
            h.pressKey(PhysicalKey.RIGHT, 0, null);
            assertEquals(1, rtlIndex.peek());
        }
    }

    @Test
    void infoLabelOpensRichHelpPopoverAndDismissesOnEscape() {
        try (var h = HeadlessTestPlatform.create(new Size(320, 160), 1f, Color.WHITE)) {
            var info = InfoLabelWidget.ofContent("Gamma", Text.of("Controls luminance curve."));
            h.mount(info, testEnv());
            h.commit();
            assertFalse(info.isHelpOpen());

            var btn = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Info: Gamma"));
            h.click(btn);
            h.commit();
            assertTrue(info.isHelpOpen());

            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            h.commit();
            assertFalse(info.isHelpOpen());
        }
    }

    @Test
    void declarativeSpecsMaterializeFreshInstances() {
        var idx = Signal.ofInt(0);
        var val = Signal.ofDouble(2.0);
        var specs = List.of(
                TimePicker.of(LocalTime.of(12, 0)).format(TimeFormat.HOUR_24),
                Rating.controlled(val, val::set).precision(RatingPrecision.HALF),
                PipsPager.of(5, idx, idx::set).showNavigationButtons(true),
                FlipView.of(List.of(Box.create(), Box.create()), idx, idx::set).showPipsPager(true),
                InfoLabel.of("DPI", "Logical scale factor.")
        );
        for (var spec : specs) {
            assertNotSame(spec.materialize(), spec.materialize());
        }
    }
}
