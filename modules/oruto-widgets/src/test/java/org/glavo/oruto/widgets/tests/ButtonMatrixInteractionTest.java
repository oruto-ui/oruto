package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 115 roving 2D keyboard navigation, selection modes, touch slide-across,
/// hold-to-repeat zero idle cost, FocusEditable rotary stepping, and declarative repeat materialization.
@NotNullByDefault
final class ButtonMatrixInteractionTest {
    private static Environment env() {
        return Environment.empty()
                .with(Theme.KEY, Themes.light())
                .with(TextWidget.FONTS, TestFonts.chain());
    }

    private static Rect cellBounds(HeadlessTestPlatform h, ButtonMatrixWidget matrix, String id) {
        var part = java.util.Objects.requireNonNull(matrix.partIdOf(id));
        var hits = java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot());
        return hits.entries().stream()
                .filter(e -> e.widget() == matrix && part.equals(e.partId()))
                .findFirst().orElseThrow().worldBounds();
    }

    private static void pointer(HeadlessTestPlatform h, int pointerId, PointerKind kind,
                                PointerAction action, float x, float y, long ts) {
        var hits = java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot());
        h.runtime().inputDispatcher().dispatch(new PointerEvent(
                pointerId, kind, action, x, y, ts, hits.surfaceGeneration(), hits.commitVersion()));
    }

    private static void key(HeadlessTestPlatform h, PhysicalKey key, long ts) {
        h.runtime().inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, key, null, null, false, null, 0, ts));
        h.runtime().inputDispatcher().dispatch(new KeyEvent(KeyAction.UP, key, null, null, false, null, 0, ts + 1));
    }

    @Test
    void rovingSingleTabStopAndSmart2DArrowNavigation() {
        try (var h = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE)) {
            var activated = new ArrayList<String>();
            var matrix = ButtonMatrixWidget.of(
                    ButtonMatrixRow.labels("7", "8", "9"),
                    ButtonMatrixRow.labels("4", "5", "6"),
                    ButtonMatrixRow.of(
                            ButtonMatrixCell.of("0").weight(2f),
                            ButtonMatrixCell.of("."),
                            ButtonMatrixCell.of("dis").disabled(true))
            ).onActivate(activated::add);
            h.mount(matrix, env());

            int tabStops = 0;
            for (String id : List.of("7", "8", "9", "4", "5", "6", "0", ".", "dis")) {
                if (matrix.isTabStop(matrix.partIdOf(id))) tabStops++;
            }
            assertEquals(1, tabStops, "Matrix must expose exactly one roving Tab stop");

            // In a 2:1:1 weighted bottom row with gaps, "5"'s center projects onto "." while "4" projects onto wide "0".
            h.runtime().focusManager().requestFocus(new FocusTarget(matrix, matrix.partIdOf("8")), true);
            key(h, PhysicalKey.DOWN, 10L);
            assertEquals(matrix.partIdOf("5"), h.runtime().focusManager().currentFocus().partId());
            key(h, PhysicalKey.DOWN, 20L);
            assertEquals(matrix.partIdOf("."), h.runtime().focusManager().currentFocus().partId());
            key(h, PhysicalKey.LEFT, 25L);
            assertEquals(matrix.partIdOf("0"), h.runtime().focusManager().currentFocus().partId());
            key(h, PhysicalKey.RIGHT, 30L);
            assertEquals(matrix.partIdOf("."), h.runtime().focusManager().currentFocus().partId());
            key(h, PhysicalKey.RIGHT, 40L);
            assertEquals(matrix.partIdOf("."), h.runtime().focusManager().currentFocus().partId());
            key(h, PhysicalKey.ENTER, 50L);
            assertEquals(List.of("."), activated);

            // FocusEditable rotary stepping advances by +2 enabled cells.
            assertTrue(matrix.supportsEditMode(matrix.partIdOf("7")));
            assertTrue(matrix.handleEditStep(matrix.partIdOf("7"), 2));
            assertEquals(matrix.partIdOf("9"), h.runtime().focusManager().currentFocus().partId());
        }
    }

    @Test
    void selectionModesSingleAndMultipleUpdateStateAndSemantics() {
        try (var h = HeadlessTestPlatform.create(new Size(300, 120), 1f, Color.WHITE)) {
            var single = ButtonMatrixWidget.of(ButtonMatrixRow.labels("a", "b", "c"))
                    .selectionMode(ButtonMatrixSelectionMode.SINGLE);
            h.mount(single, env());
            var ra = cellBounds(h, single, "a");
            var rb = cellBounds(h, single, "b");
            pointer(h, 1, PointerKind.MOUSE, PointerAction.DOWN, ra.centerX(), ra.centerY(), 1L);
            pointer(h, 1, PointerKind.MOUSE, PointerAction.UP, ra.centerX(), ra.centerY(), 2L);
            assertEquals("a", single.selectedId());
            assertEquals(SemanticFlag.CHECKED.mask(), single.semanticFlags(single.partIdOf("a")));

            pointer(h, 1, PointerKind.MOUSE, PointerAction.DOWN, rb.centerX(), rb.centerY(), 3L);
            pointer(h, 1, PointerKind.MOUSE, PointerAction.UP, rb.centerX(), rb.centerY(), 4L);
            assertEquals("b", single.selectedId());
            assertEquals(0, single.semanticFlags(single.partIdOf("a")));
            assertEquals(SemanticFlag.CHECKED.mask(), single.semanticFlags(single.partIdOf("b")));

            var selected = Signal.<Set<String>>of(Set.of());
            var multi = ButtonMatrixWidget.of(ButtonMatrixRow.labels("x", "y"))
                    .selectionMode(ButtonMatrixSelectionMode.MULTIPLE)
                    .checkedIds(selected, selected::set);
            h.mount(multi, env());
            var rx = cellBounds(h, multi, "x");
            var ry = cellBounds(h, multi, "y");
            pointer(h, 2, PointerKind.TOUCH, PointerAction.DOWN, rx.centerX(), rx.centerY(), 5L);
            pointer(h, 2, PointerKind.TOUCH, PointerAction.UP, rx.centerX(), rx.centerY(), 6L);
            pointer(h, 2, PointerKind.TOUCH, PointerAction.DOWN, ry.centerX(), ry.centerY(), 7L);
            pointer(h, 2, PointerKind.TOUCH, PointerAction.UP, ry.centerX(), ry.centerY(), 8L);
            assertEquals(Set.of("x", "y"), selected.peek());
        }
    }

    @Test
    void touchSlideAcrossAndHoldToRepeatRespectZeroIdleCost() {
        try (var h = HeadlessTestPlatform.create(new Size(300, 100), 1f, Color.WHITE)) {
            var hitsLog = new ArrayList<String>();
            var matrix = ButtonMatrixWidget.of(ButtonMatrixRow.of(
                    ButtonMatrixCell.of("1"),
                    ButtonMatrixCell.of("2"),
                    ButtonMatrixCell.of("3"),
                    ButtonMatrixCell.of("bs").repeatable(true)
            )).onActivate(hitsLog::add);
            h.mount(matrix, env());

            // Slide across 1 -> 2 -> 3 and release on 3 -> ONLY "3" fires!
            var r1 = cellBounds(h, matrix, "1");
            var r2 = cellBounds(h, matrix, "2");
            var r3 = cellBounds(h, matrix, "3");
            pointer(h, 10, PointerKind.TOUCH, PointerAction.DOWN, r1.centerX(), r1.centerY(), 10L);
            pointer(h, 10, PointerKind.TOUCH, PointerAction.MOVE, r2.centerX(), r2.centerY(), 20L);
            pointer(h, 10, PointerKind.TOUCH, PointerAction.MOVE, r3.centerX(), r3.centerY(), 30L);
            pointer(h, 10, PointerKind.TOUCH, PointerAction.UP, r3.centerX(), r3.centerY(), 40L);
            assertEquals(List.of("3"), hitsLog);

            // Drag completely outside and release -> fires nothing.
            hitsLog.clear();
            pointer(h, 11, PointerKind.TOUCH, PointerAction.DOWN, r1.centerX(), r1.centerY(), 50L);
            pointer(h, 11, PointerKind.TOUCH, PointerAction.MOVE, 999f, 999f, 60L);
            pointer(h, 11, PointerKind.TOUCH, PointerAction.UP, 999f, 999f, 70L);
            assertTrue(hitsLog.isEmpty());

            // Hold-to-repeat fires immediately on press, then at +420ms, +485ms, +550ms, and stops on release!
            hitsLog.clear();
            var rbs = cellBounds(h, matrix, "bs");
            pointer(h, 12, PointerKind.TOUCH, PointerAction.DOWN, rbs.centerX(), rbs.centerY(), 100L);
            assertEquals(1, hitsLog.size());
            h.advanceTime(java.time.Duration.ofMillis(420));
            assertEquals(2, hitsLog.size());
            h.advanceTime(java.time.Duration.ofMillis(65));
            assertEquals(3, hitsLog.size());
            h.advanceTime(java.time.Duration.ofMillis(65));
            assertEquals(4, hitsLog.size());
            pointer(h, 12, PointerKind.TOUCH, PointerAction.UP, rbs.centerX(), rbs.centerY(), 200L);
            h.advanceTime(java.time.Duration.ofMillis(300));
            assertEquals(4, hitsLog.size());
            assertEquals(Long.MAX_VALUE, h.runtime().nextDeadlineNanos(), "Zero idle deadlines after release");
        }
    }

    @Test
    void declarativeButtonMatrixMaterializesIndependentlyTwice() {
        var spec = ButtonMatrix.of(ButtonMatrixRow.labels("A", "B"))
                .style(ButtonMatrixStyle.CONNECTED)
                .selectionMode(ButtonMatrixSelectionMode.SINGLE)
                .popoverPreview(true);
        var w1 = assertInstanceOf(ButtonMatrixWidget.class, spec.materialize());
        var w2 = assertInstanceOf(ButtonMatrixWidget.class, spec.materialize());
        assertNotSame(w1, w2);
        assertEquals(ButtonMatrixStyle.CONNECTED, w1.style());
        assertEquals(ButtonMatrixSelectionMode.SINGLE, w2.selectionMode());
        assertTrue(w1.popoverPreview());
    }

    /// Disabling an enclosing ancestor blocks programmatic/semantic activation in ButtonMatrixWidget.
    @Test
    void ancestorDisabledBlocksMatrixActions() {
        var hits = new ArrayList<String>();
        var matrix = ButtonMatrixWidget.of(
                ButtonMatrixRow.of(ButtonMatrixCell.of("a", "A"))).onActivate(hits::add);
        var wrapper = org.glavo.oruto.core.widgets.BoxWidget.create().child(matrix);
        wrapper.disabled(true);
        try (var h = HeadlessTestPlatform.create(new Size(240f, 120f), 1f, Color.WHITE)) {
            h.mount(wrapper, env());
            assertFalse(matrix.performAction(matrix.partIdOf("a"),
                    org.glavo.oruto.core.semantics.SemanticAction.CLICK, null));
            assertTrue(hits.isEmpty());
        }
    }
}
