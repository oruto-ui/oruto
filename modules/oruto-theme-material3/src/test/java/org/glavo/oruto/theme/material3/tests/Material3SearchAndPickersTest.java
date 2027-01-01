package org.glavo.oruto.theme.material3.tests;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3DatePicker;
import org.glavo.oruto.theme.material3.component.M3DatePickerInputMode;
import org.glavo.oruto.theme.material3.component.M3DatePickerWidget;
import org.glavo.oruto.theme.material3.component.M3SearchBar;
import org.glavo.oruto.theme.material3.component.M3SearchSuggestion;
import org.glavo.oruto.theme.material3.component.M3SearchView;
import org.glavo.oruto.theme.material3.component.M3SearchViewWidget;
import org.glavo.oruto.theme.material3.component.M3TimeFormat;
import org.glavo.oruto.theme.material3.component.M3TimePicker;
import org.glavo.oruto.theme.material3.component.M3TimePickerInputMode;
import org.glavo.oruto.theme.material3.component.M3TimePickerWidget;
import org.glavo.oruto.theme.material3.component.M3TimeUnit;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.DateRange;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests covering M3SearchBar/M3SearchView, M3DatePicker (single/range/modal/docked/inline/input),
/// and M3TimePicker (12h/24h dial, auto-advance, input validation, rotary stepping, and zero idle cost).
@NotNullByDefault
final class Material3SearchAndPickersTest {

    private static Environment env(Theme theme) {
        return theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
    }

    private static HeadlessTestPlatform platform(float w, float h, Theme theme) {
        return HeadlessTestPlatform.create(new Size(w, h), 1f, theme.palette().canvas());
    }

    private static void drain(HeadlessTestPlatform p) {
        p.advanceTime(Duration.ofMillis(16));
    }

    private static void press(HeadlessTestPlatform p, PhysicalKey key) {
        p.pressKey(key, 0, "");
        drain(p);
    }

    private static <T extends Widget> @Nullable T find(Widget root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        for (var child : root.children()) {
            var hit = find(child, type);
            if (hit != null) return hit;
        }
        return null;
    }

    private static @Nullable ActionButtonWidget findButton(Widget root, String label) {
        if (root instanceof ActionButtonWidget b && label.equals(b.semanticName())) return b;
        for (var child : root.children()) {
            var hit = findButton(child, label);
            if (hit != null) return hit;
        }
        return null;
    }

    private static <T extends Widget> void collect(Widget root, Class<T> type, List<T> out) {
        if (type.isInstance(root)) out.add(type.cast(root));
        for (var child : root.children()) collect(child, type, out);
    }

    @Test void searchViewFiltersSelectsAndDoubleEscapesToAnchor() {
        var theme = Material3Theme.light();
        try (var p = platform(800f, 600f, theme)) {
            var active = Signal.ofBoolean(false);
            var query = Signal.of("");
            var picked = new AtomicReference<@Nullable String>();
            var all = List.of(
                    M3SearchSuggestion.of("apple", "Apple", "Fruit", StandardIcon.SEARCH, "A"),
                    M3SearchSuggestion.of("apricot", "Apricot", "Stone fruit", StandardIcon.SEARCH, "B"),
                    M3SearchSuggestion.of("banana", "Banana", "Tropical", StandardIcon.SEARCH, "C"));
            var filtered = Signal.of(all);

            var anchor = M3SearchBar.of("Search fruits", () -> active.set(true)).elevated(true);
            var root = BoxWidget.create().style(s -> s.paddingInline(40f).paddingBlock(40f))
                    .child(M3SearchView.<String>of(active, active::set, query, q -> {
                                query.set(q);
                                filtered.set(all.stream()
                                        .filter(s -> s.headline().toLowerCase().contains(q.toLowerCase()))
                                        .toList());
                            }, anchor)
                            .mode(M3SearchViewWidget.Mode.DOCKED)
                            .suggestions(filtered, picked::set)
                            .materialize());

            p.mount(root, env(theme));
            drain(p);
            assertEquals(0, p.runtime().activeTickers());

            // Click trigger bar to open docked search view.
            p.click(120f, 68f);
            p.advanceTime(Duration.ofMillis(300));
            assertTrue(active.peek());

            // Filter suggestions by query and pick with Down + Enter.
            query.set("ap");
            filtered.set(all.stream().filter(s -> s.headline().toLowerCase().contains("ap")).toList());
            drain(p);
            press(p, PhysicalKey.DOWN);
            var sv = find(root, M3SearchViewWidget.class);
            assertNotNull(sv);
            assertEquals(0, sv.highlightedIndex());
            assertEquals(new FocusTarget(java.util.Objects.requireNonNull(sv.activeInput())),
                    p.runtime().focusManager().currentFocus());
            query.set("app");
            drain(p);
            assertEquals(-1, sv.highlightedIndex());
            press(p, PhysicalKey.DOWN);
            press(p, PhysicalKey.ENTER);
            p.advanceTime(Duration.ofMillis(300));
            assertEquals("apple", picked.get());
            assertFalse(active.peek());

            // Reopen, set non-empty query, first Escape clears query, second Escape closes view.
            p.click(120f, 68f);
            p.advanceTime(Duration.ofMillis(300));
            assertTrue(active.peek());
            query.set("ban");
            drain(p);
            press(p, PhysicalKey.ESCAPE);
            assertEquals("", query.peek());
            assertTrue(active.peek());
            press(p, PhysicalKey.ESCAPE);
            p.advanceTime(Duration.ofMillis(900));
            assertFalse(active.peek());
            assertEquals(0, p.runtime().activeTickers());
        }
    }

    @Test void searchViewRendersDockedAndFullScreenAcrossThemes() {
        var hc = Material3Theme.builder().appearance(ThemeAppearance.HIGH_CONTRAST).build();
        for (var theme : List.of(Material3Theme.light(), Material3Theme.dark(), hc)) {
            for (var mode : List.of(M3SearchViewWidget.Mode.DOCKED, M3SearchViewWidget.Mode.FULL_SCREEN)) {
                try (var p = platform(640f, 480f, theme)) {
                    var active = Signal.ofBoolean(true);
                    var query = Signal.of("m3");
                    var items = Signal.of(List.of(
                            M3SearchSuggestion.of("1", "M3 Search", "Desc", StandardIcon.SEARCH, "1")));
                    var spec = M3SearchView.<String>of(active, active::set, query, query::set,
                                    M3SearchBar.of("Search", () -> active.set(true)))
                            .mode(mode)
                            .suggestions(items, _ -> {});
                    p.mount(spec.materialize(), env(theme));
                    p.advanceTime(Duration.ofMillis(400));
                    assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
                    assertEquals(0, p.runtime().activeTickers());
                }
            }
        }
    }

    @Test void datePickerSupportsModalSingleRangeDockedInlineAndValidation() {
        // Inline single + keyboard roving navigation.
        var light = Material3Theme.light();
        try (var p = platform(480f, 600f, light)) {
            var selected = Signal.of(LocalDate.of(2026, 10, 14));
            var root = M3DatePicker.inline(selected, selected::set)
                    .minDate(LocalDate.of(2026, 10, 1))
                    .maxDate(LocalDate.of(2026, 10, 31))
                    .disabledDates(d -> d.getDayOfMonth() == 16)
                    .materialize();
            p.mount(root, env(light));
            drain(p);
            var picker = find(root, M3DatePickerWidget.class);
            assertNotNull(picker);
            var grid = picker.activeCalendarGrid();
            assertNotNull(grid);
            p.runtime().focusManager().requestFocus(new FocusTarget(grid), FocusOrigin.KEYBOARD);
            drain(p);
            press(p, PhysicalKey.RIGHT);
            press(p, PhysicalKey.ENTER);
            assertEquals(LocalDate.of(2026, 10, 15), selected.peek());

            // Disabled date (Oct 16) cannot be committed.
            press(p, PhysicalKey.RIGHT);
            press(p, PhysicalKey.ENTER);
            assertEquals(LocalDate.of(2026, 10, 15), selected.peek());

            // Toggle to Input mode and validate out-of-range/invalid input.
            var toggle = p.findByRoleAndName(SemanticRole.BUTTON, "Toggle input mode");
            assertNotNull(toggle);
            p.click(toggle);
            drain(p);
            assertEquals(M3DatePickerInputMode.INPUT, picker.inputMode());
            assertTrue(picker.isInputValid());
            var input = find(root, TextInput.class);
            assertNotNull(input);
            input.requestText("2026-09-30");
            drain(p);
            assertFalse(picker.isInputValid());
            input.requestText("2026-10-20");
            drain(p);
            assertTrue(picker.isInputValid());
            assertEquals(LocalDate.of(2026, 10, 20), selected.peek());
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
            assertEquals(0, p.runtime().activeTickers());
        }

        // Modal range picker with OK disabled on inverted range.
        var dark = Material3Theme.dark();
        try (var pModal = platform(600f, 700f, dark)) {
            var open = Signal.ofBoolean(true);
            var range = Signal.of(new DateRange(LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 14)));
            var committed = new AtomicReference<@Nullable DateRange>();
            var root = M3DatePicker.rangeModal(open, open::set, range, committed::set)
                    .initialInputMode(M3DatePickerInputMode.INPUT)
                    .materialize();
            pModal.mount(root, env(dark));
            pModal.advanceTime(Duration.ofMillis(400));
            var okBtn = findButton(root, "OK");
            assertNotNull(okBtn);
            assertFalse(okBtn.isDisabled());
            var inputs = new ArrayList<TextInput>();
            collect(root, TextInput.class, inputs);
            assertEquals(2, inputs.size());
            inputs.get(1).requestText("2026-10-05");
            drain(pModal);
            assertTrue(okBtn.isDisabled());
            inputs.get(1).requestText("2026-10-18");
            drain(pModal);
            assertFalse(okBtn.isDisabled());
            var okNode = pModal.findByRoleAndName(SemanticRole.BUTTON, "OK");
            assertNotNull(okNode);
            pModal.click(okNode);
            drain(pModal);
            assertEquals(new DateRange(LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 18)), committed.get());
            assertFalse(open.peek());
        }

        // Docked mode opens popover and renders cleanly.
        try (var pDocked = platform(500f, 600f, light)) {
            var dVal = Signal.of(LocalDate.of(2026, 10, 14));
            var root = BoxWidget.create().style(s -> s.paddingInline(20f).paddingBlock(20f))
                    .child(M3DatePicker.docked(dVal, dVal::set).materialize());
            pDocked.mount(root, env(light));
            drain(pDocked);
            var docked = find(root, M3DatePickerWidget.class);
            assertNotNull(docked);
            assertFalse(docked.isDockedOpen());
            pDocked.click(80f, 48f);
            pDocked.advanceTime(Duration.ofMillis(900));
            assertTrue(docked.isDockedOpen());
            assertTrue(pDocked.renderPixels(SceneRenderResources.EMPTY).width() > 0);
            assertEquals(0, pDocked.runtime().activeTickers());
        }
    }

    @Test void timePickerDialAutoAdvancesValidatesInputAndSupportsRotary() {
        var light = Material3Theme.light();
        try (var p = platform(500f, 600f, light)) {
            var time = Signal.of(LocalTime.of(9, 15));
            var root = M3TimePicker.inline(time, time::set)
                    .format(M3TimeFormat.HOUR_24)
                    .materialize();
            p.mount(root, env(light));
            drain(p);
            var picker = find(root, M3TimePickerWidget.class);
            assertNotNull(picker);
            assertNotNull(picker.dial());
            assertEquals(M3TimeUnit.HOUR, picker.activeUnit());

            // Click 6 o'clock on inner ring (center y + 68dp -> 18:15).
            var dialNode = p.findByRoleAndName(SemanticRole.SLIDER, "Clock dial");
            assertNotNull(dialNode);
            float cx = dialNode.bounds().centerX();
            float cy = dialNode.bounds().centerY();
            p.click(cx, cy + 68f);
            p.advanceTime(Duration.ofMillis(900));
            assertEquals(18, time.peek().getHour());
            assertEquals(M3TimeUnit.MINUTE, picker.activeUnit());

            // Step via FocusEditable rotary (+1 -> 16).
            assertTrue(picker.stepDial(1));
            p.advanceTime(Duration.ofMillis(900));
            assertEquals(16, time.peek().getMinute());
            assertEquals(0, p.runtime().activeTickers());
        }

        // Modal 24h + Input mode rejects 25 / 70 and commits valid value on OK, discards on Cancel.
        var dark = Material3Theme.dark();
        try (var pModal = platform(500f, 600f, dark)) {
            var open = Signal.ofBoolean(true);
            var modalTime = Signal.of(LocalTime.of(7, 30));
            var committed = new AtomicReference<@Nullable LocalTime>();
            var root = M3TimePicker.modal(open, open::set, modalTime, committed::set)
                    .format(M3TimeFormat.HOUR_24)
                    .initialInputMode(M3TimePickerInputMode.INPUT)
                    .materialize();
            pModal.mount(root, env(dark));
            pModal.advanceTime(Duration.ofMillis(400));
            var okBtn = findButton(root, "OK");
            var cancelBtn = findButton(root, "Cancel");
            assertNotNull(okBtn);
            assertNotNull(cancelBtn);
            var inputs = new ArrayList<TextInput>();
            collect(root, TextInput.class, inputs);
            assertEquals(2, inputs.size());

            inputs.get(0).requestText("25");
            drain(pModal);
            assertTrue(okBtn.isDisabled());
            inputs.get(0).requestText("14");
            inputs.get(1).requestText("70");
            drain(pModal);
            assertTrue(okBtn.isDisabled());
            inputs.get(1).requestText("45");
            drain(pModal);
            assertFalse(okBtn.isDisabled());
            var okNode = pModal.findByRoleAndName(SemanticRole.BUTTON, "OK");
            assertNotNull(okNode);
            pModal.click(okNode);
            drain(pModal);
            assertEquals(LocalTime.of(14, 45), committed.get());
            assertFalse(open.peek());

            // Cancel discards edits.
            committed.set(null);
            open.set(true);
            pModal.advanceTime(Duration.ofMillis(400));
            var inputs2 = new ArrayList<TextInput>();
            collect(root, TextInput.class, inputs2);
            inputs2.get(0).requestText("20");
            drain(pModal);
            var cancel2 = findButton(root, "Cancel");
            assertNotNull(cancel2);
            var cancelNode = pModal.findByRoleAndName(SemanticRole.BUTTON, "Cancel");
            assertNotNull(cancelNode);
            pModal.click(cancelNode);
            drain(pModal);
            assertNull(committed.get());
            assertFalse(open.peek());

            assertTrue(pModal.renderPixels(SceneRenderResources.EMPTY).width() > 0);
            assertEquals(0, pModal.runtime().activeTickers());
        }
    }
}
