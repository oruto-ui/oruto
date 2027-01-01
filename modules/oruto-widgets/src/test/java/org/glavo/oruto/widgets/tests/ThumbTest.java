package org.glavo.oruto.widgets.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusPolicy;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.DragDeltaEvent;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.LogicalKey;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.interaction.DragInteraction;
import org.glavo.oruto.core.interaction.Interaction;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.Thumb;
import org.glavo.oruto.widgets.ThumbWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link ThumbWidget} and declarative {@link Thumb}.
@NotNullByDefault
final class ThumbTest {
    /// Verifies drag deltas, Escape rollback, interaction emission, and KEYBOARD_ONLY focus preservation.
    @Test void dragsRollsBackOnEscapeAndPreservesEditorFocus() {
        var starts = new AtomicInteger();
        var deltas = new ArrayList<DragDeltaEvent>();
        var ends = new ArrayList<DragDeltaEvent>();
        var interactions = new ArrayList<Interaction>();
        var source = MutableInteractionSource.create();
        var editor = TextInput.create();

        var thumb = Thumb.create()
                .size(20f, 16f)
                .cursor(CursorShape.RESIZE_EW)
                .focusPolicy(FocusPolicy.KEYBOARD_ONLY)
                .interactionSource(source)
                .onDragStart(starts::incrementAndGet)
                .onDragDelta(deltas::add)
                .onDragEnd(ends::add)
                .materialize();
        assertInstanceOf(ThumbWidget.class, thumb);
        assertEquals(CursorShape.RESIZE_EW, ((ThumbWidget) thumb).cursor());

        var root = ColumnWidget.create().gap(8).children(editor, thumb);
        try (var host = HeadlessTestPlatform.create(new Size(320, 200), 1, Color.WHITE)) {
            host.mount(root);
            source.subscribe(root.activeScope(), interactions::add);
            var ui = host.runtime();
            var fm = ui.focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(editor), FocusOrigin.KEYBOARD));

            var bounds = Objects.requireNonNull(ui.lastHitTestSnapshot().entry(thumb, null)).worldBounds();
            float sx = bounds.centerX();
            float sy = bounds.centerY();

            // Drag +30px horizontally without stealing focus from editor.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    sx, sy, 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, starts.get());
            assertEquals(new FocusTarget(editor), fm.currentFocus());

            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.MOVE,
                    sx + 12f, sy + 2f, 2_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.MOVE,
                    sx + 30f, sy + 5f, 3_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(2, deltas.size());
            assertEquals(12f, deltas.get(0).deltaX(), 0.01f);
            assertEquals(18f, deltas.get(1).deltaX(), 0.01f);
            assertEquals(30f, deltas.get(1).totalDeltaX(), 0.01f);
            assertEquals(5f, deltas.get(1).totalDeltaY(), 0.01f);

            // Escape cancels the drag even while editor retains focus.
            assertTrue(ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE,
                    LogicalKey.named(PhysicalKey.ESCAPE), null, false, null, 0, 4_000_000L)));
            assertEquals(1, ends.size());
            assertTrue(ends.getFirst().cancelled());
            assertEquals(30f, ends.getFirst().totalDeltaX(), 0.01f);
            assertEquals(5f, ends.getFirst().totalDeltaY(), 0.01f);
            assertNull(ui.inputDispatcher().capturedTarget(1));
            assertEquals(new FocusTarget(editor), fm.currentFocus());
            assertEquals(2, interactions.size());
            assertInstanceOf(DragInteraction.Start.class, interactions.get(0));
            assertInstanceOf(DragInteraction.Cancel.class, interactions.get(1));

            // Subsequent normal drag completes with cancelled == false.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    sx, sy, 5_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    sx + 10f, sy, 6_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(2, starts.get());
            assertEquals(2, ends.size());
            assertFalse(ends.get(1).cancelled());
            assertEquals(10f, ends.get(1).totalDeltaX(), 0.01f);
            assertInstanceOf(DragInteraction.Stop.class, interactions.get(3));
        }
    }

    /// Verifies disabled Thumb ignores pointer drag initiation.
    @Test void ignoresDragsWhenDisabled() {
        var enabled = Signal.ofBoolean(false);
        var starts = new AtomicInteger();
        var thumb = ThumbWidget.create()
                .size(20f, 16f)
                .enabled(enabled)
                .onDragStart(starts::incrementAndGet);

        try (var host = HeadlessTestPlatform.create(new Size(120, 80), 1, Color.WHITE)) {
            host.mount(thumb);
            var ui = host.runtime();
            var bounds = Objects.requireNonNull(ui.lastHitTestSnapshot().entry(thumb, null)).worldBounds();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    bounds.centerX(), bounds.centerY(), 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(0, starts.get());
            assertNull(ui.inputDispatcher().capturedTarget(1));

            enabled.set(true);
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    bounds.centerX(), bounds.centerY(), 2_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, starts.get());
        }
    }
}
