package org.glavo.oruto.widgets.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.widgets.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Routed productivity interactions with no installed font dependency.
@NotNullByDefault
final class ProductivityControlsTest {
    /// Creates an isolated headless window.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(600, 400), 1, Color.WHITE);
    }

    /// Returns the committed physical target.
    private static org.glavo.oruto.base.geometry.Rect bounds(HeadlessTestPlatform app, org.glavo.oruto.core.component.Widget widget) {
        return requireNonNull(requireNonNull(app.runtime().lastHitTestSnapshot()).entry(widget, null)).worldBounds();
    }

    /// Folded matches retain original UTF-16 positions.
    @Test void scoring() {
        assertArrayEquals(new int[]{0, 5}, requireNonNull(FuzzyMatcher.match("Open Graphics", "oG")).indices());
        assertTrue(requireNonNull(FuzzyMatcher.match("Og", "og")).score()
                > requireNonNull(FuzzyMatcher.match("Open Graphics", "og")).score());
        assertTrue(requireNonNull(FuzzyMatcher.match("a-B", "ab")).score()
                > requireNonNull(FuzzyMatcher.match("axb", "ab")).score());
        assertTrue(requireNonNull(FuzzyMatcher.match("xAB", "ab")).score()
                > requireNonNull(FuzzyMatcher.match("xAyb", "ab")).score());
        assertNull(FuzzyMatcher.match("Open", "xo"));
        assertEquals(0, requireNonNull(FuzzyMatcher.matchCommand(CommandItem.of("x", "Open", () -> {})
                .withKeywords("launch"), "lnch")).indices().length);
    }

    /// Grouped options with an unavailable middle row.
    private static @Unmodifiable List<AutocompleteOption<String>> options() {
        return List.of(AutocompleteOption.grouped("a", "Alpha", "First"),
                AutocompleteOption.of("b", "Amber").withDisabled(true), AutocompleteOption.grouped("c", "Azure", "Next"));
    }

    /// Focus remains in the editor while navigating.
    @Test void single() {
        try (var app = host()) {
            var picker = AutocompleteWidget.of(options(), null);
            app.mount(ColumnWidget.create().children(picker));
            var target = new FocusTarget(picker.input());
            assertTrue(app.runtime().focusManager().requestFocus(target, true));
            app.pressKey(A, 0, "a");
            assertTrue(picker.isOpen());
            assertEquals(target, app.runtime().focusManager().currentFocus());
            app.pressKey(DOWN, 0, null);
            app.pressKey(ENTER, 0, null);
            assertEquals(List.of("c"), picker.values());
            assertFalse(picker.isOpen());
            assertEquals("Azure", picker.input().text());
            picker.input().requestText("");
            app.commit();
            app.pressKey(ESCAPE, 0, null);
            assertEquals("Azure", picker.input().text());
            app.pressKey(X, 0, "x");
            app.pressKey(ESCAPE, 0, null);
            assertFalse(picker.isOpen());
            assertEquals("Azure", picker.input().text());
        }
    }

    /// Pointer selection stays in the input. Only explicit clearing resets the committed value.
    @Test void pointerSelection() {
        try (var app = host()) {
            var picker = AutocompleteWidget.of(options(), null);
            app.mount(ColumnWidget.create().children(picker));
            var box = bounds(app, picker.input());
            app.click(box.centerX(), box.centerY());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.LIST_ITEM, "Azure")));
            assertEquals(List.of("c"), picker.values());
            assertEquals(new FocusTarget(picker.input()), app.runtime().focusManager().currentFocus());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Clear")));
            assertTrue(picker.values().isEmpty());
        }
    }

    /// Repeated choices retain the popup and empty backspace removes the last tag.
    @Test void multi() {
        try (var app = host()) {
            var picker = AutocompleteWidget.multi(options(), List.of());
            app.mount(ColumnWidget.create().children(picker));
            app.runtime().focusManager().requestFocus(new FocusTarget(picker.input()), true);
            app.pressKey(DOWN, 0, null);
            app.pressKey(ENTER, 0, null);
            assertTrue(picker.isOpen());
            app.pressKey(DOWN, 0, null);
            app.pressKey(ENTER, 0, null);
            assertEquals(List.of("a", "c"), picker.values());
            app.pressKey(BACKSPACE, 0, null);
            assertEquals(List.of("a"), picker.values());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Remove Alpha")));
            assertTrue(picker.values().isEmpty());
        }
    }

    /// Verifies fresh sessions, shortcuts, execution order and focus restoration.
    @Test void palette() {
        try (var app = host()) {
            var result = new AtomicInteger();
            var palette = CommandPaletteWidget.of(List.of(
                    CommandItem.of("long", "Other great things", () -> result.set(2)),
                    CommandItem.of("open", "Open Graphics", () -> result.set(1))));
            var prior = ActionButtonWidget.of("Launch", palette::open);
            var root = StackWidget.create().children(prior, palette);
            palette.registerShortcut(root);
            app.mount(root);
            app.pressKey(K, KeyEvent.CTRL, null);
            app.commit();
            assertTrue(palette.isOpen());
            assertInstanceOf(TextInput.class, requireNonNull(app.runtime().focusManager().currentFocus()).widget());
            app.pressKey(O, 0, "o");
            app.pressKey(G, 0, "g");
            app.pressKey(ENTER, 0, null);
            app.commit();
            assertEquals(1, result.get());
            assertFalse(palette.isOpen());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Launch")));
            app.commit();
            app.pressKey(O, 0, "o");
            app.pressKey(ESCAPE, 0, null);
            app.commit();
            assertFalse(palette.isOpen());
            assertEquals(new FocusTarget(prior), app.runtime().focusManager().currentFocus());
            app.pressKey(P, KeyEvent.META | KeyEvent.SHIFT, null);
            app.commit();
            app.pressKey(DOWN, 0, null);
            app.pressKey(ENTER, 0, null);
            assertEquals(1, result.get());
        }
    }

    /// Physical RTL and vertical gestures map to the same logical destinations.
    @Test void logicalDrag() {
        for (var mode : WritingMode.values()) try (var app = host()) {
            var closed = new AtomicInteger(-1);
            var target = new AtomicInteger(-1);
            var tabs = TabsWidget.of(List.of(tab(0), tab(1), tab(2)), 0).onClose(closed::set)
                    .onReorder((from, to) -> { assertEquals(0, from); target.set(to); });
            app.mount(tabs, Environment.empty().with(Environment.WRITING_MODE, mode)
                    .with(Environment.TEXT_DIRECTION, mode.isVertical() ? TextDirection.LTR : TextDirection.RTL));
            var start = segment(app, tabs, 0);
            var end = segment(app, tabs, 2);
            if (mode.isVertical()) assertTrue(start.maxY() <= end.y());
            else assertTrue(end.maxX() <= start.x());
            app.drag(start.centerX(), start.centerY(), end.centerX() - (mode.isVertical() ? 0 : 8),
                    end.centerY() + (mode.isVertical() ? 8 : 0), 5, PointerKind.MOUSE);
            assertEquals(2, target.get());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Close Tab 1")));
            assertEquals(1, closed.get());
        }
    }

    /// Creates one workspace item.
    private static TabItem<Integer> tab(int key) {
        return TabItem.closable(key, "Tab " + key, () -> BoxWidget.create().height(60));
    }

    /// Gets the current header bounds.
    private static Rect segment(HeadlessTestPlatform app, TabsWidget<Integer> tabs, int i) {
        return requireNonNull(requireNonNull(app.runtime().lastHitTestSnapshot())
                .entry(tabs.bar(), tabs.bar().part(i))).worldBounds();
    }

    /// Stable keys survive list changes and drag reports final indices.
    @Test void workspace() {
        try (var app = host()) {
            var list = Signal.of(List.of(tab(0), tab(1), tab(2)));
            var selected = Signal.of(0);
            var closed = new AtomicInteger(-1);
            var moves = new ArrayList<Integer>();
            var tabs = TabsWidget.dynamic(list, selected, selected::set).onClose(closed::set)
                    .onAdd(() -> list.set(List.of(tab(0), tab(1), tab(2), tab(3))))
                    .onReorder((a, b) -> { moves.add(a); moves.add(b); });
            app.mount(tabs);
            var first = tabs.bar().part(0);
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Close Tab 1")));
            assertEquals(1, closed.get());
            assertEquals(0, selected.peek());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "New tab")));
            assertEquals(4, tabs.bar().items().size());
            assertSame(first, tabs.bar().part(0));
            var a = segment(app, tabs, 0);
            var b = segment(app, tabs, 2);
            app.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                    PointerAction.DOWN, b.centerX(), b.centerY(), 1, 0, 0, false, 3, 4, 0,
                    1, app.runtime().surfaceGeneration(), app.runtime().commitVersion()));
            assertEquals(2, closed.get());
            app.drag(a.centerX(), a.centerY(), b.centerX() + 10, b.centerY(), 5, PointerKind.MOUSE);
            assertEquals(List.of(0, 2), moves);
            app.drag(b.centerX(), b.centerY(), b.centerX() + 2, b.centerY(), 2, PointerKind.MOUSE);
            assertEquals(2, selected.peek());
            list.set(List.of(tab(1), tab(0)));
            app.commit();
            assertSame(first, tabs.bar().part(1));
        }
    }

    /// Off-screen commands remain accessible through the menu.
    @Test void overflow() {
        try (var app = host()) {
            var selected = Signal.of(0);
            var tabs = TabsWidget.controlled(java.util.stream.IntStream.range(0, 12)
                    .mapToObj(ProductivityControlsTest::tab).toList(), selected, selected::set).scrollable(true);
            app.mount(tabs);
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.MENU, "All tabs")));
            app.pressKey(END, 0, null);
            app.pressKey(ENTER, 0, null);
            app.commit();
            assertEquals(11, selected.peek());
            assertTrue(segment(app, tabs, 11).width() > 30);
        }
    }

    /// Clicking the trailing dropdown chevron toggles the Autocomplete popup.
    @Test void autocompleteChevronToggle() {
        try (var app = host()) {
            var picker = AutocompleteWidget.of(options(), null);
            app.mount(ColumnWidget.create().children(picker));
            var field = bounds(app, picker);
            float chevronX = field.maxX() - 12f;
            float chevronY = field.centerY();
            app.click(chevronX, chevronY);
            app.commit();
            assertTrue(picker.isOpen());
            app.click(chevronX, chevronY);
            app.commit();
            assertFalse(picker.isOpen());
        }
    }
}
