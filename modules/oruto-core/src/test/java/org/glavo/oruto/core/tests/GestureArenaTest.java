package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.dnd.DragStartRequest;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.glavo.oruto.core.input.GestureArenaState.*;
import static org.glavo.oruto.core.input.GestureDisposition.*;
import static org.glavo.oruto.core.input.PointerAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// Arbitration through published routes and real control behaviors.
@NotNullByDefault
final class GestureArenaTest {
    /// Records every participation independently and optionally claims a particular sample.
    @NotNullByDefault
    private static final class Probe implements GestureRecognizer {
        /// Entries in press order.
        final List<GestureArenaEntry> entries = new ArrayList<>();
        /// Samples after enrollment.
        final List<PointerAction> samples = new ArrayList<>();
        /// Action that triggers an explicit claim.
        @Nullable PointerAction claim;
        /// Opt into automatic close.
        boolean eager;
        /// Pre-enrollment filter.
        boolean enabled = true;
        /// Tie-breaking preference.
        int priority;
        /// Filter calls, including skipped entries.
        int filtered;
        /// Wins.
        int accepted;
        /// Losses.
        int rejected;
        /// Completed wins.
        int ended;
        /// Optional cleanup failure.
        boolean failRejection;

        /// Latest registration.
        GestureArenaEntry entry() { return entries.getLast(); }

        /// Configurable preference.
        @Override public int priority() { return priority; }

        /// Configurable early acceptance.
        @Override public boolean acceptsSoleSurvivorOnClose() { return eager; }

        /// Counts visits even when filtered out.
        @Override public boolean acceptsPointerDown(PointerEvent down, Widget owner, @Nullable PartId partId) {
            filtered++;
            return enabled;
        }

        /// Checks initial identity before any raw capture.
        @Override public void onArenaEnter(GestureArenaEntry entry, PointerEvent down) {
            assertEquals(OPEN, entry.state());
            assertEquals(down.pointerId(), entry.pointerId());
            assertEquals(down.surfaceGeneration(), entry.surfaceGeneration());
            assertEquals(entry.owner().mountId(), entry.mountId());
            entries.add(entry);
            if (claim == DOWN) entry.resolve(ACCEPTED);
            assertEquals(OPEN, entry.state());
        }

        /// Claims at the configured threshold.
        @Override public void onPointerEvent(GestureArenaEntry entry, PointerEvent event) {
            assertTrue(entry.isActive());
            samples.add(event.action());
            if (event.action() == claim) entry.resolve(ACCEPTED);
        }

        /// Verifies ownership before recording it.
        @Override public void onAccepted(GestureArenaEntry entry) {
            assertEquals(ACTIVE, entry.state());
            accepted++;
            entry.resolve(ACCEPTED);
        }

        /// Stale claims in callbacks must be inert.
        @Override public void onRejected(GestureArenaEntry entry) {
            assertEquals(ENDED, entry.state());
            rejected++;
            entry.resolve(ACCEPTED);
            if (failRejection) throw new IllegalStateException("Rejection failed");
        }

        /// Terminal winner.
        @Override public void onEnded(GestureArenaEntry entry) {
            assertFalse(entry.isActive());
            ended++;
            entry.resolve(REJECTED);
        }
    }

    /// Publishes a touch viewport.
    private static UIRuntime mount(Widget root) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(200, 100), 1, Color.WHITE);
        ui.mount(root);
        ui.commitFrame(0);
        return ui;
    }

    /// Dispatches using the current presentation.
    private static void send(UIRuntime ui, int id, PointerAction action, float x, float y) {
        ui.inputDispatcher().dispatch(new PointerEvent(id, PointerKind.TOUCH, action, x, y, 100,
                ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Uses a contact outside the boxed integer cache.
    private static void send(UIRuntime ui, PointerAction action) {
        send(ui, 5000, action, 5, 5);
    }

    /// A single winning move is never replayed and a terminal event finishes ownership once.
    @Test void ownershipAndCancellation() {
        for (var last : List.of(UP, CANCEL)) {
            var first = new Probe();
            var second = new Probe();
            first.claim = MOVE;
            var raw = new ArrayList<PointerAction>();
            var widget = BoxWidget.create().addGestureRecognizer(first).addGestureRecognizer(second)
                    .onPointer(EventPhase.AT_TARGET, cx -> {
                        raw.add(cx.event().action());
                        cx.preventDefault();
                    });
            try (var ui = mount(widget)) {
                send(ui, DOWN);
                assertEquals(PENDING, first.entry().state());
                send(ui, MOVE);
                assertEquals(ACTIVE, first.entry().state());
                assertEquals(1, second.rejected);
                second.entry().resolve(REJECTED);
                send(ui, last);
                assertEquals(List.of(MOVE, last), first.samples);
                assertEquals(List.of(DOWN), raw);
                assertEquals(1, first.accepted);
                assertEquals(1, first.ended);
                assertEquals(1, second.rejected);
                assertEquals(0, second.accepted);
                assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
            }
        }
    }

    /// Identity registration, snapshots, and withdrawal without a winner.
    @Test void registrationAndWithdrawal() {
        var a = new Probe();
        var b = new Probe();
        var widget = BoxWidget.create().addGestureRecognizer(a).addGestureRecognizer(a).addGestureRecognizer(b);
        var snapshot = widget.gestureRecognizers();
        try (var ui = mount(widget)) {
            send(ui, DOWN);
            a.entry().resolve(REJECTED);
            b.entry().resolve(REJECTED);
            assertEquals(2, a.rejected + b.rejected);
            assertEquals(0, a.accepted + b.accepted);
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
            widget.removeGestureRecognizer(a).removeGestureRecognizer(b);
            assertEquals(List.of(a, b), snapshot);
            assertFalse(widget.hasGestureRecognizers());
            assertTrue(widget.gestureRecognizers().isEmpty());
        }
    }

    /// Both explicit opening claims and the automatic sweep use stable priority order.
    @Test void priorityAndDepth() {
        for (int priority : List.of(0, 1)) {
            for (boolean early : List.of(false, true)) {
                var parent = new Probe();
                var child = new Probe();
                parent.priority = priority;
                if (early) parent.claim = child.claim = DOWN;
                var root = StackWidget.create().children(BoxWidget.create().size(40, 40).addGestureRecognizer(child))
                        .addGestureRecognizer(parent);
                try (var ui = mount(root)) {
                    send(ui, DOWN);
                    var winner = priority == 0 ? child : parent;
                    var loser = priority == 0 ? parent : child;
                    assertEquals(early ? ACTIVE : PENDING, winner.entry().state());
                    send(ui, UP);
                    assertEquals(1, winner.accepted);
                    assertEquals(1, winner.ended);
                    assertEquals(1, loser.rejected);
                }
            }
        }
    }

    /// Only branches actually traversed contribute registrations, even when a filter declines.
    @Test void translucentBranches() {
        for (boolean stop : List.of(false, true)) {
            var shared = new Probe();
            var filtered = new Probe();
            filtered.enabled = false;
            var front = new Probe();
            var back = new Probe();
            var above = BoxWidget.create().size(40, 40).hitTestPolicy(HitTestPolicy.TRANSLUCENT)
                    .addGestureRecognizer(front).onPointer(EventPhase.AT_TARGET, cx -> {
                        if (stop) cx.stopPropagation();
                    });
            var below = BoxWidget.create().size(40, 40).addGestureRecognizer(back);
            var root = StackWidget.create().children(below, above).addGestureRecognizer(shared).addGestureRecognizer(filtered);
            try (var ui = mount(root)) {
                send(ui, DOWN);
                assertEquals(1, shared.entries.size());
                assertEquals(1, filtered.filtered);
                assertEquals(1, front.entries.size());
                assertEquals(stop ? 0 : 1, back.entries.size());
                send(ui, CANCEL);
                assertEquals(List.of(CANCEL), shared.samples);
                assertEquals(1, shared.rejected);
            }
        }
    }

    /// An interruptible capture preserves taps and receives cancellation before a winning move or release.
    @Test void buttonPress() {
        var probe = new Probe();
        probe.eager = true;
        var clicks = new AtomicInteger();
        var raw = new ArrayList<PointerAction>();
        var button = Button.of("Save", clicks::incrementAndGet)
                .onPointer(EventPhase.AT_TARGET, cx -> raw.add(cx.event().action()));
        try (var ui = mount(StackWidget.create().children(button).addGestureRecognizer(probe))) {
            send(ui, DOWN);
            assertEquals(PENDING, probe.entry().state());
            send(ui, UP);
            assertEquals(1, clicks.get());
            assertEquals(1, probe.rejected);
            for (var claim : List.of(MOVE, UP)) {
                raw.clear();
                probe.samples.clear();
                probe.claim = claim;
                send(ui, DOWN);
                assertNotEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
                if (claim == MOVE) send(ui, MOVE);
                send(ui, UP);
                assertEquals(List.of(DOWN, CANCEL), raw);
                assertEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
                assertEquals(1, clicks.get());
                assertEquals(claim == MOVE ? List.of(MOVE, UP) : List.of(UP), probe.samples);
                assertNull(ui.inputDispatcher().capturedTarget(5000));
            }
            assertEquals(2, probe.ended);
        }
    }

    /// A slider's exclusive capture preempts even an opening claim and protects against scroll takeover.
    @Test void exclusiveSlider() {
        var probe = new Probe();
        probe.claim = DOWN;
        var slider = RangeSlider.of(0, 100, 1, 20, 80);
        var scroll = ScrollViewWidget.of(ColumnWidget.create().children(slider, BoxWidget.create().size(100, 400)));
        scroll.addGestureRecognizer(probe);
        try (var ui = mount(scroll)) {
            var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            var thumb = Objects.requireNonNull(frame.entry(slider, RangeSlider.LOWER_THUMB)).worldBounds();
            send(ui, 1, DOWN, thumb.centerX(), thumb.centerY());
            assertEquals(1, probe.rejected);
            assertEquals(0, probe.accepted);
            assertNull(probe.entry().partId());
            send(ui, 1, MOVE, thumb.centerX() + 20, thumb.centerY() - 30);
            assertSame(slider, Objects.requireNonNull(ui.inputDispatcher().capturedTarget(1)).widget());
            assertEquals(0, scroll.scrollY());
            assertTrue(slider.lower() > 20);
            send(ui, 1, UP, thumb.centerX() + 20, thumb.centerY() - 30);
            assertNull(ui.inputDispatcher().capturedTarget(1));
        }
    }

    /// Reattaching the same object cannot revive a delayed claim from a retired mount.
    @Test void remount() {
        for (boolean active : List.of(false, true)) {
            var probe = new Probe();
            if (active) probe.claim = DOWN;
            var child = BoxWidget.create().size(50, 50).addGestureRecognizer(probe);
            var parent = StackWidget.create().children(child);
            try (var ui = mount(parent)) {
                send(ui, DOWN);
                var old = probe.entry();
                parent.children(BoxWidget.create());
                ui.commitFrame(1);
                assertEquals(ENDED, old.state());
                assertEquals(active ? 1 : 0, probe.ended);
                assertEquals(active ? 0 : 1, probe.rejected);
                parent.children(child);
                ui.commitFrame(2);
                assertNotEquals(old.mountId(), child.mountId());
                old.resolve(ACCEPTED);
                send(ui, MOVE);
                assertTrue(probe.samples.isEmpty());
            }
        }
    }

    /// Live disabled state and newly published barriers invalidate candidates and winners.
    @Test void blockingAndFocusLoss() {
        for (boolean active : List.of(false, true)) {
            for (int reason = 0; reason < 6; reason++) {
                var probe = new Probe();
                if (active) probe.claim = DOWN;
                var child = BoxWidget.create().size(50, 50).addGestureRecognizer(probe);
                var parent = StackWidget.create().children(child);
                try (var ui = mount(parent)) {
                    send(ui, DOWN);
                    switch (reason) {
                        case 0 -> child.disabled(true);
                        case 1 -> parent.disabled(true);
                        case 2 -> {
                            parent.children(child, BoxWidget.create().size(100, 100).hitTestPolicy(HitTestPolicy.MODAL_BARRIER));
                            ui.commitFrame(1);
                        }
                        case 3 -> ui.inputDispatcher().cancelAllInteractions();
                        case 4 -> ui.replaceSurface();
                        case 5 -> ui.inputDispatcher().dispatch(new PointerEvent(5000, PointerKind.TOUCH, MOVE,
                                5, 5, 10, ui.surfaceGeneration() + 1, ui.commitVersion()));
                    }
                    if (reason < 2) send(ui, MOVE);
                    assertFalse(probe.entry().isActive(), "Reason " + reason);
                    assertTrue(probe.samples.isEmpty());
                    assertEquals(active ? 1 : 0, probe.ended);
                    assertEquals(active ? 0 : 1, probe.rejected);
                }
            }
        }
    }

    /// One recognizer can track simultaneous contacts and safely ignore obsolete deadlines.
    @Test void independentSequences() {
        var probe = new Probe();
        try (var ui = mount(BoxWidget.create().addGestureRecognizer(probe))) {
            send(ui, 1, DOWN, 5, 5);
            var old = probe.entry();
            send(ui, 2, DOWN, 5, 5);
            var second = probe.entry();
            assertNotEquals(old.gestureSequence(), second.gestureSequence());
            second.resolve(ACCEPTED);
            send(ui, 1, DOWN, 5, 5);
            assertFalse(old.isActive());
            assertTrue(old.gestureSequence() < probe.entry().gestureSequence());
            old.resolve(ACCEPTED);
            assertEquals(PENDING, probe.entry().state());
            assertEquals(ACTIVE, second.state());
            send(ui, 2, CANCEL, 5, 5);
            assertEquals(1, probe.ended);
            send(ui, 1, UP, 5, 5);
            assertEquals(2, probe.ended);
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// Independent holds survive release until all are dropped or an explicit decision is made.
    @Test void independentHolds() {
        var a = new Probe();
        var b = new Probe();
        try (var ui = mount(BoxWidget.create().addGestureRecognizer(a).addGestureRecognizer(b))) {
            send(ui, DOWN);
            a.entry().hold();
            a.entry().hold();
            b.entry().hold();
            send(ui, UP);
            a.entry().release();
            assertEquals(PENDING, b.entry().state());
            b.entry().release();
            assertEquals(1, a.ended);
            assertEquals(1, b.rejected);
            send(ui, DOWN);
            a.entry().hold();
            send(ui, UP);
            b.entry().resolve(ACCEPTED);
            a.entry().release();
            assertEquals(1, b.ended);
            assertEquals(1, a.rejected);
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// The last eager candidate can win after withdrawal and relinquish ownership exactly once.
    @Test void soleSurvivor() {
        var a = new Probe();
        var b = new Probe();
        b.eager = true;
        try (var ui = mount(BoxWidget.create().addGestureRecognizer(a).addGestureRecognizer(b))) {
            send(ui, DOWN);
            a.entry().resolve(REJECTED);
            assertEquals(ACTIVE, b.entry().state());
            b.entry().resolve(REJECTED);
            b.entry().resolve(REJECTED);
            assertEquals(1, b.accepted);
            assertEquals(1, b.rejected);
            assertEquals(1, b.ended);
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// A drag promotion and a winning recognizer cannot both retain the stream.
    @Test void dragPromotion() {
        for (boolean claim : List.of(false, true)) {
            var competitor = new Probe();
            if (claim) competitor.claim = MOVE;
            var key = DragDataKey.<String>of("item");
            var source = BoxWidget.create().addGestureRecognizer(competitor);
            source.dragSource((widget, event) -> DragStartRequest.move(DragPayload.of(key, "item"), null));
            try (var ui = mount(source)) {
                send(ui, DOWN);
                assertTrue(ui.dragManager().isArmed(5000));
                send(ui, 5000, MOVE, 80, 10);
                assertFalse(ui.dragManager().isArmed(5000));
                assertEquals(!claim, ui.dragManager().isDraggingPointer(5000));
                assertTrue(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
                assertEquals(claim ? 0 : 1, competitor.rejected);
                send(ui, CANCEL);
                assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
                assertEquals(claim ? 1 : 0, competitor.ended);
            }
        }
    }

    /// A throwing loser must not suppress the other rejection or winner callback.
    @Test void failureIsolation() {
        var a = new Probe();
        var b = new Probe();
        var c = new Probe();
        b.failRejection = true;
        try (var ui = mount(BoxWidget.create().addGestureRecognizer(a).addGestureRecognizer(b).addGestureRecognizer(c))) {
            send(ui, DOWN);
            assertThrows(IllegalStateException.class, () -> a.entry().resolve(ACCEPTED));
            assertEquals(1, b.rejected);
            assertEquals(1, c.rejected);
            assertEquals(1, a.accepted);
            send(ui, UP);
            assertEquals(1, a.ended);
        }
    }
}
