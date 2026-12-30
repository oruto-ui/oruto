package org.glavo.oruto.core.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.glavo.oruto.core.input.PointerAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// Multi-contact geometry, ownership transfer and lifetime boundaries on real hit routes.
@NotNullByDefault
final class ScaleGestureRecognizerTest {
    /// Starts with one published surface.
    private static UIRuntime mount(Widget root) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(500, 400), 1, Color.WHITE);
        ui.mount(root);
        ui.commitFrame(0);
        return ui;
    }

    /// Observable callbacks with a monotonic input clock.
    @NotNullByDefault
    private static final class Probe {
        /// Started groups.
        final List<ScaleStartEvent> starts = new ArrayList<>();
        /// Emitted motion samples.
        final List<ScaleUpdateEvent> updates = new ArrayList<>();
        /// Normal and interrupted completions.
        final List<ScaleEndEvent> ends = new ArrayList<>();
        /// Time in nanoseconds.
        long time;

        /// Records all callbacks.
        ScaleGestureRecognizer.Builder builder() {
            return ScaleGestureRecognizer.builder().onStart(starts::add).onUpdate(updates::add).onEnd(ends::add);
        }

        /// Provides a stable touch target.
        Widget target() {
            return BoxWidget.create().size(500, 400).addGestureRecognizer(builder().build());
        }

        /// Dispatches one contact using ids outside the integer cache.
        void send(UIRuntime ui, int id, PointerAction action, float x, float y) {
            time += 10_000_000;
            ui.inputDispatcher().dispatch(new PointerEvent(5000 + id, PointerKind.TOUCH, action,
                    x, y, time, ui.surfaceGeneration(), ui.commitVersion()));
        }

        /// Starts with two contacts 100 logical units apart.
        void pair(UIRuntime ui) {
            send(ui, 1, DOWN, 100, 100);
            send(ui, 2, DOWN, 200, 100);
        }
    }

    /// Initial threshold travel and incremental factors reconstruct the complete transform.
    @Test void pinchAndTranslate() {
        var p = new Probe();
        try (var ui = mount(p.target())) {
            p.pair(ui);
            p.send(ui, 1, MOVE, 95, 100);
            assertTrue(p.starts.isEmpty());
            p.send(ui, 1, MOVE, 50, 100);
            p.send(ui, 2, MOVE, 250, 100);
            assertEquals(1, p.starts.size());
            assertEquals(2, p.starts.getFirst().pointerCount());
            var update = p.updates.getLast();
            assertEquals(150, update.focalPointX());
            assertEquals(100, update.focalPointY());
            assertEquals(2, update.scale());
            assertEquals(2, update.horizontalScale());
            assertEquals(1, update.verticalScale());
            assertEquals(2, p.updates.getFirst().scaleDelta() * update.scaleDelta(), 1e-6);
            p.send(ui, 1, MOVE, 70, 130);
            p.send(ui, 2, MOVE, 270, 130);
            assertEquals(2, p.updates.getLast().scale(), 1e-6);
            assertEquals(20, p.updates.stream().mapToDouble(ScaleUpdateEvent::focalDeltaX).sum());
            assertEquals(30, p.updates.stream().mapToDouble(ScaleUpdateEvent::focalDeltaY).sum());
            assertEquals(0, p.updates.getLast().rotationRadians(), 1e-6);
        }
    }

    /// Clockwise turns through the branch cut remain continuous.
    @Test void rotation() {
        var p = new Probe();
        try (var ui = mount(p.target())) {
            p.send(ui, 1, DOWN, 200, 200);
            p.send(ui, 2, DOWN, 300, 200);
            p.send(ui, 2, MOVE, 200, 300);
            assertEquals(Math.PI / 2, p.updates.getLast().rotationRadians(), 1e-6);
            p.send(ui, 2, MOVE, 100, 201);
            p.send(ui, 2, MOVE, 100, 199);
            var seam = p.updates.getLast();
            assertEquals(2 * Math.atan(0.01), seam.rotationDeltaRadians(), 1e-6);
            assertTrue(seam.rotationRadians() > Math.PI);
            p.send(ui, 2, MOVE, 200, 100);
            p.send(ui, 2, MOVE, 300, 200);
            assertEquals(2 * Math.PI, p.updates.getLast().rotationRadians(), 1e-6);
        }
    }

    /// A third finger joins and leaves without contributing synthetic movement.
    @Test void reanchor() {
        var p = new Probe();
        try (var ui = mount(p.target())) {
            p.pair(ui);
            p.send(ui, 2, MOVE, 250, 100);
            p.send(ui, 3, DOWN, 400, 250);
            p.send(ui, 3, MOVE, 400, 250);
            assertEquals(3, p.updates.getLast().pointerCount());
            p.send(ui, 3, UP, 400, 250);
            p.send(ui, 2, UP, 250, 100);
            p.send(ui, 1, MOVE, 100, 100);
            assertEquals(1, p.updates.getLast().pointerCount());
            for (var update : p.updates.subList(1, p.updates.size())) {
                assertEquals(1.5f, update.scale());
                assertEquals(1, update.scaleDelta());
                assertEquals(0, update.rotationDeltaRadians());
                assertEquals(0, update.focalDeltaX());
                assertEquals(0, update.focalDeltaY());
            }
            p.send(ui, 1, MOVE, 112, 100);
            assertEquals(12, p.updates.getLast().focalDeltaX());
            p.send(ui, 1, UP, 112, 100);
            assertEquals(1, p.ends.size());
            assertFalse(p.ends.getFirst().cancelled());
            assertTrue(p.ends.getFirst().focalVelocityX() > 0);
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// Ending below quorum releases all winning handles and reports the final segment.
    @Test void quorum() {
        var p = new Probe();
        try (var ui = mount(BoxWidget.create().addGestureRecognizer(p.builder().continueOnSinglePointer(false).build()))) {
            p.pair(ui);
            p.send(ui, 2, MOVE, 250, 100);
            p.send(ui, 2, UP, 250, 100);
            assertEquals(1, p.ends.size());
            assertEquals(1, p.ends.getFirst().remainingPointerCount());
            assertFalse(p.ends.getFirst().cancelled());
            assertTrue(p.ends.getFirst().scaleVelocity() > 0);
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// All contacts retire as a unit when one contact or the mount becomes invalid.
    @Test void interruption() {
        for (int reason = 0; reason < 6; reason++) {
            var p = new Probe();
            var child = p.target();
            var parent = StackWidget.create().children(child);
            try (var ui = mount(parent)) {
                p.pair(ui);
                p.send(ui, 2, MOVE, 250, 100);
                switch (reason) {
                    case 0 -> p.send(ui, 2, CANCEL, 250, 100);
                    case 1 -> ui.inputDispatcher().cancelAllInteractions();
                    case 2 -> parent.children(BoxWidget.create());
                    case 3 -> ui.replaceSurface();
                    case 4 -> parent.disabled(true);
                    case 5 -> parent.children(child, BoxWidget.create().size(500, 400).hitTestPolicy(HitTestPolicy.MODAL_BARRIER));
                }
                ui.commitFrame(p.time);
                assertEquals(1, p.ends.size(), "Reason " + reason);
                assertTrue(p.ends.getFirst().cancelled());
                assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
                p.send(ui, 1, MOVE, 70, 100);
                assertEquals(1, p.updates.size());
                assertEquals(1, p.ends.size());
            }
        }
    }

    /// Cancellation from a losing recognizer must not publish a partially won group.
    @Test void interruptedClaim() {
        var p = new Probe();
        var target = p.target();
        try (var ui = mount(target)) {
            var manager = ui.inputDispatcher().gestureArena();
            target.addGestureRecognizer(TapGestureRecognizer.builder().onTapDown(e -> {})
                    .onTapCancel(e -> {
                        if (e.pointerId() == 5001) manager.cancelPointer(5002);
                    }).build());
            p.pair(ui);
            p.send(ui, 2, MOVE, 250, 100);
            assertTrue(p.starts.isEmpty());
            assertTrue(p.ends.isEmpty());
            assertFalse(manager.hasAnyActiveArena());
        }
    }

    /// A start predicate may invalidate one of the contacts before returning.
    @Test void invalidatedBeforeClaim() {
        var p = new Probe();
        var target = BoxWidget.create().size(500, 400);
        target.addGestureRecognizer(p.builder().canStart(e -> {
            target.runtime().inputDispatcher().gestureArena().cancelPointer(5001);
            return true;
        }).build());
        try (var ui = mount(target)) {
            p.pair(ui);
            p.send(ui, 2, MOVE, 250, 100);
            assertTrue(p.starts.isEmpty());
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// A shared recognizer never combines fingers on different mounted owners.
    @Test void independentOwners() {
        var p = new Probe();
        var scale = p.builder().build();
        var left = BoxWidget.create().size(250, 400).addGestureRecognizer(scale);
        var right = BoxWidget.create().size(250, 400).addGestureRecognizer(scale);
        try (var ui = mount(RowWidget.create().children(left, right))) {
            p.send(ui, 1, DOWN, 50, 100);
            p.send(ui, 2, DOWN, 300, 100);
            p.send(ui, 1, MOVE, 75, 100);
            assertTrue(p.starts.isEmpty());
            p.send(ui, 3, DOWN, 175, 100);
            p.send(ui, 4, DOWN, 400, 100);
            p.send(ui, 3, MOVE, 225, 100);
            p.send(ui, 4, MOVE, 450, 100);
            assertEquals(2, p.starts.size());
            assertSame(left, p.starts.getFirst().owner());
            assertSame(right, p.starts.getLast().owner());
            p.send(ui, 3, CANCEL, 225, 100);
            assertEquals(1, p.ends.size());
            p.send(ui, 4, MOVE, 460, 100);
            assertSame(right, p.updates.getLast().owner());
            assertEquals(1.6, p.updates.getLast().scale(), 1e-6);
        }
    }

    /// Native trackpad transforms hit the current location independently of mouse capture.
    @Test void nativeCaptureBypass() {
        var actions = new ArrayList<PointerAction>();
        var left = BoxWidget.create().size(250, 400).hitTestPolicy(HitTestPolicy.OPAQUE);
        var right = BoxWidget.create().size(250, 400).onPointer(EventPhase.AT_TARGET, cx -> actions.add(cx.event().action()));
        try (var ui = mount(RowWidget.create().children(left, right))) {
            var input = ui.inputDispatcher();
            input.setPointerCapture(1, left, null);
            for (var action : List.of(MAGNIFY, ROTATE)) {
                input.dispatch(new PointerEvent(1, PointerKind.MOUSE, action, 350, 50,
                        1, ui.surfaceGeneration(), ui.commitVersion()).withGestureValues(1.2f, 0.5f));
            }
            assertEquals(List.of(MAGNIFY, ROTATE), actions);
            assertSame(left, java.util.Objects.requireNonNull(input.capturedTarget(1)).widget());
        }
    }

    /// A normal drag never surrenders to another contact.
    @Test void protectedDrag() {
        var p = new Probe();
        var moves = new ArrayList<DragUpdateEvent>();
        var child = p.target().addGestureRecognizer(DirectionalDragGestureRecognizer.free().onUpdate(moves::add).build());
        try (var ui = mount(child)) {
            p.send(ui, 1, DOWN, 100, 100);
            p.send(ui, 1, MOVE, 125, 100);
            p.send(ui, 2, DOWN, 200, 100);
            p.send(ui, 2, MOVE, 250, 100);
            p.send(ui, 1, MOVE, 130, 100);
            assertTrue(p.starts.isEmpty());
            assertEquals(1, moves.size());
            assertEquals(5001, moves.getFirst().pointerId());
        }
    }

    /// A consenting child captures a single contact before its parent starts scaling.
    @NotNullByDefault
    private static final class Cooperative implements GestureRecognizer {
        /// Number of times the old winner was retired.
        int ended;

        /// Explicitly permits a combined gesture.
        @Override public boolean allowsMultiPointerTakeover() { return true; }

        /// Waits for movement.
        @Override public void onArenaEnter(GestureArenaEntry entry, PointerEvent down) {}

        /// Claims a one-finger drag.
        @Override public void onPointerEvent(GestureArenaEntry entry, PointerEvent event) {
            if (event.action() == MOVE) entry.resolve(GestureDisposition.ACCEPTED);
        }

        /// Captures the original stream.
        @Override public void onAccepted(GestureArenaEntry entry) {
            entry.owner().runtime().inputDispatcher().setPointerCapture(entry.pointerId(), entry.owner(), null);
        }

        /// An unclaimed secondary finger has no state.
        @Override public void onRejected(GestureArenaEntry entry) {}

        /// Old handles must be inert during the handoff.
        @Override public void onEnded(GestureArenaEntry entry) {
            assertFalse(entry.isActive());
            ended++;
        }
    }

    /// A veto preserves the old owner. An upgrade starts at its current location.
    @Test void takeover() {
        for (boolean allow : List.of(false, true)) {
            var p = new Probe();
            var drag = new Cooperative();
            var child = BoxWidget.create().size(500, 400).addGestureRecognizer(drag);
            var parent = StackWidget.create().children(child).addGestureRecognizer(p.builder().canStart(e -> allow).build());
            try (var ui = mount(parent)) {
                p.send(ui, 1, DOWN, 100, 100);
                p.send(ui, 1, MOVE, 130, 100);
                assertNotNull(ui.inputDispatcher().capturedTarget(5001));
                p.send(ui, 2, DOWN, 230, 100);
                if (!allow) {
                    assertEquals(0, drag.ended);
                    assertNotNull(ui.inputDispatcher().capturedTarget(5001));
                    assertTrue(p.starts.isEmpty());
                    continue;
                }
                assertEquals(1, drag.ended);
                assertNull(ui.inputDispatcher().capturedTarget(5001));
                assertEquals(180, p.starts.getFirst().focalPointX());
                p.send(ui, 1, MOVE, 110, 100);
                p.send(ui, 2, MOVE, 260, 100);
                assertEquals(1.5f, p.updates.getLast().scale());
                assertEquals(1, p.starts.size());
                p.send(ui, 1, UP, 110, 100);
                p.send(ui, 2, UP, 260, 100);
                assertEquals(1, p.ends.size());
                assertEquals(1, drag.ended);
                assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
            }
        }
    }

    /// Quorum and thresholds reject invalid configurations and support single-contact pan.
    @Test void singleContact() {
        assertThrows(IllegalArgumentException.class, () -> ScaleGestureRecognizer.builder().minPointers(0));
        assertThrows(IllegalArgumentException.class, () -> ScaleGestureRecognizer.builder().rotationSlopRadians(Float.NaN));
        var p = new Probe();
        try (var ui = mount(BoxWidget.create().addGestureRecognizer(p.builder().minPointers(1).build()))) {
            p.send(ui, 1, DOWN, 100, 100);
            p.send(ui, 1, MOVE, 120, 90);
            assertEquals(1, p.updates.getFirst().pointerCount());
            assertEquals(1, p.updates.getFirst().scaleDelta());
            assertEquals(20, p.updates.getFirst().focalDeltaX());
            p.send(ui, 1, UP, 120, 90);
        }
    }
}
