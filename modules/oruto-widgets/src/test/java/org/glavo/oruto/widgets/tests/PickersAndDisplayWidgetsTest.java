package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticNode;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.theme.Themes;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Unit and interaction tests for ColorPicker, Calendar, DatePicker,
/// Avatar, AvatarGroup, EmptyState, and Skeleton.
@NotNullByDefault
final class PickersAndDisplayWidgetsTest {
    /// Creates an isolated headless window.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(640, 520), 1f, Color.WHITE);
    }

    /// Returns committed hit bounds for a widget.
    private static Rect bounds(HeadlessTestPlatform app, Widget widget) {
        return requireNonNull(requireNonNull(app.runtime().lastHitTestSnapshot()).entry(widget, null)).worldBounds();
    }

    /// Finds the first semantic node matching role and exact or prefix accessible name.
    private static SemanticNode findByNamePrefix(HeadlessTestPlatform app, SemanticRole role, String prefix) {
        var matches = app.findAll(n -> n.role() == role && n.name().startsWith(prefix));
        if (matches.isEmpty()) throw new AssertionError("No node for role=" + role + " prefix=" + prefix);
        return matches.getFirst();
    }

    /// Finds the sub-part semantic node of a day cell inside the calendar grid by ISO date string.
    private static SemanticNode findDayCell(HeadlessTestPlatform app, LocalDate date) {
        return requireNonNull(app.findByRoleAndName(SemanticRole.GRID_CELL, date.toString()));
    }

    /// Verifies ColorPicker popover open/close, Escape dismissal, and controlled signal propagation.
    @Test void colorPickerPopoverAndEscape() {
        try (var app = host()) {
            var color = Signal.of(Color.argb8(0xff3b82f6));
            var picker = ColorPickerWidget.controlled(color, color::set);
            app.mount(ColumnWidget.create().children(picker));
            assertFalse(picker.isOpen());

            var trigger = findByNamePrefix(app, SemanticRole.BUTTON, "Color");
            app.click(trigger);
            app.commit();
            assertTrue(picker.isOpen());

            // Click preset swatch (#EF4444).
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "#EF4444")));
            app.commit();
            assertEquals(0xffef4444, color.peek().toARGB8());

            // Escape closes popover.
            app.pressKey(ESCAPE, 0, null);
            app.commit();
            assertFalse(picker.isOpen());
        }
    }

    /// Verifies SV, Hue, and Alpha dragging plus hue retention through pure black and pure white.
    @Test void colorPickerDragAndHueRetention() {
        try (var app = host()) {
            var color = Signal.of(Color.srgb(0f, 1f, 0f, 1f)); // 120° pure green
            var picker = ColorPickerWidget.panelControlled(color, color::set);
            app.mount(ColumnWidget.create().children(picker));

            var sv = requireNonNull(app.findByRoleAndName(SemanticRole.SLIDER, "Saturation and brightness")).bounds();
            var hue = requireNonNull(app.findByRoleAndName(SemanticRole.SLIDER, "Hue")).bounds();
            var alpha = requireNonNull(app.findByRoleAndName(SemanticRole.SLIDER, "Opacity")).bounds();

            // Drag hue to ~240° (blue, ~2/3 of track).
            app.drag(hue.x() + 10f, hue.centerY(), hue.x() + hue.width() * (2f / 3f), hue.centerY(), 4, PointerKind.MOUSE);
            assertTrue(color.peek().toSRGB().c2() > color.peek().toSRGB().c0(), "Expected blue hue");

            // Drag alpha to ~50%.
            app.drag(alpha.maxX() - 2f, alpha.centerY(), alpha.centerX(), alpha.centerY(), 4, PointerKind.MOUSE);
            assertEquals(0.5f, color.peek().alpha(), 0.08f);

            // Drag SV down into pure black (V=0), then back to top-right (S=1, V=1): blue hue MUST be retained!
            app.click(sv.centerX(), sv.maxY() - 1f);
            app.commit();
            assertTrue(color.peek().toSRGB().c0() < 0.05f && color.peek().toSRGB().c2() < 0.05f);

            app.click(sv.maxX() - 1f, sv.y() + 1f);
            app.commit();
            Color restoredAfterBlack = color.peek().toSRGB();
            assertTrue(restoredAfterBlack.c2() > 0.9f && restoredAfterBlack.c0() < 0.15f,
                    () -> "Hue snapped away from blue: " + restoredAfterBlack);

            // Drag SV into pure white (S=0, V=1), then back to top-right (S=1, V=1): hue still blue!
            app.click(sv.x() + 1f, sv.y() + 1f);
            app.commit();
            assertTrue(color.peek().toSRGB().c0() > 0.95f && color.peek().toSRGB().c2() > 0.95f);

            app.click(sv.maxX() - 1f, sv.y() + 1f);
            app.commit();
            Color restoredAfterWhite = color.peek().toSRGB();
            assertTrue(restoredAfterWhite.c2() > 0.9f && restoredAfterWhite.c0() < 0.15f,
                    () -> "Hue snapped after white: " + restoredAfterWhite);
        }
    }

    /// Verifies format switching across HEX, RGB, and OKLCH plus invalid draft rejection and Escape revert.
    @Test void colorPickerFormatsAndParsing() {
        try (var app = host()) {
            var color = Signal.of(Color.argb8(0xff336699));
            var picker = ColorPickerWidget.panelControlled(color, color::set);
            app.mount(ColumnWidget.create().children(picker));

            // Switch to OKLCH and verify round-trip stability.
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.RADIO, "OKLCH")));
            app.commit();
            assertEquals(0xff336699, color.peek().toARGB8());

            // Switch to RGB and type translucent rgba.
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.RADIO, "RGB")));
            app.commit();
            var editor = requireNonNull(findTextField(app));
            app.runtime().focusManager().requestFocus(new FocusTarget(editor), true);
            editor.requestText("rgba(255, 128, 0, 0.5)");
            app.commit();
            assertEquals(255, Math.round(color.peek().toSRGB().c0() * 255));
            assertEquals(128, Math.round(color.peek().toSRGB().c1() * 255));
            assertEquals(0, Math.round(color.peek().toSRGB().c2() * 255));
            assertEquals(0.5f, color.peek().alpha(), 0.02f);

            // Switch back to HEX, refocus editor, enter invalid text -> color unchanged, Escape reverts text.
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.RADIO, "HEX")));
            app.commit();
            int before = color.peek().toARGB8();
            app.runtime().focusManager().requestFocus(new FocusTarget(editor), true);
            editor.requestText("#nothex");
            app.commit();
            assertEquals(before, color.peek().toARGB8());
            app.pressKey(ESCAPE, 0, null);
            app.commit();
            assertEquals("#FF800080", editor.text());
        }
    }

    /// Finds the first TextInput inside the live hit-test snapshot.
    private static org.glavo.oruto.core.control.TextInput findTextField(HeadlessTestPlatform app) {
        for (var entry : requireNonNull(app.runtime().lastHitTestSnapshot()).entries()) {
            if (entry.widget() instanceof org.glavo.oruto.core.control.TextInput ti) return ti;
        }
        throw new AssertionError("No TextInput found");
    }

    /// Verifies DateRange validation, ordering, and containment helpers.
    @Test void dateRangeValidation() {
        var a = LocalDate.of(2026, 12, 20);
        var b = LocalDate.of(2026, 12, 25);
        assertThrows(IllegalArgumentException.class, () -> new DateRange(b, a));
        var ordered = DateRange.ordered(b, a);
        assertEquals(a, ordered.start());
        assertEquals(b, ordered.end());
        assertTrue(ordered.contains(LocalDate.of(2026, 12, 22)));
        assertFalse(ordered.contains(LocalDate.of(2026, 12, 26)));
    }

    /// Verifies locale-aware first day of week and fixed 6x7 (42-cell) grid across month lengths.
    @Test void calendarLocaleAndFixedGrid() {
        // US starts on Sunday.
        try (var app = host()) {
            var cal = CalendarWidget.of(LocalDate.of(2026, 2, 10)).visibleMonth(YearMonth.of(2026, 2));
            app.mount(cal, Environment.empty().with(Environment.LOCALE, Locale.US));
            var cells = dayCells(app);
            assertEquals(42, cells.size());
            assertEquals(DayOfWeek.SUNDAY, LocalDate.parse(cells.getFirst()).getDayOfWeek());
        }
        // Germany starts on Monday and August 2026 still has exactly 42 cells.
        try (var app = host()) {
            var cal = CalendarWidget.of(LocalDate.of(2026, 8, 10)).visibleMonth(YearMonth.of(2026, 8));
            app.mount(cal, Environment.empty().with(Environment.LOCALE, Locale.GERMANY));
            var cells = dayCells(app);
            assertEquals(42, cells.size());
            assertEquals(DayOfWeek.MONDAY, LocalDate.parse(cells.getFirst()).getDayOfWeek());
        }
    }

    /// Collects all semantic day-cell labels in the active snapshot.
    private static List<String> dayCells(HeadlessTestPlatform app) {
        return app.findAll(n -> n.role() == SemanticRole.GRID_CELL).stream()
                .map(SemanticNode::name)
                .toList();
    }

    /// Verifies month/year header toggles 12-month quick picker and updates displayedMonth.
    @Test void calendarMonthQuickPicker() {
        try (var app = host()) {
            var cal = CalendarWidget.of(LocalDate.of(2026, 12, 15)).visibleMonth(YearMonth.of(2026, 12));
            app.mount(cal, Environment.empty().with(Environment.LOCALE, Locale.US));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "December 2026")));
            app.commit();
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.GRID_CELL, "March")));
            app.commit();
            assertEquals(YearMonth.of(2026, 3), cal.displayedMonth());
        }
    }

    /// Verifies single-date selection, range normalization, popover close timing, and disabled dates.
    @Test void datePickerSingleRangeAndDisabledDates() {
        // Single date picker closes on select.
        try (var app = host()) {
            var selected = Signal.<LocalDate>of(LocalDate.of(2026, 12, 10));
            var picker = DatePickerWidget.controlled(selected, selected::set)
                    .minDate(LocalDate.of(2026, 12, 5))
                    .maxDate(LocalDate.of(2026, 12, 20))
                    .disabledDates(d -> d.getDayOfMonth() == 12);
            app.mount(ColumnWidget.create().children(picker), Environment.empty().with(Environment.LOCALE, Locale.US));

            app.click(findByNamePrefix(app, SemanticRole.BUTTON, "Date"));
            app.commit();
            assertTrue(picker.isOpen());

            // Disabled date (12th) and out-of-bounds date (25th) are marked disabled and ignore clicks.
            var disabledCell = findDayCell(app, LocalDate.of(2026, 12, 12));
            var outOfBoundsCell = findDayCell(app, LocalDate.of(2026, 12, 25));
            assertFalse(disabledCell.hasFlag(org.glavo.oruto.core.semantics.SemanticFlag.ENABLED));
            assertFalse(outOfBoundsCell.hasFlag(org.glavo.oruto.core.semantics.SemanticFlag.ENABLED));
            app.click(disabledCell.bounds().centerX(), disabledCell.bounds().centerY());
            app.click(outOfBoundsCell.bounds().centerX(), outOfBoundsCell.bounds().centerY());
            app.commit();
            assertEquals(LocalDate.of(2026, 12, 10), selected.peek());
            assertTrue(picker.isOpen());

            // Valid date selects and closes popover.
            app.click(findDayCell(app, LocalDate.of(2026, 12, 15)));
            app.commit();
            assertEquals(LocalDate.of(2026, 12, 15), selected.peek());
            assertFalse(picker.isOpen());
        }

        // Range picker stays open after 1st click, normalizes inverted clicks, and closes after 2nd click.
        try (var app = host()) {
            var range = Signal.<DateRange>of(new DateRange(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2)));
            var picker = DatePickerWidget.rangeControlled(range, range::set).format(DateTimeFormatter.ISO_LOCAL_DATE);
            app.mount(ColumnWidget.create().children(picker), Environment.empty().with(Environment.LOCALE, Locale.US));

            app.click(findByNamePrefix(app, SemanticRole.BUTTON, "Date range"));
            app.commit();
            assertTrue(picker.isOpen());

            // Click later date first (20th), hover 15th, click earlier date (10th).
            app.click(findDayCell(app, LocalDate.of(2026, 12, 20)));
            app.commit();
            assertTrue(picker.isOpen());
            var mid = findDayCell(app, LocalDate.of(2026, 12, 15)).bounds();
            app.movePointer(mid.centerX(), mid.centerY(), PointerKind.MOUSE);
            app.click(findDayCell(app, LocalDate.of(2026, 12, 10)));
            app.commit();
            assertFalse(picker.isOpen());
            assertEquals(new DateRange(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 20)), range.peek());
        }
    }

    /// Verifies WAI-ARIA keyboard grid navigation in LTR and horizontal RTL.
    @Test void calendarKeyboardNavigation() {
        try (var app = host()) {
            var cal = CalendarWidget.of(LocalDate.of(2026, 12, 15)).visibleMonth(YearMonth.of(2026, 12));
            app.mount(cal, Environment.empty().with(Environment.LOCALE, Locale.US));
            var grid = findGrid(app);
            assertTrue(app.runtime().focusManager().requestFocus(new FocusTarget(grid), true));

            app.pressKey(RIGHT, 0, null);
            app.pressKey(DOWN, 0, null);
            app.pressKey(ENTER, 0, null);
            app.commit();
            assertEquals(LocalDate.of(2026, 12, 23), cal.selectedDate());

            app.pressKey(HOME, 0, null);
            app.pressKey(ENTER, 0, null);
            assertEquals(LocalDate.of(2026, 12, 20), cal.selectedDate());

            app.pressKey(END, 0, null);
            app.pressKey(ENTER, 0, null);
            assertEquals(LocalDate.of(2026, 12, 26), cal.selectedDate());

            app.pressKey(PAGE_DOWN, 0, null);
            assertEquals(YearMonth.of(2027, 1), cal.displayedMonth());

            app.pressKey(PAGE_UP, KeyEvent.SHIFT, null);
            assertEquals(YearMonth.of(2026, 1), cal.displayedMonth());
        }

        // RTL reverses LEFT and RIGHT arrow directions.
        try (var app = host()) {
            var cal = CalendarWidget.of(LocalDate.of(2026, 12, 15)).visibleMonth(YearMonth.of(2026, 12));
            app.mount(cal, Environment.empty()
                    .with(Environment.LOCALE, Locale.US)
                    .with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            var grid = findGrid(app);
            assertTrue(app.runtime().focusManager().requestFocus(new FocusTarget(grid), true));
            app.pressKey(LEFT, 0, null);
            app.pressKey(ENTER, 0, null);
            assertEquals(LocalDate.of(2026, 12, 16), cal.selectedDate());
        }
    }

    /// Locates the mounted calendar GRID widget.
    private static Widget findGrid(HeadlessTestPlatform app) {
        for (var entry : requireNonNull(app.runtime().lastHitTestSnapshot()).entries()) {
            if (entry.widget().semanticRole() == SemanticRole.GRID && entry.partId() == null) return entry.widget();
        }
        throw new AssertionError("No GRID widget found");
    }

    /// Verifies Avatar monogram extraction, status reactivity, shape options, and AvatarGroup overflow.
    @Test void avatarAndAvatarGroup() {
        assertEquals("AC", AvatarWidget.of("Alice Chen").initials());
        assertEquals("OR", AvatarWidget.of("Oruto").initials());
        assertEquals("\u6797", AvatarWidget.of("\u6797\u665a").initials());
        assertEquals("?", AvatarWidget.of("   ").initials());

        try (var app = host()) {
            var status = Signal.of(AvatarStatus.ONLINE);
            var rounded = AvatarWidget.of("Devon Park").shape(AvatarShape.ROUNDED).status(status).size(ControlSize.L);
            var group = AvatarGroupWidget.of(
                    AvatarWidget.of("A One"), AvatarWidget.of("B Two"), AvatarWidget.of("C Three"),
                    AvatarWidget.of("D Four"), AvatarWidget.of("E Five")).maxVisible(3).size(32f);
            var exactGroup = AvatarGroupWidget.of(AvatarWidget.of("X"), AvatarWidget.of("Y")).maxVisible(4);
            assertEquals(2, group.overflowCount());
            assertEquals(0, exactGroup.overflowCount());

            app.mount(RowWidget.create().gap(12).children(rounded, group, exactGroup));
            assertEquals(48f, bounds(app, rounded).width(), 0.5f);
            assertNotNull(app.findByRoleAndName(SemanticRole.GROUP, "+2 more"));
            assertNull(app.findByRoleAndName(SemanticRole.GROUP, "+0 more"));

            status.set(AvatarStatus.BUSY);
            app.commit();
            assertEquals(AvatarStatus.BUSY, rounded.status());
            assertTrue(app.renderPNG(SceneRenderResources.EMPTY).length > 100);
        }
    }

    /// Verifies EmptyState composition, Skeleton.text rhythm, and zero idle FrameTicker wakeups.
    @Test void emptyStateAndSkeletonZeroIdleWakeups() {
        var clicks = new AtomicInteger();
        // Normal motion -> animated skeleton emits composition tracks with zero active tickers.
        try (var app = host()) {
            var animated = SkeletonWidget.rounded(120f, 16f, 6f);
            var stack = SkeletonWidget.text(3);
            var empty = EmptyStateWidget.of("No results", "Try adjusting your filters.")
                    .icon(StandardIcon.SEARCH)
                    .primaryAction(ActionButtonWidget.of("Reset", clicks::incrementAndGet))
                    .compact(true);
            app.mount(ColumnWidget.create().gap(12).children(animated, stack, empty));
            assertEquals(0, app.runtime().activeTickers());
            assertTrue(requireNonNull(app.runtime().lastScene()).hasCompositionTracks());

            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Reset")));
            assertEquals(1, clicks.get());

            // Verify 3rd skeleton bar is ~68% width of 1st bar.
            var flex = (FlexWidget) stack;
            var bar0 = bounds(app, flex.children().get(0));
            var bar2 = bounds(app, flex.children().get(2));
            assertEquals(0.68f, bar2.width() / bar0.width(), 0.03f);

            // Disabling animation removes composition tracks immediately.
            animated.animated(false);
            for (var child : flex.children()) ((SkeletonWidget) child).animated(false);
            app.commit();
            assertEquals(0, app.runtime().activeTickers());
            assertFalse(requireNonNull(app.runtime().lastScene()).hasCompositionTracks());
        }

        // Reduced motion environment -> zero active tickers and no composition tracks from mount.
        try (var app = host()) {
            app.mount(FlexWidget.create(FlexDirection.BLOCK).gap(8).children(SkeletonWidget.circle(36f), SkeletonWidget.text(3)),
                    Environment.empty().with(Environment.REDUCED_MOTION, true));
            assertEquals(0, app.runtime().activeTickers());
            assertFalse(requireNonNull(app.runtime().lastScene()).hasCompositionTracks());
        }

        // ThemeMotion.REDUCED -> zero active tickers and no composition tracks from mount.
        try (var app = host()) {
            var base = Themes.light();
            var reducedTheme = new Theme(base.appearance(), base.palette(), base.density(),
                    base.metrics(), ThemeMotion.REDUCED, base.skins());
            app.mount(SkeletonWidget.rect(120f, 24f), Environment.empty().with(Theme.KEY, reducedTheme));
            assertEquals(0, app.runtime().activeTickers());
            assertFalse(requireNonNull(app.runtime().lastScene()).hasCompositionTracks());
        }
    }

    /// Ensures all 32C widgets mount and measure cleanly across light, dark, high-contrast, RTL, and vertical modes.
    @Test void themesAndWritingModesSanity() {
        var themes = List.of(Themes.light(), Themes.dark(), Themes.highContrast());
        var modes = List.of(WritingMode.HORIZONTAL_TB, WritingMode.VERTICAL_RL);
        var dirs = List.of(TextDirection.LTR, TextDirection.RTL);

        for (var theme : themes) {
            for (var mode : modes) {
                for (var dir : dirs) {
                    try (var app = host()) {
                        var root = BoxWidget.create().size(600, 480).child(
                                ColumnWidget.create().gap(10).children(
                                        ColorPickerWidget.of(Color.argb8(0xff2563eb)),
                                        DatePickerWidget.of(LocalDate.of(2026, 12, 25)).clearable(true),
                                        DatePickerWidget.range(new DateRange(
                                                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 25))),
                                        AvatarGroupWidget.of(AvatarWidget.of("Alice Chen"), AvatarWidget.of("Lin Wan"),
                                                AvatarWidget.of("Sora"), AvatarWidget.of("Omar")).maxVisible(3),
                                        EmptyStateWidget.of("Empty", "Nothing here").icon(StandardIcon.INFO).compact(true),
                                        SkeletonWidget.text(2, false)));
                        app.mount(root, Environment.empty()
                                .with(Theme.KEY, theme)
                                .with(Environment.WRITING_MODE, mode)
                                .with(Environment.TEXT_DIRECTION, dir)
                                .with(Environment.REDUCED_MOTION, true));
                        assertNull(app.runtime().lastFailure());
                        for (var entry : requireNonNull(app.runtime().lastHitTestSnapshot()).entries()) {
                            var b = entry.worldBounds();
                            assertTrue(Float.isFinite(b.x()) && Float.isFinite(b.y())
                                    && Float.isFinite(b.width()) && Float.isFinite(b.height()));
                        }
                    }
                }
            }
        }
    }

    /// Reads sub-parts from a mounted control using its own skin instance.
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static List<org.glavo.oruto.core.control.SubPart> subPartsOf(
            org.glavo.oruto.core.control.Control<?, ?> control, Rect bounds) {
        return ((org.glavo.oruto.core.control.ControlSkin) control.skin()).subParts(control, bounds);
    }

    /// Calendar day cells expose non-focusable sub-parts, disabled state, and SELECTED flag.
    @Test void calendarSubPartMetadata() {
        var selected = LocalDate.of(2026, 12, 15);
        var disabled = LocalDate.of(2026, 12, 12);
        try (var app = host()) {
            var cal = CalendarWidget.of(selected)
                    .visibleMonth(YearMonth.of(2026, 12))
                    .disabledDates(d -> d.equals(disabled));
            app.mount(cal, Environment.empty().with(Environment.LOCALE, Locale.US));
            var grid = (org.glavo.oruto.core.control.Control<?, ?>) findGrid(app);
            var subParts = subPartsOf(grid, bounds(app, grid));
            assertEquals(42, subParts.size());
            var selectedCell = findDayCell(app, selected);
            assertTrue(selectedCell.hasFlag(org.glavo.oruto.core.semantics.SemanticFlag.SELECTED));
            var disabledPart = subParts.stream()
                    .filter(p -> disabled.toString().equals(p.accessibleName()))
                    .findFirst()
                    .orElseThrow();
            assertFalse(disabledPart.focusable());
            assertTrue(grid.isPartDisabled(disabledPart.id()));
            var selectedPart = subParts.stream()
                    .filter(p -> selected.toString().equals(p.accessibleName()))
                    .findFirst()
                    .orElseThrow();
            assertFalse(selectedPart.focusable());
            assertFalse(grid.isPartDisabled(selectedPart.id()));
        }
    }
}
