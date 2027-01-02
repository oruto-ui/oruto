package org.glavo.oruto.widgets.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.ScrollPhase;
import org.glavo.oruto.core.input.ScrollSource;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.spi.surface.PointerLockCapability;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.NumberFieldWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests Blender-style horizontal drag scrubbing, {@code Shift} fine precision, {@code Ctrl}/{@code Meta}
/// step snapping, right-click and {@code Escape} rollback, {@link PointerLockCapability} lifecycle and
/// graceful fallback, single {@code onDragCommit}, and bounded range fill fractions on {@link NumberField}.
@NotNullByDefault
final class NumberFieldDragScrubTest {
    /// Configurable mock {@link PointerLockCapability} for deterministic headless testing.
    @NotNullByDefault
    private static final class MockPointerLock implements PointerLockCapability {
        /// Whether requests to lock succeed.
        boolean supported = true;
        /// Current lock status.
        boolean locked;
        /// Counts lock activation requests.
        int lockRequests;
        /// Counts unlock requests.
        int unlockRequests;
        /// Active host revocation listener.
        @Nullable Consumer<Boolean> listener;

        @Override public boolean isPointerLocked() {
            return locked;
        }

        @Override public boolean setPointerLocked(boolean next) {
            if (next) {
                lockRequests++;
                if (!supported) return false;
                locked = true;
                if (listener != null) listener.accept(true);
                return true;
            }
            unlockRequests++;
            locked = false;
            if (listener != null) listener.accept(false);
            return true;
        }

        @Override public void setPointerLockListener(@Nullable Consumer<Boolean> listener) {
            this.listener = listener;
        }

        /// Simulates OS/compositor revoking pointer lock mid-drag.
        void revokeFromHost() {
            locked = false;
            if (listener != null) listener.accept(false);
        }
    }

    /// Creates a mouse pointer event matching {@code ui}'s generation and commit version.
    private static PointerEvent mouse(UIRuntime ui, PointerAction action, float x, float y, int button,
                                      int buttonsMask, int mods, float relDx, long time) {
        return new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, action,
                x, y, action == PointerAction.DOWN ? 1f : 0f, 0f, 0f,
                ScrollSource.UNKNOWN, ScrollPhase.NONE, false, false,
                button, buttonsMask, mods, time, ui.surfaceGeneration(), ui.commitVersion(), 0L, 0L, 1f, 0f,
                0f, 0f, 0f, relDx, 0f);
    }

    /// Dispatches a key-down event.
    private static void pressKey(UIRuntime ui, PhysicalKey key) {
        ui.inputDispatcher().dispatchConsumed(
                new KeyEvent(KeyAction.DOWN, key, null, null, false, null, 0, 100L));
    }

    /// Returns the horizontal center of the inner input area to avoid stepper buttons.
    private static float[] inputCenter(NumberFieldWidget field) {
        var bounds = field.input().boundsInRoot();
        assertNotNull(bounds);
        return new float[]{bounds.x() + bounds.width() * 0.5f, bounds.y() + bounds.height() * 0.5f};
    }

    /// Click with travel below touch slop focuses the text editor normally without scrubbing or committing.
    @Test void shortClickFocusesTextEditorNormally() {
        List<Double> commits = new ArrayList<>();
        var field = NumberFieldWidget.of(25.0)
                .range(0.0, 100.0)
                .dragScrub(true)
                .onDragCommit(commits::add);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240, 48), 1f, Color.WHITE);
            ui.mount(field);
            ui.commitFrame(0L);

            float[] pt = inputCenter(field);
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.DOWN, pt[0], pt[1], 1, 1, 0, 0f, 1L));
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 2f, pt[1], 0, 1, 0, 0f, 2L));
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.UP, pt[0] + 2f, pt[1], 1, 0, 0, 0f, 3L));

            assertFalse(field.isScrubbing());
            assertEquals(25.0, field.value());
            assertTrue(commits.isEmpty());
            assertNotNull(ui.focusManager().currentFocus());
            assertEquals(field.input(), ui.focusManager().currentFocus().widget());
        }
    }

    /// Horizontal drag >= touch slop scrubs smoothly, sets RESIZE_EW cursor, uses pointer lock, and commits once.
    @Test void dragScrubsAcquiresLockAndCommitsOnce() {
        var lock = new MockPointerLock();
        List<Double> changes = new ArrayList<>();
        List<Double> commits = new ArrayList<>();
        var field = NumberFieldWidget.of(50.0)
                .range(0.0, 100.0)
                .step(1.0)
                .dragScrub(true)
                .dragSensitivity(1.0)
                .onChange(changes::add)
                .onDragCommit(commits::add);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240, 48), 1f, Color.WHITE);
            ui.mount(field, Environment.empty().with(Environment.POINTER_LOCK, lock));
            ui.commitFrame(0L);

            float[] pt = inputCenter(field);
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.DOWN, pt[0], pt[1], 1, 1, 0, 0f, 1L));
            assertFalse(field.isScrubbing());

            // Cross 4dp mouse slop.
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 10f, pt[1], 0, 1, 0, 10f, 2L));
            assertTrue(field.isScrubbing());
            assertEquals(CursorShape.RESIZE_EW, field.cursorShape(null, false, true));
            assertTrue(lock.isPointerLocked());
            assertEquals(1, lock.lockRequests);
            assertEquals(60.0, field.value());

            // Pointer-locked relative delta even with unchanged surface X.
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 10f, pt[1], 0, 1, 0, 15f, 3L));
            assertEquals(75.0, field.value());
            assertTrue(commits.isEmpty());

            // Release exits scrubbing, unlocks pointer, and invokes onDragCommit exactly once.
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.UP, pt[0] + 10f, pt[1], 1, 0, 0, 0f, 4L));
            assertFalse(field.isScrubbing());
            assertEquals(CursorShape.DEFAULT, field.cursorShape(null, false, false));
            assertFalse(lock.isPointerLocked());
            assertEquals(List.of(75.0), commits);
            assertEquals(2, changes.size());
        }
    }

    /// Shift applies 0.1x fine precision with zero mid-drag jump when toggled on and off.
    @Test void shiftAppliesPrecisionWithoutMidDragJump() {
        var field = NumberFieldWidget.of(10.0)
                .range(0.0, 100.0)
                .step(0.1)
                .dragScrub(true)
                .dragSensitivity(1.0)
                .dragPointerLock(false);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240, 48), 1f, Color.WHITE);
            ui.mount(field);
            ui.commitFrame(0L);

            float[] pt = inputCenter(field);
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.DOWN, pt[0], pt[1], 1, 1, 0, 0f, 1L));
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 10f, pt[1], 0, 1, 0, 0f, 2L));
            assertEquals(20.0, field.value(), 1e-6);

            // Engage Shift and move +10px -> +1.0 (not +10.0).
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 20f, pt[1], 0, 1, KeyEvent.SHIFT, 0f, 3L));
            assertEquals(21.0, field.value(), 1e-6);

            // Release Shift with zero movement -> zero jump.
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 20f, pt[1], 0, 1, 0, 0f, 4L));
            assertEquals(21.0, field.value(), 1e-6);

            // Resume normal drag +5px -> +5.0.
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 25f, pt[1], 0, 1, 0, 0f, 5L));
            assertEquals(26.0, field.value(), 1e-6);
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.UP, pt[0] + 25f, pt[1], 1, 0, 0, 0f, 6L));
        }
    }

    /// Ctrl/Meta snaps value to nearest multiple of step (or step * 10 when step < 1).
    @Test void ctrlSnapsToStepMultiples() {
        var field = NumberFieldWidget.of(10.0)
                .range(0.0, 100.0)
                .step(0.5) // < 1 so snap unit is 0.5 * 10 = 5.0
                .dragScrub(true)
                .dragSensitivity(1.0)
                .dragPointerLock(false);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240, 48), 1f, Color.WHITE);
            ui.mount(field);
            ui.commitFrame(0L);

            float[] pt = inputCenter(field);
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.DOWN, pt[0], pt[1], 1, 1, 0, 0f, 1L));
            // Move +7px with Ctrl -> raw 17.0 snaps to 15.0 (nearest multiple of 5.0).
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 7f, pt[1], 0, 1, KeyEvent.CTRL, 0f, 2L));
            assertEquals(15.0, field.value(), 1e-6);

            // Move to +8px with Ctrl -> raw 18.0 snaps to 20.0.
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 8f, pt[1], 0, 1, KeyEvent.CTRL, 0f, 3L));
            assertEquals(20.0, field.value(), 1e-6);
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.UP, pt[0] + 8f, pt[1], 1, 0, 0, 0f, 4L));
        }
    }

    /// Right-click and Escape during scrubbing restore preDragValue, unlock pointer, and skip onDragCommit.
    @Test void rightClickAndEscapeRollbackAndSkipCommit() {
        var lock = new MockPointerLock();
        List<Double> changes = new ArrayList<>();
        List<Double> commits = new ArrayList<>();
        var field = NumberFieldWidget.of(30.0)
                .range(0.0, 100.0)
                .dragScrub(true)
                .dragSensitivity(1.0)
                .onChange(changes::add)
                .onDragCommit(commits::add);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240, 48), 1f, Color.WHITE);
            ui.mount(field, Environment.empty().with(Environment.POINTER_LOCK, lock));
            ui.commitFrame(0L);

            float[] pt = inputCenter(field);
            // Right-click cancel.
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.DOWN, pt[0], pt[1], 1, 1, 0, 0f, 1L));
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 20f, pt[1], 0, 1, 0, 20f, 2L));
            assertEquals(50.0, field.value());
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.DOWN, pt[0] + 20f, pt[1], 2, 3, 0, 0f, 3L));
            assertFalse(field.isScrubbing());
            assertFalse(lock.isPointerLocked());
            assertEquals(30.0, field.value());
            assertEquals(30.0, changes.getLast());
            assertTrue(commits.isEmpty());

            // Escape cancel (even without prior focus).
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.DOWN, pt[0], pt[1], 1, 1, 0, 0f, 4L));
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 15f, pt[1], 0, 1, 0, 15f, 5L));
            assertEquals(45.0, field.value());
            assertTrue(lock.isPointerLocked());
            pressKey(ui, PhysicalKey.ESCAPE);
            assertFalse(field.isScrubbing());
            assertFalse(lock.isPointerLocked());
            assertEquals(30.0, field.value());
            assertEquals(30.0, changes.getLast());
            assertTrue(commits.isEmpty());
        }
    }

    /// Graceful fallback when pointer lock is unavailable or revoked mid-drag, plus unlock on unmount.
    @Test void pointerLockFallbackRevocationAndUnmountUnlock() {
        var lock = new MockPointerLock();
        lock.supported = false;
        var field = NumberFieldWidget.of(40.0)
                .range(0.0, 100.0)
                .dragScrub(true)
                .dragSensitivity(1.0);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240, 48), 1f, Color.WHITE);
            ui.mount(field, Environment.empty().with(Environment.POINTER_LOCK, lock));
            ui.commitFrame(0L);

            float[] pt = inputCenter(field);
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.DOWN, pt[0], pt[1], 1, 1, 0, 0f, 1L));
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 10f, pt[1], 0, 1, 0, 0f, 2L));
            assertTrue(field.isScrubbing());
            assertFalse(lock.isPointerLocked());
            assertEquals(50.0, field.value());

            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 18f, pt[1], 0, 1, 0, 0f, 3L));
            assertEquals(58.0, field.value());
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.UP, pt[0] + 18f, pt[1], 1, 0, 0, 0f, 4L));

            // Now support lock and revoke it mid-drag.
            lock.supported = true;
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.DOWN, pt[0], pt[1], 1, 1, 0, 0f, 5L));
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 10f, pt[1], 0, 1, 0, 10f, 6L));
            assertTrue(lock.isPointerLocked());
            assertEquals(68.0, field.value());

            lock.revokeFromHost();
            // After revocation, first move re-anchors with no jump, subsequent move uses surface deltas.
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 40f, pt[1], 0, 1, 0, 0f, 7L));
            assertEquals(68.0, field.value());
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 45f, pt[1], 0, 1, 0, 0f, 8L));
            assertEquals(73.0, field.value());
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.UP, pt[0] + 45f, pt[1], 1, 0, 0, 0f, 9L));

            // Start another locked drag and unmount mid-drag -> must unlock cleanly.
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.DOWN, pt[0], pt[1], 1, 1, 0, 0f, 10L));
            ui.inputDispatcher().dispatch(mouse(ui, PointerAction.MOVE, pt[0] + 10f, pt[1], 0, 1, 0, 10f, 11L));
            assertTrue(lock.isPointerLocked());
            ui.unmount();
            ui.commitFrame(12L);
            assertFalse(lock.isPointerLocked());
        }
    }

    /// Bounded range fill fraction stays strictly in [0, 1] and declarative NumberField forwards options.
    @Test void rangeFillFractionAndSpecForwarding() {
        var unbounded = NumberFieldWidget.of(50.0).showRangeFill(true);
        assertFalse(unbounded.hasFiniteRange());
        assertEquals(0.0, unbounded.rangeFillFraction());

        var bounded = NumberFieldWidget.of(25.0).range(0.0, 100.0).showRangeFill(true);
        assertTrue(bounded.hasFiniteRange());
        assertEquals(0.25, bounded.rangeFillFraction(), 1e-9);

        var spec = NumberField.of(50.0)
                .range(0.0, 100.0)
                .dragScrub(true)
                .dragSensitivity(0.25)
                .dragPointerLock(false)
                .showRangeFill(true)
                .onDragCommit(v -> {});
        var widget = assertInstanceOf(NumberFieldWidget.class, spec.materialize());
        assertTrue(widget.isDragScrub());
        assertEquals(0.25, widget.resolvedDragSensitivity(), 1e-9);
        assertFalse(widget.isDragPointerLock());
        assertTrue(widget.showsRangeFill());
        assertEquals(0.5, widget.rangeFillFraction(), 1e-9);
    }
}
