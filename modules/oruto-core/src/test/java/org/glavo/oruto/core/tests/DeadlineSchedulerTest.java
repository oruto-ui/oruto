package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/// Monotonic writer deadlines and coalesced platform wakeups.
@NotNullByDefault
final class DeadlineSchedulerTest {
    /// Equal deadlines preserve registration order even when callbacks enqueue more work.
    @Test void orderingAndIdle() {
        try (var ui = new UIRuntime()) {
            ui.setMonotonicClock(() -> 100);
            ui.setFrameClock(time -> time / 10);
            var queue = ui.deadlines();
            var calls = new ArrayList<Integer>();
            var due = new ArrayList<Long>();
            ui.setDeadlineWakeupListener(due::add);
            queue.scheduleAt(200, () -> calls.add(4));
            var first = queue.scheduleAfter(Duration.ofNanos(50), () -> {
                assertEquals(CommitPhase.EVENT_BATCH, ui.currentPhase());
                calls.add(1);
                queue.scheduleAt(150, () -> calls.add(3));
            });
            queue.scheduleAt(150, () -> calls.add(2));
            assertEquals(List.of(200L, 150L), due);
            assertFalse(ui.hasPendingWork());
            assertEquals(0, ui.activeTickers());
            assertFalse(ui.dispatchDueDeadlines(149));
            assertTrue(ui.dispatchDueDeadlines(150));
            assertEquals(List.of(1, 2, 3), calls);
            first.cancel();
            assertTrue(first.isDone());
            assertFalse(first.isCancelled());
            ui.runEventBatch(() -> assertTrue(ui.dispatchDueDeadlines(200)));
            assertEquals(List.of(1, 2, 3, 4), calls);
            assertEquals(List.of(200L, 150L, 200L, Long.MAX_VALUE), due);
            assertFalse(ui.hasPendingWork());
        }
    }

    /// Buried cancellations do not disturb a live head or create extra alarms.
    @Test void cancellationAndOverflow() {
        var ui = new UIRuntime();
        var queue = ui.deadlines();
        try (ui) {
            ui.setMonotonicClock(() -> Long.MAX_VALUE - 5);
            var scope = new EffectScope();
            var head = queue.scheduleAt(1, () -> fail("Cancelled head"));
            for (int i = 0; i < 10_000; i++) {
                var handle = queue.scheduleAt(scope, 10 + i, () -> fail("Cancelled tail"));
                handle.cancel();
                handle.cancel();
                assertTrue(handle.isDone() && handle.isCancelled());
            }
            var last = queue.scheduleAfter(Duration.ofSeconds(Long.MAX_VALUE), () -> fail("Overflow"));
            head.cancel();
            assertEquals(Long.MAX_VALUE - 1, ui.nextDeadlineNanos());
            last.cancel();
            assertThrows(IllegalArgumentException.class, () -> queue.scheduleAfter(Duration.ofNanos(-1), () -> {}));
            DeadlineHandle pending;
            try (scope) {
                pending = queue.scheduleAfter(scope, Duration.ofNanos(10), () -> fail("Disposed"));
                assertEquals(Long.MAX_VALUE - 1, ui.nextDeadlineNanos());
            }
            assertTrue(pending.isCancelled());
            assertTrue(queue.scheduleAt(scope, 1, () -> fail("Disposed")).isCancelled());
            assertFalse(ui.dispatchDueDeadlines(Long.MAX_VALUE));
        }
        assertTrue(queue.scheduleAt(1, () -> fail("Closed")).isCancelled());
        assertTrue(queue.scheduleAfter(Duration.ZERO, () -> fail("Closed")).isCancelled());
        assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());
    }

    /// A single event turn cannot be monopolized by a chain of immediately due actions.
    @Test void boundedDispatch() {
        try (var ui = new UIRuntime()) {
            var calls = new AtomicInteger();
            for (int i = 0; i < 300; i++) ui.deadlines().scheduleAt(1, calls::incrementAndGet);
            assertTrue(ui.dispatchDueDeadlines(1));
            assertEquals(256, calls.get());
            assertTrue(ui.dispatchDueDeadlines(1));
            assertEquals(300, calls.get());
        }
    }

    /// Mounted callbacks recover through the nearest boundary and retire sibling deadlines.
    @Test void mountedFailure() {
        try (var ui = new UIRuntime()) {
            var child = BoxWidget.create();
            var fallback = BoxWidget.create();
            ui.mount(new ErrorBoundary(child, error -> fallback));
            ui.commitFrame(0);
            var scope = child.mountScope();
            ui.deadlines().scheduleAt(scope, 10, () -> { throw new IllegalStateException("Failed"); });
            var other = ui.deadlines().scheduleAt(scope, 11, () -> fail("Retired"));
            assertTrue(ui.dispatchDueDeadlines(12));
            assertTrue(other.isCancelled());
            assertTrue(fallback.isMounted());
            assertFalse(child.isMounted());
        }
    }

    /// Test loop with one visible entry per outstanding host alarm.
    @NotNullByDefault
    private static final class Host extends WindowHostSessionTest.Host {
        /// Pending one-shots keyed by distinct test times.
        private final Map<Long, Runnable> alarms = new HashMap<>();
        /// Total number of native arms, including replacements.
        private int arms;
        /// Controllable host timestamp.
        private long now;

        /// Supplies the unscaled clock.
        @Override public long nanoTime() { return now; }

        /// Rejects duplicate alarms for the same test time.
        @Override public Runnable scheduleAt(long due, Runnable task) {
            arms++;
            assertNull(alarms.put(due, task));
            return () -> alarms.remove(due, task);
        }
    }

    /// Each surface owns one independent alarm, including after an early native delivery.
    @Test void windowsAndPopups() {
        var host = new Host();
        var ui = new UIRuntime();
        var calls = new AtomicInteger();
        try (var session = new WindowHostSession(host, host, ui, (surface, scene, damage) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(BoxWidget.create());
            var queue = ui.deadlines();
            queue.scheduleAt(100, calls::incrementAndGet);
            queue.scheduleAt(200, calls::incrementAndGet);
            assertEquals(1, host.arms);
            var earlier = queue.scheduleAt(50, () -> fail("Cancelled"));
            assertEquals(2, host.arms);
            assertEquals(1, host.alarms.size());
            earlier.cancel();
            assertEquals(3, host.arms);
            host.alarms.remove(100L).run();
            assertTrue(host.alarms.containsKey(100L));
            host.now = 100;
            host.alarms.remove(100L).run();
            assertEquals(1, calls.get());
            assertTrue(host.alarms.containsKey(200L));
            host.now = 200;
            session.commit();
            assertEquals(2, calls.get());
            assertTrue(host.alarms.isEmpty());
            queue.scheduleAt(300, () -> fail("Window closed"));
            var anchor = new PopupAnchor(Rect.EMPTY, Point.ZERO, PopupFlipRule.NONE);
            try (var popup = session.openPopup(anchor, new Size(50, 50), BoxWidget.create())) {
                popup.runtime().deadlines().scheduleAt(400, () -> fail("Popup closed"));
                assertEquals(2, host.alarms.size());
            }
            assertEquals(1, host.alarms.size());
        }
        assertTrue(host.alarms.isEmpty());
    }
}
