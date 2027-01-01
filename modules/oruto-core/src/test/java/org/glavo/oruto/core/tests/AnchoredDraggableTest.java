package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.interaction.DragInteraction;
import org.glavo.oruto.core.interaction.Interaction;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.scroll.AnchoredDragState;
import org.glavo.oruto.core.scroll.DraggableAnchors;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link DraggableAnchors}, {@link AnchoredDragState}, veto rubber-banding,
/// dynamic anchor recomputation, and {@link WidgetDirectives#anchoredDraggable}.
@NotNullByDefault
final class AnchoredDraggableTest {
    /// Sample three-stop panel state.
    private enum Stop { CLOSED, HALF, FULL }

    /// Creates a baseline environment with in-memory fonts.
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Dispatches a pointer sample against the current snapshot.
    private static void send(HeadlessTestPlatform h, PointerEvent event) {
        h.runtime().inputDispatcher().dispatch(event);
        h.commit();
    }

    /// Simulates a vertical touch drag from {@code y0} to {@code y1}.
    private static void dragVertical(HeadlessTestPlatform h, float x, float y0, float y1, int steps) {
        var hits = h.runtime().lastHitTestSnapshot();
        long gen = hits == null ? 1L : hits.surfaceGeneration();
        long ver = hits == null ? 0L : hits.commitVersion();
        long t = 0L;
        send(h, new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, PointerAction.DOWN,
                x, y0, 1f, 0f, 0f, false, 1, 1, 0, t, gen, ver));
        for (int i = 1; i <= steps; i++) {
            float y = y0 + (y1 - y0) * (i / (float) steps);
            t += 16_000_000L;
            send(h, new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, PointerAction.MOVE,
                    x, y, 1f, 0f, 0f, false, 0, 1, 0, t, gen, ver));
        }
        t += 16_000_000L;
        send(h, new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, PointerAction.UP,
                x, y1, 0f, 0f, 0f, false, 1, 0, 0, t, gen, ver));
    }

    @Test
    void snapsByPositionalAndVelocityThresholdsAndReportsProgress() {
        var anchors = DraggableAnchors.<Stop>builder()
                .at(Stop.CLOSED, 0f)
                .at(Stop.HALF, 200f)
                .at(Stop.FULL, 400f)
                .build();
        var state = new AnchoredDragState<>(Stop.CLOSED);
        state.updateAnchors(anchors);
        assertEquals(0f, state.peekOffset(), 0.01f);
        assertEquals(0f, state.progress(Stop.CLOSED, Stop.HALF), 0.01f);

        // < 50% snaps back to CLOSED.
        state.dragStart();
        state.dispatchRawDelta(80f);
        assertEquals(0.4f, state.progress(Stop.CLOSED, Stop.HALF), 0.01f);
        state.settle(0f);
        assertEquals(Stop.CLOSED, state.peekCurrentValue());

        // >= 50% advances to HALF.
        state.dragStart();
        state.dispatchRawDelta(120f);
        assertEquals(0.6f, state.progress(Stop.CLOSED, Stop.HALF), 0.01f);
        state.settle(0f);
        assertEquals(Stop.HALF, state.peekCurrentValue());
        assertEquals(200f, state.peekOffset(), 0.01f);

        // High velocity advances even after small movement.
        state.dragStart();
        state.dispatchRawDelta(10f);
        state.settle(900f);
        assertEquals(Stop.FULL, state.peekCurrentValue());
        assertEquals(400f, state.peekOffset(), 0.01f);
    }

    @Test
    void vetoAppliesRubberBandAndUpdateAnchorsPreservesLogicalTarget() {
        var allowClose = new AtomicBoolean(false);
        var commits = new AtomicInteger();
        var state = new AnchoredDragState<>(Stop.HALF)
                .confirmValueChange(stop -> stop != Stop.CLOSED || allowClose.get())
                .onTargetCommit(_ -> commits.incrementAndGet());
        state.updateAnchors(DraggableAnchors.<Stop>builder()
                .at(Stop.CLOSED, 0f)
                .at(Stop.HALF, 200f)
                .at(Stop.FULL, 400f)
                .build());

        // Pulling below HALF while CLOSED is vetoed applies 0.25x rubber-band damping and springs back to HALF.
        state.dragStart();
        state.dispatchRawDelta(-100f);
        assertEquals(175f, state.peekOffset(), 0.5f);
        state.settle(-600f);
        assertEquals(Stop.HALF, state.peekCurrentValue());
        assertEquals(200f, state.peekOffset(), 0.5f);

        // Resizing anchors keeps logical Stop.HALF and updates offset with zero spurious commit callbacks.
        int commitsBeforeResize = commits.get();
        state.updateAnchors(DraggableAnchors.<Stop>builder()
                .at(Stop.CLOSED, 0f)
                .at(Stop.HALF, 300f)
                .at(Stop.FULL, 600f)
                .build());
        assertEquals(Stop.HALF, state.peekCurrentValue());
        assertEquals(300f, state.peekOffset(), 0.01f);
        assertEquals(commitsBeforeResize, commits.get());
    }

    @Test
    void directiveEmitsDragInteractionsAndSettlesWithZeroIdleTickers() {
        var state = new AnchoredDragState<>(Stop.CLOSED);
        state.updateAnchors(DraggableAnchors.<Stop>builder()
                .at(Stop.CLOSED, 0f)
                .at(Stop.HALF, 100f)
                .build());
        var source = MutableInteractionSource.create();
        var events = new ArrayList<Interaction>();
        source.subscribe(events::add);

        var target = BoxWidget.create().size(200, 200)
                .use(WidgetDirectives.anchoredDraggable(state, ScrollAxis.VERTICAL, -1f, null, source));

        try (var h = HeadlessTestPlatform.create(new Size(200, 200), 1f, Color.WHITE)) {
            h.mount(target, env());
            dragVertical(h, 100f, 160f, 40f, 5);
            h.advanceTime(Duration.ofMillis(1000));

            assertEquals(Stop.HALF, state.peekCurrentValue());
            assertEquals(100f, state.peekOffset(), 0.5f);
            assertEquals(0, h.runtime().activeTickers());
            assertTrue(events.stream().anyMatch(DragInteraction.Start.class::isInstance));
            assertTrue(events.stream().anyMatch(DragInteraction.Stop.class::isInstance));
            assertFalse(source.peekDragged());
        }

        // Reduced motion snaps immediately with zero active tickers.
        var reducedState = new AnchoredDragState<>(Stop.CLOSED);
        reducedState.updateAnchors(DraggableAnchors.<Stop>builder()
                .at(Stop.CLOSED, 0f)
                .at(Stop.HALF, 100f)
                .build());
        var reducedTarget = BoxWidget.create().size(200, 200)
                .use(WidgetDirectives.anchoredDraggable(reducedState, ScrollAxis.VERTICAL, -1f, null, null));
        try (var h = HeadlessTestPlatform.create(new Size(200, 200), 1f, Color.WHITE)) {
            h.mount(reducedTarget, env().with(Environment.REDUCED_MOTION, true));
            dragVertical(h, 100f, 160f, 40f, 5);
            assertEquals(Stop.HALF, reducedState.peekCurrentValue());
            assertEquals(0, h.runtime().activeTickers());
        }
    }
}
