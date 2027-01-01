package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.widgets.PaginationModel;
import org.glavo.oruto.widgets.PaginationModel.Ellipsis;
import org.glavo.oruto.widgets.PaginationModel.PageNumber;
import org.glavo.oruto.widgets.PaginationWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link PaginationModel} slot collapsing and {@link PaginationWidget} navigation.
@NotNullByDefault
final class PaginationTest {
    private static KeyEvent keyDown(PhysicalKey key) {
        return new KeyEvent(KeyAction.DOWN, key, null, null, false, null, 0, 1L);
    }

    @Test void computeSlotsNeverHidesSinglePageAcrossRange1To50() {
        for (int total = 1; total <= 50; total++) {
            for (int current = 1; current <= total; current++) {
                var slots = PaginationModel.computeSlots(total, current, 1, 1);
                assertFalse(slots.isEmpty(), "Slots must never be empty");
                for (int i = 0; i < slots.size(); i++) {
                    if (slots.get(i) instanceof Ellipsis) {
                        assertTrue(i > 0 && i < slots.size() - 1, "Ellipsis must be interior");
                        int prev = ((PageNumber) slots.get(i - 1)).page();
                        int next = ((PageNumber) slots.get(i + 1)).page();
                        assertTrue(next - prev > 2,
                                "Ellipsis must never hide only 1 page: total=" + total + " current=" + current
                                        + " slots=" + slots);
                    }
                }
                assertEquals(1, ((PageNumber) slots.getFirst()).page());
                assertEquals(total, ((PageNumber) slots.getLast()).page());
                final int cur = current;
                assertTrue(slots.stream().anyMatch(s -> s instanceof PageNumber p && p.page() == cur),
                        "Current page must always appear: total=" + total + " current=" + current);
                assertTrue(slots.size() <= 9,
                        "Expected bounded slot count <= 9 for sibling=1, boundary=1: " + slots);
            }
        }
    }

    @Test void computeSlotsClampsOutOfRangeCurrentAndTotal() {
        var low = PaginationModel.computeSlots(0, -5, 1, 1);
        assertEquals(List.of(new PageNumber(1)), low);
        var high = PaginationModel.computeSlots(5, 99, 1, 1);
        assertEquals(5, high.size());
        assertEquals(new PageNumber(5), high.getLast());
    }

    private static org.glavo.oruto.core.component.Widget findFocusableChild(org.glavo.oruto.core.component.Widget root) {
        var found = findFocusableOrNull(root);
        if (found == null) throw new IllegalStateException("No enabled focusable child");
        return found;
    }

    private static @org.jetbrains.annotations.Nullable org.glavo.oruto.core.component.Widget
    findFocusableOrNull(org.glavo.oruto.core.component.Widget root) {
        for (var child : root.children()) {
            if (child.isFocusable() && !child.isDisabled()) return child;
            var nested = findFocusableOrNull(child);
            if (nested != null) return nested;
        }
        return null;
    }

    @Test void boundaryDisablingPageSizeAndKeyboardRtlNavigationWork() {
        var page = Signal.ofInt(1);
        var pageSize = Signal.ofInt(25);
        var lastSize = new AtomicInteger(25);
        try (var h = HeadlessTestPlatform.create(new Size(640f, 320f), 1f, Color.WHITE)) {
            var pager = PaginationWidget.of(10, page, page::set)
                    .showFirstLast(true)
                    .pageSizeOptions(List.of(10, 25, 50), pageSize, s -> {
                        pageSize.set(s);
                        lastSize.set(s);
                    });
            var root = FlexWidget.create(FlexDirection.ROW).children(pager);
            var env = DefaultWidgetSkins.apply(Theme.from(Environment.empty())).environment()
                    .with(TextWidget.FONTS, TestFonts.chain());
            h.mount(root, env);
            h.commit();

            var prev = h.findByRoleAndName(SemanticRole.BUTTON, "Previous page");
            var first = h.findByRoleAndName(SemanticRole.BUTTON, "First page");
            assertNotNull(prev);
            assertNotNull(first);
            assertFalse(prev.hasFlag(SemanticFlag.ENABLED));
            assertFalse(first.hasFlag(SemanticFlag.ENABLED));

            // Click page 2 and press End / Home / Left / Right.
            var p2 = h.findByRoleAndName(SemanticRole.BUTTON, "Page 2");
            assertNotNull(p2);
            h.click(p2);
            h.commit();
            assertEquals(2, page.peek());

            var p2Btn = findFocusableChild(pager);
            h.runtime().focusManager().requestFocus(new FocusTarget(p2Btn), FocusOrigin.KEYBOARD);
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.END));
            h.commit();
            h.commit();
            assertEquals(10, page.peek());
            assertFalse(h.findByRoleAndName(SemanticRole.BUTTON, "Next page").hasFlag(SemanticFlag.ENABLED));
            assertFalse(h.findByRoleAndName(SemanticRole.BUTTON, "Last page").hasFlag(SemanticFlag.ENABLED));

            h.runtime().focusManager().requestFocus(new FocusTarget(findFocusableChild(pager)), FocusOrigin.KEYBOARD);
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.HOME));
            h.commit();
            h.commit();
            assertEquals(1, page.peek());

            // In RTL, Left advances to next page.
            h.runtime().updateEnvironment(env.with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            h.commit();
            h.commit();
            h.runtime().focusManager().requestFocus(new FocusTarget(findFocusableChild(pager)), FocusOrigin.KEYBOARD);
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.LEFT));
            h.commit();
            h.commit();
            assertEquals(2, page.peek());
            h.runtime().focusManager().requestFocus(new FocusTarget(findFocusableChild(pager)), FocusOrigin.KEYBOARD);
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.RIGHT));
            h.commit();
            h.commit();
            assertEquals(1, page.peek());

            // Page size selector updates callback cleanly.
            var sizeCombo = h.findByRoleAndName(SemanticRole.COMBO_BOX, "Rows per page");
            assertNotNull(sizeCombo);
            h.click(sizeCombo);
            h.commit();
            h.commit();
            var opt50 = h.findAll(n -> n.role() == SemanticRole.LIST_ITEM && n.name().equals("50 / page"));
            assertFalse(opt50.isEmpty(), "Expected popup items: "
                    + h.findAll(n -> n.role() == SemanticRole.LIST_ITEM || n.role() == SemanticRole.MENU_ITEM));
            h.click(opt50.getFirst());
            h.commit();
            assertEquals(50, lastSize.get());
        }
    }
}
