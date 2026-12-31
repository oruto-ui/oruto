package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DeferredSignal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link DeferredSignal}, next-frame yielding in {@link UIRuntime}, coalescing, debounce, and idle fast path.
@NotNullByDefault
final class DeferredSignalTest {
    /// Urgent consumers commit in Frame 1 while deferred consumers catch up in Frame 2 with zero idle cost.
    @Test
    void urgentFrameYieldsBeforeDeferredCommit() {
        var source = Signal.of("");
        var urgentSeen = new ArrayList<String>();
        var deferredSeen = new ArrayList<String>();
        var deferredRef = new AtomicReference<DeferredSignal<String>>();

        var root = new ContainerWidget() {
            @Override
            protected void onMount() {
                var deferred = DeferredSignal.of(runtime(), mountScope(), source);
                deferredRef.set(deferred);
                mountScope().effect(() -> urgentSeen.add(source.get()));
                mountScope().effect(() -> deferredSeen.add(deferred.get()));
            }
        };

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);
            assertEquals(List.of(""), urgentSeen);
            assertEquals(List.of(""), deferredSeen);
            assertFalse(ui.hasPendingWork());

            var deferred = deferredRef.get();
            ui.runEventBatch(() -> source.set("hello"));
            ui.commitFrame(2_000_000L);

            assertEquals(List.of("", "hello"), urgentSeen, "Urgent consumer must update in Frame 1");
            assertEquals(List.of(""), deferredSeen, "Deferred consumer must stay on prior value in Frame 1");
            assertTrue(deferred.isStale().peek());
            assertTrue(ui.hasPendingWork());

            ui.commitFrame(3_000_000L);
            assertEquals(List.of("", "hello"), deferredSeen, "Deferred consumer must catch up in Frame 2");
            assertFalse(deferred.isStale().peek());
            assertFalse(ui.hasPendingWork(), "Settled runtime must have zero pending work");
        }
    }

    /// Intermediate writes coalesce into one downstream run and reverting before Frame 2 cancels updates.
    @Test
    void coalescesIntermediateWritesAndCancelsRevertedValue() {
        var source = Signal.of("");
        var runs = new AtomicInteger();
        var values = new ArrayList<String>();

        try (var ui = new UIRuntime(); var scope = new EffectScope()) {
            var deferred = DeferredSignal.of(ui, scope, source);
            scope.effect(() -> {
                runs.incrementAndGet();
                values.add(deferred.get());
            });
            assertEquals(1, runs.get());

            // Coalesce multiple edits before committing.
            source.set("a");
            source.set("ab");
            source.set("abc");
            assertTrue(deferred.isStale().peek());
            ui.commitFrame(1_000_000L);
            assertEquals(2, runs.get());
            assertEquals(List.of("", "abc"), values);
            assertFalse(deferred.isStale().peek());

            // Write and revert before commit: zero downstream re-computation.
            source.set("abcd");
            source.set("abc");
            assertFalse(deferred.isStale().peek());
            ui.commitFrame(2_000_000L);
            assertEquals(2, runs.get());
            assertEquals(List.of("", "abc"), values);
        }
    }

    /// With no urgent observer on the source, a single commitFrame settles deferred work immediately.
    @Test
    void idleFastPathSettlesInSingleCommit() {
        var source = Signal.of("initial");
        var observed = new ArrayList<String>();

        try (var ui = new UIRuntime(); var scope = new EffectScope()) {
            var deferred = DeferredSignal.of(ui, scope, source);
            scope.effect(() -> observed.add(deferred.get()));
            assertEquals(List.of("initial"), observed);

            source.set("next");
            assertTrue(ui.hasPendingWork());
            assertNotNull(ui.commitFrame(1_000_000L));
            assertEquals(List.of("initial", "next"), observed);
            assertFalse(deferred.isStale().peek());
            assertFalse(ui.hasPendingWork());
        }
    }

    /// Debounced DeferredSignal waits for minDelay on DeadlineScheduler while flushNow applies immediately.
    @Test
    void debouncesWithDeadlineSchedulerAndSupportsFlushNow() {
        var source = Signal.of("");
        var observed = new ArrayList<String>();
        long[] now = {0L};

        try (var ui = new UIRuntime(); var scope = new EffectScope()) {
            ui.setMonotonicClock(() -> now[0]);
            var deferred = DeferredSignal.of(ui, scope, source, Duration.ofMillis(100));
            scope.effect(() -> observed.add(deferred.get()));

            source.set("q");
            assertTrue(deferred.isStale().peek());
            now[0] = 50_000_000L;
            assertFalse(ui.dispatchDueDeadlines(now[0]));
            assertEquals(List.of(""), observed);

            // Push deadline forward with a newer keystroke.
            source.set("qu");
            now[0] = 120_000_000L;
            assertFalse(ui.dispatchDueDeadlines(now[0]));
            assertEquals(List.of(""), observed);

            now[0] = 150_000_000L;
            assertTrue(ui.dispatchDueDeadlines(now[0]));
            assertEquals(List.of("", "qu"), observed);
            assertFalse(deferred.isStale().peek());

            // flushNow cancels pending delay timer and applies synchronously.
            source.set("query");
            assertTrue(deferred.isStale().peek());
            deferred.flushNow();
            assertEquals(List.of("", "qu", "query"), observed);
            assertFalse(deferred.isStale().peek());
            now[0] = 500_000_000L;
            assertFalse(ui.dispatchDueDeadlines(now[0]));
        }
    }
}
