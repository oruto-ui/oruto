package org.glavo.oruto.base.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.base.reactive.WatchOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link EffectScope#watch}, {@link WatchOptions}, {@link EffectScope#childScope(java.util.function.Consumer)},
/// pause/resume coalescing, untracked callbacks, and LIFO cleanup ordering.
@NotNullByDefault
final class EffectScopeWatchTest {
    /// Default lazy watch skips initial run, delivers (previous, current), and ignores equal updates.
    @Test
    void lazyDefaultDeliversPreviousAndCurrentAndSkipsEqual() {
        var count = Signal.ofInt(0);
        var events = new ArrayList<String>();
        try (var scope = new EffectScope()) {
            scope.watch(count::get, (prev, next) -> events.add(prev + "->" + next));
            assertEquals(List.of(), events);

            count.set(1);
            assertEquals(List.of("0->1"), events);

            count.set(1);
            assertEquals(List.of("0->1"), events);

            count.set(2);
            assertEquals(List.of("0->1", "1->2"), events);
        }
        count.set(3);
        assertEquals(List.of("0->1", "1->2"), events);
    }

    /// Reads inside either BiConsumer or WatchCallback callbacks never subscribe the watcher.
    @Test
    void callbackReadsAreUntracked() {
        var source = Signal.of("a");
        var other = Signal.ofInt(100);
        var plainRuns = new AtomicInteger();
        var scopedRuns = new AtomicInteger();
        try (var scope = new EffectScope()) {
            scope.watch(source, (prev, next) -> {
                plainRuns.incrementAndGet();
                other.get();
            }, WatchOptions.IMMEDIATE);
            scope.watch(source, (prev, next, run) -> {
                scopedRuns.incrementAndGet();
                other.get();
            }, WatchOptions.IMMEDIATE);
            assertEquals(1, plainRuns.get());
            assertEquals(1, scopedRuns.get());

            other.set(200);
            assertEquals(1, plainRuns.get(), "Plain watch callback must not track unrelated signals");
            assertEquals(1, scopedRuns.get(), "Scoped watch callback must not track unrelated signals");

            source.set("b");
            assertEquals(2, plainRuns.get());
            assertEquals(2, scopedRuns.get());
        }
    }

    /// Equal selector output keeps runScope alive; distinct changes close prior runScope in LIFO order.
    @Test
    void equalSelectorOutputPreservesRunScopeAndExceptionRollsBack() {
        var items = Signal.of(List.of("a", "b"));
        var events = new ArrayList<String>();
        var throwOnNext = new AtomicBoolean(false);
        try (var scope = new EffectScope()) {
            scope.watch(() -> items.get().size(), (prev, next, run) -> {
                events.add("enter:" + prev + "->" + next);
                run.onDispose(() -> events.add("cleanup1:" + next));
                run.onDispose(() -> events.add("cleanup2:" + next));
                if (throwOnNext.get()) {
                    throw new IllegalStateException("callback failure");
                }
            }, WatchOptions.IMMEDIATE);
            assertEquals(List.of("enter:null->2"), events);

            // Different list content with identical size must NOT close runScope or re-run callback.
            items.set(List.of("x", "y"));
            assertEquals(List.of("enter:null->2"), events);

            // Changing size closes prior runScope LIFO before opening the next one.
            items.set(List.of("x", "y", "z"));
            assertEquals(List.of("enter:null->2", "cleanup2:2", "cleanup1:2", "enter:2->3"), events);

            // Exception inside callback rolls back partial runScope cleanups immediately.
            throwOnNext.set(true);
            assertThrows(IllegalStateException.class, () -> items.set(List.of("only")));
            assertEquals(List.of(
                    "enter:null->2",
                    "cleanup2:2", "cleanup1:2", "enter:2->3",
                    "cleanup2:3", "cleanup1:3", "enter:3->1",
                    "cleanup2:1", "cleanup1:1"), events);
        }
        // Scope disposal after failed run must not double-run rolled-back cleanups.
        assertEquals(9, events.size());
    }

    /// IMMEDIATE fires synchronously with previous == null and continues observing changes.
    @Test
    void immediateOptionFiresWithNullPreviousThenTracksChanges() {
        var value = Signal.of("first");
        var events = new ArrayList<String>();
        try (var scope = new EffectScope()) {
            scope.watch(value, (prev, next) -> events.add(prev + "->" + next), WatchOptions.IMMEDIATE);
            assertEquals(List.of("null->first"), events);

            value.set("second");
            assertEquals(List.of("null->first", "first->second"), events);
        }
    }

    /// ONCE and IMMEDIATE_ONCE disconnect upstream after one callback while keeping runScope alive until disposal.
    @Test
    void onceAndImmediateOnceDisconnectUpstreamAndRetainRunScope() {
        var value = Signal.ofInt(1);
        var plainOnce = new ArrayList<String>();
        var scopedOnce = new ArrayList<String>();
        var immediateOnce = new ArrayList<String>();

        try (var scope = new EffectScope()) {
            scope.watch(value::get, (p, n) -> plainOnce.add(p + "->" + n), WatchOptions.ONCE);
            Subscription scopedSub = scope.watch(value::get, (p, n, run) -> {
                scopedOnce.add("run:" + p + "->" + n);
                run.onDispose(() -> scopedOnce.add("dispose:" + n));
            }, WatchOptions.ONCE);
            scope.watch(value::get, (p, n, run) -> {
                immediateOnce.add("run:" + p + "->" + n);
                run.onDispose(() -> immediateOnce.add("dispose:" + n));
            }, WatchOptions.IMMEDIATE_ONCE);

            assertEquals(List.of(), plainOnce);
            assertEquals(List.of(), scopedOnce);
            assertEquals(List.of("run:null->1"), immediateOnce);

            value.set(2);
            assertEquals(List.of("1->2"), plainOnce);
            assertEquals(List.of("run:1->2"), scopedOnce);
            assertEquals(List.of("run:null->1"), immediateOnce, "IMMEDIATE_ONCE must not fire again");

            // Further upstream changes must not fire any of the one-shot watches or close runScopes.
            value.set(3);
            assertEquals(List.of("1->2"), plainOnce);
            assertEquals(List.of("run:1->2"), scopedOnce);
            assertEquals(List.of("run:null->1"), immediateOnce);

            // Manual unsubscribe releases scopedOnce's retained runScope immediately and idempotently.
            scopedSub.unsubscribe();
            scopedSub.unsubscribe();
            assertEquals(List.of("run:1->2", "dispose:2"), scopedOnce);
            assertEquals(List.of("run:null->1"), immediateOnce);
        }

        // Closing parent releases immediateOnce's retained runScope.
        assertEquals(List.of("run:null->1", "dispose:1"), immediateOnce);
    }

    /// Pausing coalesces writes into one (beforePause, latest) delivery and resumes nested runScope effects.
    @Test
    void pauseCoalescesChangesAndResumesNestedRunScopeEffects() {
        var source = Signal.ofInt(0);
        var nested = Signal.ofInt(10);
        var watchEvents = new ArrayList<String>();
        var nestedEvents = new ArrayList<Integer>();

        try (var scope = new EffectScope()) {
            scope.watch(source::get, (prev, next, run) -> {
                watchEvents.add(prev + "->" + next);
                run.effect(() -> nestedEvents.add(nested.get()));
            }, WatchOptions.IMMEDIATE);
            assertEquals(List.of("null->0"), watchEvents);
            assertEquals(List.of(10), nestedEvents);

            // Pause without changing source: changing nested must resume cleanly on unpause.
            scope.setPaused(true);
            nested.set(20);
            nested.set(30);
            assertEquals(List.of(10), nestedEvents);

            scope.setPaused(false);
            assertEquals(List.of("null->0"), watchEvents);
            assertEquals(List.of(10, 30), nestedEvents);

            // Pause and mutate source multiple times: single coalesced (0, 3) delivery on resume.
            scope.setPaused(true);
            source.set(1);
            source.set(2);
            source.set(3);
            assertEquals(List.of("null->0"), watchEvents);

            scope.setPaused(false);
            assertEquals(List.of("null->0", "0->3"), watchEvents);
            assertEquals(List.of(10, 30, 30), nestedEvents);
        }
    }

    /// Interleaved onDispose and watch cleanups execute in strict LIFO order.
    @Test
    void lifoCleanupOrderIsPreserved() {
        var source = Signal.of("v1");
        var order = new ArrayList<String>();
        try (var scope = new EffectScope()) {
            scope.onDispose(() -> order.add("A"));
            scope.watch(source, (prev, next, run) -> run.onDispose(() -> order.add("W:" + next)),
                    WatchOptions.IMMEDIATE);
            scope.onDispose(() -> order.add("C"));
            source.set("v2");
            assertEquals(List.of("W:v1"), order);
            order.clear();
        }
        assertEquals(List.of("C", "W:v2", "A"), order);
    }

    /// WatchOptions copy helpers and custom childScope(scheduler) dispatch cleanly.
    @Test
    void watchOptionsAndCustomSchedulerChildScope() {
        assertEquals(WatchOptions.IMMEDIATE, WatchOptions.DEFAULT.withImmediate(true));
        assertEquals(WatchOptions.ONCE, WatchOptions.DEFAULT.withOnce(true));
        assertEquals(WatchOptions.IMMEDIATE_ONCE, WatchOptions.IMMEDIATE.withOnce(true));
        assertSame(WatchOptions.IMMEDIATE, WatchOptions.IMMEDIATE.withImmediate(true));

        var source = Signal.ofInt(0);
        var queued = new ArrayList<Runnable>();
        var seen = new ArrayList<@Nullable Integer>();
        try (var parent = new EffectScope()) {
            EffectScope child = parent.childScope(queued::add);
            child.effect(() -> seen.add(source.get()));
            assertEquals(List.of(0), seen);
            assertTrue(queued.isEmpty());

            source.set(1);
            assertEquals(List.of(0), seen);
            assertEquals(1, queued.size());
            queued.removeFirst().run();
            assertEquals(List.of(0, 1), seen);
        }
    }
}
