package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.widgets.Avatar;
import org.glavo.oruto.widgets.AvatarGroup;
import org.glavo.oruto.widgets.AvatarGroupWidget;
import org.glavo.oruto.widgets.ButtonBar;
import org.glavo.oruto.widgets.ButtonBarItem;
import org.glavo.oruto.widgets.ButtonMatrix;
import org.glavo.oruto.widgets.ButtonMatrixCell;
import org.glavo.oruto.widgets.ButtonMatrixRow;
import org.glavo.oruto.widgets.ButtonMatrixWidget;
import org.glavo.oruto.widgets.Calendar;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.DatePicker;
import org.glavo.oruto.widgets.DatePickerWidget;
import org.glavo.oruto.widgets.DateRange;
import org.glavo.oruto.widgets.ListDetailPane;
import org.glavo.oruto.widgets.ListDetailPaneWidget;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.SplitPane;
import org.glavo.oruto.widgets.SplitPaneWidget;
import org.glavo.oruto.widgets.Tag;
import org.glavo.oruto.widgets.TagWidget;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.TimePicker;
import org.glavo.oruto.widgets.TimePickerWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies declarative WidgetSpec parity additions, primitive signal overloads, and factory aliases.
@NotNullByDefault
final class DeclarativeParityAndSignalsTest {
    @Test
    void widgetSpecParityMethodsMaterializeConfiguration() {
        var blurs = new AtomicInteger();
        var field = (TextFieldWidget) TextField.of("hi")
                .onBlur(blurs::incrementAndGet)
                .inputMode(IMEInputMode.NUMERIC)
                .selectAllOnKeyboardFocus(false)
                .materialize();
        assertNotNull(field);

        var ratio = Signal.ofFloat(0.4f);
        var lastRatio = new AtomicReference<>(0f);
        var split = (SplitPaneWidget) SplitPane.horizontal(Text.of("L"), Text.of("R"))
                .controlledRatio(ratio, lastRatio::set)
                .materialize();
        assertNotNull(split);

        var bar = ButtonBar.of(
                        ButtonBarItem.cancel("Cancel", () -> {}),
                        ButtonBarItem.primary("OK", () -> {}))
                .autoFocusCancel(true)
                .autoFocusItem("ok")
                .materialize();
        assertNotNull(bar);

        var showDetail = Signal.ofBoolean(false);
        var ldp = (ListDetailPaneWidget) ListDetailPane.controlled(
                        showDetail, () -> showDetail.set(false), () -> Text.of("List"), () -> Text.of("Detail"))
                .safeArea(false)
                .materialize();
        assertNotNull(ldp);

        var group = (AvatarGroupWidget) AvatarGroup.of(Avatar.of("Alice"), Avatar.of("Bob"))
                .ringColor(Color.BLACK)
                .materialize();
        assertNotNull(group);

        var matrix = (ButtonMatrixWidget) ButtonMatrix.of(
                        ButtonMatrixRow.of(ButtonMatrixCell.of("a", "A"), ButtonMatrixCell.of("b", "B")))
                .focusOnPress(false)
                .highlightedId("b")
                .materialize();
        assertFalse(matrix.focusOnPress());
        assertEquals("b", matrix.highlightedId());
    }

    @Test
    void primitiveSignalOverloadsAndAliasesWork() {
        var invalid = Signal.ofBoolean(false);
        var date = Signal.of(LocalDate.of(2026, 1, 1));
        var dp = (DatePickerWidget) DatePicker.controlled(date, date::set).invalid(invalid).materialize();
        assertNotNull(dp);

        var range = Signal.<DateRange>of(null);
        assertNotNull(Calendar.rangeControlled(range, range::set).materialize());
        assertNotNull(DatePicker.rangeControlled(range, range::set).materialize());

        var time = Signal.of(LocalTime.NOON);
        var tp = (TimePickerWidget) TimePicker.controlled(time, time::set).invalid(invalid).materialize();
        assertNotNull(tp);

        var selected = Signal.ofBoolean(true);
        var tag = (TagWidget) Tag.of("Filter").selectable(selected, selected::set).materialize();
        assertNotNull(tag);

        var checkbox = CheckboxWidget.of("Agree", CheckState.UNCHECKED).invalid(invalid);
        assertNotNull(checkbox);

        var progress = Signal.ofFloat(0.25f);
        var pb = (ProgressBarWidget) ProgressBar.controlled(progress).materialize();
        assertEquals(0.25f, pb.value(), 1e-4f);
        progress.set(0.75f);
        assertEquals(0.75f, pb.value(), 1e-4f);

        invalid.set(true);
        assertTrue(invalid.get());
    }

    @Test
    void tagWidgetPublishesCheckedSemanticsUpdates() {
        var selected = Signal.ofBoolean(false);
        var tag = TagWidget.of("Filter").selectable(selected, selected::set);
        try (var host = org.glavo.oruto.test.HeadlessTestPlatform.create(
                new org.glavo.oruto.base.geometry.Size(200f, 80f), 1f, org.glavo.oruto.base.color.Color.WHITE)) {
            host.mount(tag, org.glavo.oruto.core.environment.Environment.empty()
                    .with(org.glavo.oruto.core.widgets.TextWidget.FONTS, TestFonts.chain()));
            var bus = host.runtime().semanticsBus();
            try (var sub = bus.subscribe(_ -> {})) {
                host.commit();
                var before = java.util.Objects.requireNonNull(bus.node(tag, null));
                assertEquals(0, before.flags() & org.glavo.oruto.core.semantics.SemanticFlag.CHECKED.mask());
                selected.set(true);
                host.commit();
                var after = java.util.Objects.requireNonNull(bus.node(tag, null));
                assertNotEquals(0, after.flags() & org.glavo.oruto.core.semantics.SemanticFlag.CHECKED.mask());
            }
        }
    }
}
