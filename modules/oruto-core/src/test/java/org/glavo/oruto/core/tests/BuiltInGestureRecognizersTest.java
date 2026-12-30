package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.dnd.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.glavo.oruto.core.input.PointerAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// Competition over real pointer routes and exact virtual deadlines.
@NotNullByDefault
final class BuiltInGestureRecognizersTest {
    /// Payload used for reorder requests.
    private static final DragDataKey<String> ITEM = DragDataKey.of("item");

    /// A virtual surface with an unscaled input clock.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(240, 120), 1, Color.WHITE);
    }

    /// Sends a contact on the latest committed presentation.
    private static void send(HeadlessTestPlatform host, int id, PointerAction action, float x, float y) {
        var ui = host.runtime();
        ui.inputDispatcher().dispatch(new PointerEvent(id, PointerKind.TOUCH, action, x, y, host.nowNanos(),
                ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Uses a contact outside the integer cache.
    private static void send(HeadlessTestPlatform host, PointerAction action, float x, float y) {
        send(host, 5000, action, x, y);
    }

    /// Reordered content shared by drag tests.
    private static DragStartRequest request() {
        return DragStartRequest.move(DragPayload.of(ITEM, "row"), null);
    }

    /// List item competing with its vertical parent.
    @NotNullByDefault
    private static final class Item {
        /// Observable gesture transitions in callback order.
        final List<String> log = new ArrayList<>();
        /// Drag proposals that actually won.
        final List<DragStartEvent> starts = new ArrayList<>();
        /// Samples after threshold crossing.
        final List<DragUpdateEvent> updates = new ArrayList<>();
        /// Normal and cancelled releases.
        final List<DragEndEvent> ends = new ArrayList<>();
        /// Initial hold and subsequent samples.
        final List<LongPressEvent> holds = new ArrayList<>();
        /// Hit target under the pointer.
        final Widget row = BoxWidget.create().size(100, 80);
        /// Ancestor competing for vertical motion.
        final StackWidget parent = StackWidget.create().children(row);

        /// Registers a row tap, swipe and either a long press or a reorder source.
        Item(boolean reorder) {
            row.addGestureRecognizer(TapGestureRecognizer.builder()
                    .onTapDown(e -> log.add("down")).onTapCancel(e -> log.add("cancel"))
                    .onTap(e -> log.add("tap")).build());
            row.addGestureRecognizer(drag(DirectionalDragGestureRecognizer.horizontal(), "horizontal"));
            parent.addGestureRecognizer(drag(DirectionalDragGestureRecognizer.vertical(), "vertical"));
            if (reorder) {
                row.dragSource((source, down) -> {
                    log.add("reorder");
                    return request();
                }, DragActivation.LONG_PRESS);
            } else {
                row.addGestureRecognizer(LongPressGestureRecognizer.builder()
                        .onLongPressStart(e -> hold("hold", e))
                        .onLongPressMoveUpdate(e -> hold("move", e))
                        .onLongPressCancel(e -> hold("aborted", e))
                        .onLongPressEnd(e -> hold("release", e)).build());
            }
        }

        /// Records the winner and both components of motion.
        private DirectionalDragGestureRecognizer drag(DirectionalDragGestureRecognizer.Builder builder, String name) {
            return builder.onStart(e -> {
                starts.add(e);
                log.add(name);
            }).onUpdate(e -> {
                updates.add(e);
                log.add("update");
            }).onEnd(e -> {
                ends.add(e);
                log.add(e.cancelled() ? "aborted" : "end");
            }).build();
        }

        /// Records a long-press transition.
        private void hold(String phase, LongPressEvent event) {
            holds.add(event);
            log.add(phase);
        }
    }

    /// Taps survive small motion and cancel either type of hold without an animation.
    @Test void tapAndJitter() {
        for (boolean reorder : List.of(false, true)) {
            for (int jitter : List.of(0, 3)) try (var host = host()) {
                var item = new Item(reorder);
                host.mount(item.parent);
                send(host, DOWN, 10, 10);
                if (jitter > 0) send(host, MOVE, 10 + jitter, 10);
                send(host, UP, 10 + jitter, 10);
                assertEquals(Long.MAX_VALUE, host.runtime().nextDeadlineNanos());
                host.advanceTime(Duration.ofSeconds(1));
                assertEquals(List.of("down", "tap"), item.log);
                assertEquals(0, host.runtime().activeTickers());
                assertFalse(host.runtime().inputDispatcher().gestureArena().hasAnyActiveArena());
            }
        }
    }

    /// A horizontal swipe or vertical scroll preempts both tap and stationary activation.
    @Test void dominantAxisAndVelocity() {
        for (boolean reorder : List.of(false, true)) {
            for (boolean horizontal : List.of(false, true)) try (var host = host()) {
                var item = new Item(reorder);
                host.mount(item.parent);
                send(host, DOWN, 10, 10);
                host.advanceTime(Duration.ofMillis(20));
                int dx = horizontal ? 12 : 2;
                int dy = horizontal ? 2 : 12;
                send(host, MOVE, 10 + dx, 10 + dy);
                assertEquals(Long.MAX_VALUE, host.runtime().nextDeadlineNanos());
                host.advanceTime(Duration.ofMillis(20));
                send(host, MOVE, 10 + 2 * dx, 10 + 2 * dy);
                send(host, UP, 10 + 2 * dx, 10 + 2 * dy);
                assertEquals(List.of("down", "cancel", horizontal ? "horizontal" : "vertical", "update", "end"), item.log);
                var start = item.starts.getFirst();
                assertSame(horizontal ? item.row : item.parent, start.owner());
                assertEquals(dx, start.deltaX());
                assertEquals(dy, start.deltaY());
                var update = item.updates.getFirst();
                assertEquals(dx, update.deltaX());
                assertEquals(dy, update.deltaY());
                assertEquals(dx * 2, update.totalDeltaX());
                assertEquals(dy * 2, update.totalDeltaY());
                assertEquals(dx * 50f, item.ends.getFirst().velocityX(), 0.01f);
                assertEquals(dy * 50f, item.ends.getFirst().velocityY(), 0.01f);
                assertEquals(0, host.runtime().activeTickers());
            }
        }
    }

    /// A hold uses the unscaled press clock, tracks motion after winning and releases once.
    @Test void exactHoldDeadline() {
        try (var host = host()) {
            var item = new Item(false);
            var ui = host.runtime();
            ui.setFrameClock(time -> time / 10);
            host.mount(item.parent);
            send(host, DOWN, 10, 10);
            send(host, MOVE, 12, 10);
            assertEquals(500_000_000L, ui.nextDeadlineNanos());
            host.advanceTime(Duration.ofMillis(499));
            assertEquals(List.of("down"), item.log);
            assertEquals(0, ui.activeTickers());
            host.advanceTime(Duration.ofMillis(1));
            assertEquals(List.of("down", "cancel", "hold"), item.log);
            assertEquals(500_000_000L, item.holds.getFirst().timestampNanos());
            assertEquals(12, item.holds.getFirst().x());
            assertEquals(0, ui.activeTickers());
            send(host, MOVE, 80, 55);
            send(host, UP, 80, 55);
            assertEquals(List.of("down", "cancel", "hold", "move", "release"), item.log);
            assertEquals(10, item.holds.getLast().startX());
            assertEquals(80, item.holds.getLast().x());
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());
        }
    }

    /// A drop destination that counts final transfers.
    @NotNullByDefault
    private static final class Destination implements WidgetDropHandler {
        /// Number of completed transfers.
        int count;

        /// Accepts only the row payload.
        @Override public boolean canAccept(DragPayload payload) { return payload.contains(ITEM); }

        /// Negotiates a move.
        @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }

        /// Commits the row.
        @Override public DragEffect onDrop(DragEvent event) {
            count++;
            return DragEffect.MOVE;
        }
    }

    /// A stationary drag can activate without any motion and complete a real drop.
    @Test void longPressReorder() {
        try (var host = host()) {
            var item = new Item(true);
            var destination = new Destination();
            var target = BoxWidget.create().size(100, 80).dropTarget(destination);
            StackWidget.offset(target, 110, 0);
            item.parent.children(item.row, target);
            host.mount(item.parent);
            var drag = host.runtime().dragManager();
            send(host, DOWN, 10, 10);
            host.advanceTime(Duration.ofMillis(499));
            assertTrue(drag.isArmed(5000));
            assertFalse(drag.isDraggingPointer(5000));
            host.advanceTime(Duration.ofMillis(1));
            assertFalse(drag.isArmed(5000));
            assertSame(item.row, drag.activeSource());
            assertEquals(0, host.runtime().activeTickers());
            send(host, MOVE, 140, 20);
            assertSame(target, drag.activeTarget());
            send(host, UP, 140, 20);
            assertEquals(1, destination.count);
            assertEquals(List.of("down", "reorder", "cancel"), item.log);
            assertFalse(drag.isDragging().peek());
            assertFalse(host.runtime().inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// Both sample rates must cross at the same total displacement.
    @Test void samplingRate() {
        for (var trajectory : List.of(List.of(3, 7, 9, 15), List.of(9, 15))) {
            try (var host = host()) {
                var item = new Item(false);
                host.mount(item.parent);
                send(host, DOWN, 10, 10);
                for (int y : trajectory) {
                    send(host, MOVE, 10, 10 + y);
                    if (y <= 8) assertEquals(List.of("down"), item.log);
                }
                send(host, UP, 10, 25);
                assertEquals(List.of("down", "cancel", "vertical", "update", "end"), item.log);
                assertEquals(9, item.starts.getFirst().deltaY());
                assertEquals(6, item.updates.getFirst().deltaY());
            }
        }
    }

    /// The scroll recognizer and a stationary drag share the 8 dp touch threshold.
    @Test void scrollTakeoverDisarmsDrag() {
        try (var host = host()) {
            var button = Button.of("Drag", () -> fail("Unexpected click"));
            button.dragSource((w, e) -> fail("Scroll already owns this contact"), DragActivation.LONG_PRESS);
            var scroll = ScrollViewWidget.of(BoxWidget.create().size(200, 500).child(button));
            host.mount(scroll);
            var ui = host.runtime();
            send(host, DOWN, 10, 15);
            assertTrue(ui.dragManager().isArmed(5000));
            send(host, MOVE, 10, 8);
            assertEquals(0, scroll.scrollY());
            assertTrue(ui.dragManager().isArmed(5000));
            send(host, MOVE, 10, 6);
            assertSame(scroll, Objects.requireNonNull(ui.inputDispatcher().capturedTarget(5000)).widget());
            assertFalse(ui.dragManager().isArmed(5000));
            assertEquals(9, scroll.scrollY());
            send(host, UP, 10, 6);
            assertFalse(ui.dragManager().isDragging().peek());
        }
    }

    /// A direct-manipulation control protects its own capture as well as its ancestors.
    @Test void exclusiveSlider() {
        try (var host = host()) {
            var slider = RangeSlider.of(0, 100, 1, 25, 75);
            slider.dragSource((w, e) -> fail("Exclusive capture"));
            var item = new Item(false);
            item.parent.children(slider);
            host.mount(item.parent);
            var frame = Objects.requireNonNull(host.runtime().lastHitTestSnapshot());
            var bounds = Objects.requireNonNull(frame.entry(slider, RangeSlider.LOWER_THUMB)).worldBounds();
            send(host, DOWN, bounds.centerX(), bounds.centerY());
            assertFalse(host.runtime().dragManager().isArmed(5000));
            send(host, MOVE, bounds.centerX() + 20, bounds.centerY() + 30);
            send(host, UP, bounds.centerX() + 20, bounds.centerY() + 30);
            assertTrue(slider.lower() > 25);
            assertTrue(item.log.isEmpty());
        }
    }

    /// Declining the payload lets the ancestor act on the very same move.
    @Test void declinedAndPreventedDrags() {
        for (boolean prevent : List.of(false, true)) try (var host = host()) {
            var item = new Item(false);
            var requests = new AtomicInteger();
            item.row.dragSource((w, e) -> {
                requests.incrementAndGet();
                return null;
            });
            if (prevent) item.row.onPointer(EventPhase.AT_TARGET, cx -> cx.preventDefault());
            host.mount(item.parent);
            send(host, DOWN, 10, 10);
            assertEquals(!prevent, host.runtime().dragManager().isArmed(5000));
            send(host, MOVE, 12, 22);
            send(host, UP, 12, 22);
            assertEquals(prevent ? 0 : 1, requests.get());
            assertEquals(List.of("down", "cancel", "vertical", "end"), item.log);
        }
    }

    /// The old alarm cannot fire on a new mount of the same widget.
    @Test void recycledMount() {
        for (boolean reorder : List.of(false, true)) try (var host = host()) {
            var item = new Item(reorder);
            host.mount(item.parent);
            var mount = item.row.mountId();
            send(host, DOWN, 10, 10);
            host.advanceTime(Duration.ofMillis(250));
            item.parent.children(BoxWidget.create());
            host.commit();
            item.parent.children(item.row);
            host.commit();
            assertNotEquals(mount, item.row.mountId());
            host.advanceTime(Duration.ofMillis(350));
            assertEquals(List.of("down", "cancel"), item.log);
            assertEquals(Long.MAX_VALUE, host.runtime().nextDeadlineNanos());
            assertFalse(host.runtime().dragManager().isDragging().peek());
        }
    }

    /// Focus loss retires pending and accepted holds, drags and drag-and-drop sessions.
    @Test void focusLoss() {
        for (boolean reorder : List.of(false, true)) try (var host = host()) {
            var item = new Item(reorder);
            host.mount(item.parent);
            var ui = host.runtime();
            var input = ui.inputDispatcher();
            send(host, DOWN, 10, 10);
            input.cancelAllInteractions();
            host.advanceTime(Duration.ofMillis(600));
            assertEquals(List.of("down", "cancel"), item.log);
            send(host, DOWN, 10, 10);
            send(host, MOVE, 10, 30);
            input.cancelAllInteractions();
            assertTrue(item.ends.getFirst().cancelled());
            assertEquals(0, item.ends.getFirst().velocityY());
            send(host, DOWN, 10, 10);
            host.advanceTime(Duration.ofMillis(500));
            assertEquals(reorder, ui.dragManager().isDragging().peek());
            input.cancelAllInteractions();
            assertFalse(ui.dragManager().isDragging().peek());
            if (!reorder) assertEquals("aborted", item.log.getLast());
            assertFalse(input.gestureArena().hasAnyActiveArena());
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Independent contacts retain separate deadlines, tap state and drag samples.
    @Test void sharedRecognizers() {
        try (var host = host()) {
            var item = new Item(false);
            host.mount(item.parent);
            send(host, 1, DOWN, 10, 10);
            send(host, 2, DOWN, 20, 20);
            send(host, 3, DOWN, 30, 30);
            send(host, 2, MOVE, 35, 20);
            send(host, 3, UP, 31, 30);
            host.advanceTime(Duration.ofMillis(500));
            send(host, 2, UP, 35, 20);
            send(host, 1, CANCEL, 10, 10);
            assertEquals(2, item.starts.getFirst().pointerId());
            assertEquals(0, item.ends.getFirst().velocityX());
            assertEquals(1, item.holds.getFirst().pointerId());
            assertEquals(List.of("down", "down", "down", "cancel", "horizontal", "tap", "cancel", "hold",
                    "end", "aborted"), item.log);
        }
    }

    /// Free drag uses radial slop and can veto a start without consuming the sample.
    @Test void freeDragAndVeto() {
        try (var host = host()) {
            var log = new ArrayList<String>();
            var ends = new ArrayList<DragEndEvent>();
            var row = BoxWidget.create().addGestureRecognizer(DirectionalDragGestureRecognizer.free()
                    .pointerFilter(e -> false).onStart(e -> fail("Filtered")).priority(2).build())
                    .addGestureRecognizer(DirectionalDragGestureRecognizer.free()
                            .onStart(e -> log.add("start")).onEnd(ends::add).build())
                    .addGestureRecognizer(DirectionalDragGestureRecognizer.free().priority(1)
                            .canStart(e -> { log.add("veto"); return false; }).build());
            host.mount(row);
            send(host, DOWN, 10, 10);
            host.advanceTime(Duration.ofNanos(100));
            send(host, MOVE, 16, 16);
            send(host, UP, 16, 16);
            assertEquals(List.of("veto", "start"), log);
            assertEquals(8000f, ends.getFirst().velocityX());
        }
    }

    /// Overlays and out-of-bounds releases cancel even a small tap.
    @Test void releaseHitTest() {
        try (var host = host()) {
            var taps = new ArrayList<TapEvent>();
            var row = BoxWidget.create().size(40, 40).addGestureRecognizer(TapGestureRecognizer.onTap(taps::add));
            var cover = BoxWidget.create().size(40, 40).hitTestPolicy(HitTestPolicy.TRANSLUCENT);
            host.mount(StackWidget.create().children(row, cover));
            send(host, DOWN, 10, 10);
            send(host, UP, 11, 12);
            assertSame(row, taps.getFirst().owner());
            assertEquals(12, taps.getFirst().y());
            send(host, DOWN, 38, 10);
            send(host, UP, 42, 10);
            send(host, DOWN, 10, 10);
            cover.hitTestPolicy(HitTestPolicy.OPAQUE);
            host.commit();
            send(host, UP, 10, 10);
            assertEquals(1, taps.size());
        }
    }

    /// Only the nearest source may propose a drag. External cancellation also releases arena ownership.
    @Test void nestedSources() {
        try (var host = host()) {
            var child = BoxWidget.create().size(60, 60).dragSource((w, e) -> request());
            var parent = StackWidget.create().children(child).dragSource((w, e) -> fail("Outer drag"));
            host.mount(parent);
            var ui = host.runtime();
            send(host, 1, DOWN, 10, 10);
            send(host, 2, DOWN, 20, 20);
            assertTrue(ui.dragManager().isArmed(1));
            assertTrue(ui.dragManager().isArmed(2));
            ui.dragManager().disarmPointer(2);
            send(host, 1, MOVE, 18, 10);
            assertSame(child, ui.dragManager().activeSource());
            ui.dragManager().cancel();
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
            assertFalse(ui.dragManager().isDragging().peek());
        }
    }

    /// A target can cancel while entering without resurrecting drag state or completing twice.
    @Test void cancelFromTarget() {
        try (var host = host()) {
            var ui = host.runtime();
            var drag = ui.dragManager();
            var source = BoxWidget.create().size(80, 60).dragSource((w, e) -> request());
            var leaves = new AtomicInteger();
            /// Cancels the session from within target notification.
            @NotNullByDefault
            class CancellingTarget implements WidgetDropHandler {
                /// Accepts the row.
                @Override public boolean canAccept(DragPayload payload) { return true; }

                /// Cancels during the very first hover update.
                @Override public DragEffect onDragOver(DragEvent event) {
                    drag.cancel();
                    return DragEffect.MOVE;
                }

                /// Counts terminal notifications.
                @Override public void onDragLeave(DragPayload payload, Widget widget) { leaves.incrementAndGet(); }

                /// Cancellation must suppress any drop.
                @Override public DragEffect onDrop(DragEvent event) { return fail("Unexpected drop"); }
            }
            var target = BoxWidget.create().size(80, 60).dropTarget(new CancellingTarget());
            StackWidget.offset(target, 100, 0);
            host.mount(StackWidget.create().children(source, target));
            send(host, DOWN, 10, 10);
            send(host, MOVE, 120, 10);
            send(host, UP, 120, 10);
            assertEquals(1, leaves.get());
            assertNull(drag.activeSourceSignal().peek());
            assertNull(drag.activeTargetSignal().peek());
            assertFalse(drag.isDragging().peek());
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// A delayed drag takes an interruptible press only after the source agrees to start.
    @Test void delayedButtonDrag() {
        for (boolean allow : List.of(false, true)) try (var host = host()) {
            var clicks = new AtomicInteger();
            var cancels = new AtomicInteger();
            var button = Button.of("Move", clicks::incrementAndGet);
            button.dragSource((w, e) -> allow ? request() : null, DragActivation.LONG_PRESS);
            button.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == CANCEL) cancels.incrementAndGet();
            });
            host.mount(button);
            send(host, DOWN, 10, 10);
            host.advanceTime(Duration.ofMillis(500));
            assertEquals(allow, host.runtime().dragManager().isDraggingPointer(5000));
            assertEquals(allow ? 1 : 0, cancels.get());
            send(host, UP, 10, 10);
            assertEquals(allow ? 0 : 1, clicks.get());
        }
    }

    /// Durations are positive and overflow saturates below the empty-queue sentinel.
    @Test void durationValidation() {
        var builder = LongPressGestureRecognizer.builder();
        assertThrows(IllegalArgumentException.class, () -> builder.duration(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> builder.duration(Duration.ofNanos(-1)));
        try (var host = host()) {
            host.mount(BoxWidget.create().addGestureRecognizer(builder.duration(Duration.ofSeconds(Long.MAX_VALUE)).build()));
            send(host, DOWN, 10, 10);
            assertEquals(Long.MAX_VALUE - 1, host.runtime().nextDeadlineNanos());
            send(host, CANCEL, 10, 10);
            assertEquals(Long.MAX_VALUE, host.runtime().nextDeadlineNanos());
        }
    }
}
