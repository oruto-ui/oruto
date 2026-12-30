package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.undo.UndoCommand;
import org.glavo.oruto.core.undo.UndoGroup;
import org.glavo.oruto.core.undo.UndoStack;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link UndoStack} merging, nested macros, clean state, history limits, and {@link UndoGroup} focus binding.
@NotNullByDefault
final class UndoStackAndGroupTest {
    /// Mergeable delta command used to verify coalescing and obsolete-entry removal.
    @NotNullByDefault
    private static final class NudgeCommand implements UndoCommand {
        /// Mutable target coordinate holder.
        private final int[] target;
        /// Accumulated delta.
        private int delta;

        /// Creates a nudge command.
        NudgeCommand(int[] target, int delta) {
            this.target = target;
            this.delta = delta;
        }

        @Override public String label() { return "Nudge"; }
        @Override public void redo() { target[0] += delta; }
        @Override public void undo() { target[0] -= delta; }
        @Override public int mergeId() { return 42; }

        @Override public boolean mergeWith(UndoCommand next) {
            if (next instanceof NudgeCommand other) {
                delta += other.delta;
                return true;
            }
            return false;
        }

        @Override public boolean isObsolete() { return delta == 0; }
    }

    /// Tests push/undo/redo, redo tail truncation, pushApplied, and clean checkpoint restoration.
    @Test void basicLifecycleAndCleanState() {
        var stack = new UndoStack();
        int[] value = {0};
        assertTrue(stack.isClean());
        assertFalse(stack.canUndo());
        assertFalse(stack.canRedo());

        stack.push(UndoCommand.of("Add 5", () -> value[0] += 5, () -> value[0] -= 5));
        assertEquals(5, value[0]);
        assertFalse(stack.isClean());
        assertEquals("Add 5", stack.undoTextSignal().peek());

        stack.setClean();
        assertTrue(stack.isClean());

        value[0] += 10;
        stack.pushApplied(UndoCommand.of("Add 10", () -> value[0] += 10, () -> value[0] -= 10));
        assertEquals(15, value[0], "pushApplied must not re-run redo");
        assertFalse(stack.isClean());

        assertTrue(stack.undo());
        assertEquals(5, value[0]);
        assertTrue(stack.isClean(), "Undoing back to saved checkpoint must restore clean");
        assertEquals("Add 10", stack.redoTextSignal().peek());

        assertTrue(stack.redo());
        assertEquals(15, value[0]);

        // Truncate redo tail past clean checkpoint.
        assertTrue(stack.undo());
        assertTrue(stack.undo());
        assertEquals(0, value[0]);
        stack.push(UndoCommand.of("Replace", () -> value[0] = 99, () -> value[0] = 0));
        assertEquals(99, value[0]);
        assertFalse(stack.canRedo());
        assertFalse(stack.isClean());
    }

    /// Tests consecutive merging, clean-checkpoint merge barrier, and obsolete no-op popping.
    @Test void mergingRespectsCleanBarrierAndObsolete() {
        var stack = new UndoStack();
        int[] x = {0};

        stack.push(new NudgeCommand(x, 3));
        stack.push(new NudgeCommand(x, 7));
        assertEquals(10, x[0]);
        assertEquals(1, stack.count());

        // Never merge across clean checkpoint.
        stack.setClean();
        stack.push(new NudgeCommand(x, 5));
        assertEquals(15, x[0]);
        assertEquals(2, stack.count());

        // Cancel out the second entry -> becomes obsolete and pops cleanly.
        stack.push(new NudgeCommand(x, -5));
        assertEquals(10, x[0]);
        assertEquals(1, stack.count());
        assertTrue(stack.isClean(), "Popping obsolete command back to clean index restores clean");
    }

    /// Tests nested atomic macros, empty macro omission, exception safety, and undoLimit eviction.
    @Test void macrosAndUndoLimit() {
        var stack = new UndoStack();
        int[] v = {0};

        try (var _ = stack.macro("Empty")) {
            // No commands pushed.
        }
        assertEquals(0, stack.count());

        try (var _ = stack.macro("Outer")) {
            stack.push(UndoCommand.of("Step 1", () -> v[0] += 1, () -> v[0] -= 1));
            try (var _ = stack.macro("Inner")) {
                stack.push(UndoCommand.of("Step 2", () -> v[0] *= 10, () -> v[0] /= 10));
            }
        }
        assertEquals(1, stack.count());
        assertEquals(10, v[0]);
        assertEquals("Outer", stack.undoTextSignal().peek());
        assertTrue(stack.undo());
        assertEquals(0, v[0]);
        assertTrue(stack.redo());
        assertEquals(10, v[0]);

        // Exception inside macro closes cleanly without leaving macro open.
        assertThrows(IllegalStateException.class, () -> {
            try (var _ = stack.macro("Failing")) {
                stack.push(UndoCommand.of("Boom", () -> {
                    throw new IllegalStateException("fail");
                }, () -> {}));
            }
        });
        assertTrue(stack.canUndo(), "Stack must not remain stuck in an open macro after exception");

        // Enforce undoLimit eviction and cleanIndex invalidation.
        stack.clear();
        stack.setUndoLimit(3);
        stack.push(UndoCommand.of("A", () -> {}, () -> {}));
        stack.setClean();
        stack.push(UndoCommand.of("B", () -> {}, () -> {}));
        stack.push(UndoCommand.of("C", () -> {}, () -> {}));
        stack.push(UndoCommand.of("D", () -> {}, () -> {}));
        assertEquals(3, stack.count());
        assertEquals(3, stack.index());
        assertEquals("B", stack.command(0).label());
        assertFalse(stack.isClean());
    }

    /// Tests UndoGroup multiplexed signals reacting to FocusedValues switches.
    @Test void undoGroupFollowsFocusedValue() {
        var stackA = new UndoStack();
        var stackB = new UndoStack();
        int[] a = {0}, b = {0};
        stackA.push(UndoCommand.of("Edit A", () -> a[0] = 1, () -> a[0] = 0));
        stackB.push(UndoCommand.of("Edit B", () -> b[0] = 2, () -> b[0] = 0));

        var paneA = BoxWidget.create();
        paneA.fixedSize(100, 50);
        paneA.focusable(true);
        paneA.focusedValue(UndoGroup.FOCUSED_STACK, stackA);

        var paneB = BoxWidget.create();
        paneB.fixedSize(100, 50);
        paneB.focusable(true);
        paneB.focusedValue(UndoGroup.FOCUSED_STACK, stackB);

        var group = new UndoGroup();
        var scope = new EffectScope();
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 120), 1f, Color.WHITE);
            ui.mount(ColumnWidget.create().children(paneA, paneB));
            ui.commitFrame(0L);

            group.bindActiveStack(scope, ui.focusManager().focusedValueSignal(UndoGroup.FOCUSED_STACK));

            ui.focusManager().requestFocus(new FocusTarget(paneA, null), false);
            assertEquals("Edit A", group.undoTextSignal().peek());
            assertTrue(group.undo());
            assertEquals(0, a[0]);
            assertEquals(2, b[0]);

            ui.focusManager().requestFocus(new FocusTarget(paneB, null), false);
            assertEquals("Edit B", group.undoTextSignal().peek());
            assertTrue(group.undo());
            assertEquals(0, b[0]);
        } finally {
            scope.close();
        }
    }
}
