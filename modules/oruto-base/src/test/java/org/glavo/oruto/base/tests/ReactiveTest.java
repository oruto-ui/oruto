package org.glavo.oruto.base.tests;

import org.glavo.oruto.base.reactive.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Black-box writer, subscription, disposal and async supersession checks.
@NotNullByDefault
class ReactiveTest {
    /// Scheduling and deferred execution both see the origin of a batched invalidation.
    @Test void mutationCauses() {
        var value = Signal.ofInt(0);
        var derived = Signal.computedInt(() -> value.get() * 2);
        var calls = new ArrayList<String>();
        var queue = new ArrayDeque<Runnable>();
        try (var scope = new EffectScope(job -> {
            calls.add("schedule:" + ReactiveContext.mutationCause());
            queue.addLast(job);
        })) {
            scope.effect(() -> calls.add(derived.get() + ":" + ReactiveContext.mutationCause()));
            Signal.batch(() -> {
                value.set(1);
                ReactiveContext.withMutationCause("nested", () -> value.set(2));
            });
            queue.removeFirst().run();
            ReactiveContext.withMutationCause("outer", () -> value.set(3));
            value.set(4);
            queue.removeFirst().run();
            assertEquals(List.of("0:null", "schedule:nested", "4:nested", "schedule:outer", "8:null"), calls);
            assertThrows(IllegalStateException.class, () -> ReactiveContext.withMutationCause("failed", () -> {
                throw new IllegalStateException();
            }));
            assertNull(ReactiveContext.mutationCause());
        }
    }

    /// Publication diagnostics are writer-scoped and never alter dependency tracking.
    @Test
    @SuppressWarnings("try")
    void scopedPublications() throws Exception {
        var signal = Signal.of("a", "title");
        var log = new ArrayList<String>();
        try (var scope = new EffectScope();
             var outer = ReactiveContext.installObserver((id, label, revision, count) -> {
                 assertTrue(id > 0);
                 log.add(label + "/" + revision + "/" + count);
             })) {
            scope.effect(signal::get);
            signal.set("a");
            signal.set("b");
            try (var inner = ReactiveContext.installObserver((id, label, revision, count) -> log.add("inner"))) {
                signal.set("c");
            }
            signal.set("d");
        }
        signal.set("e");
        assertEquals(List.of("title/1/1", "inner", "title/3/1"), log);
    }

    /// Each distinct source value publishes once, including signed zero but excluding repeated NaN.
    @Test
    void primitivesAndReferences() {
        var n = Signal.ofInt(10_000);
        var l = Signal.ofLong(6_000_000_000L);
        var f = Signal.ofFloat(0f);
        var d = Signal.ofDouble(Double.NaN);
        var flag = Signal.ofBoolean(false);
        var name = Signal.of("Ada");
        var text = Signal.computed(name::get);
        var number = Signal.computedInt(n::get);
        var size = Signal.computedLong(l::get);
        var x = Signal.computedFloat(f::get);
        var y = Signal.computedDouble(d::get);
        var visible = Signal.computedBoolean(flag::get);
        int[] runs = {0};
        try (var scope = new EffectScope()) {
            scope.effect(() -> {
                runs[0]++;
                text.get();
                number.get();
                size.get();
                x.get();
                y.get();
                visible.get();
            });
            n.set(10_000);
            l.set(l.peek());
            f.set(0);
            d.set(Double.longBitsToDouble(0x7ff8000000000001L));
            flag.set(false);
            name.set(new String("Ada"));
            assertEquals(1, runs[0]);
            assertEquals(10_001, n.inc());
            assertEquals(10_000, n.dec());
            assertEquals(6_000_000_003L, l.add(3));
            f.set(-0f);
            assertEquals(-0f, x.peek());
            d.set(0);
            assertTrue(flag.toggle());
            name.update(s -> s + "!");
            assertEquals(8, runs[0]);
            assertEquals("Ada!", text.peek());
            assertTrue(visible.peek());
        }
    }

    /// Pulling through one arm during a nested batch must never publish mixed generations.
    @Test
    void diamondAndCutoff() {
        var source = Signal.ofInt(1);
        var a = Signal.computedInt(() -> source.get() * 2);
        var b = Signal.computedInt(() -> source.get() * 3);
        var seen = new ArrayList<Integer>();
        var results = new ArrayList<Integer>();
        var sum = Signal.computedInt(() -> {
            int result = a.get() + b.get();
            seen.add(result);
            return result;
        });
        assertTrue(seen.isEmpty());
        try (var scope = new EffectScope()) {
            scope.effect(() -> results.add(sum.get()));
            source.set(2);
            Signal.batch(() -> {
                source.set(3);
                assertEquals(6, a.get());
                Signal.batch(() -> {
                    source.set(4);
                    assertEquals(20, sum.peek());
                });
                assertEquals(List.of(5, 10), results);
                source.set(5);
            });
            assertEquals(List.of(5, 10, 20, 25), seen);
            assertEquals(List.of(5, 10, 25), results);
            var parity = Signal.computedInt(() -> source.get() & 1);
            int[] recomputed = {0};
            var derived = Signal.computedBoolean(() -> {
                recomputed[0]++;
                return parity.get() != 0;
            });
            scope.effect(() -> assertTrue(derived.get()));
            source.add(2);
            assertEquals(1, recomputed[0]);
        }
        source.set(8);
        assertEquals(40, sum.peek());
    }

    /// Dead branches must not even enqueue a validation job.
    @Test
    void dropsInactiveEdges() {
        var flag = Signal.ofBoolean(true);
        var a = Signal.ofInt(1);
        var b = Signal.ofInt(2);
        var selected = Signal.computedInt(() -> flag.get() ? a.get() : b.get());
        var seen = new ArrayList<Integer>();
        var jobs = new ArrayDeque<Runnable>();
        try (var scope = new EffectScope(jobs::add)) {
            scope.effect(() -> {
                seen.add(selected.get());
                Signal.untracked(() -> { a.get(); });
                Signal.untracked(b::get);
                a.peek();
            });
            b.inc();
            assertTrue(jobs.isEmpty());
            flag.toggle();
            b.inc();
            assertEquals(1, jobs.size());
            jobs.remove().run();
            a.inc();
            assertTrue(jobs.isEmpty());
            assertEquals(List.of(1, 4), seen);
            b.inc();
        }
        jobs.remove().run();
        b.inc();
        assertTrue(jobs.isEmpty());
        assertEquals(List.of(1, 4), seen);
    }

    /// Cycles must restore the previous read collector and allow later re-evaluation.
    @Test
    void cyclesAreRecoverable() {
        var cyclic = Signal.ofBoolean(true);
        var holder = new AtomicReference<ReadableIntSignal>();
        var indirect = Signal.computedInt(() -> holder.get().get());
        holder.set(Signal.computedInt(() -> cyclic.get() ? indirect.get() : 42));
        assertThrows(ReactiveCycleException.class, indirect::peek);
        cyclic.set(false);
        assertEquals(42, indirect.get());
        var n = Signal.ofInt(1);
        var seen = new ArrayList<Integer>();
        try (var scope = new EffectScope()) {
            scope.effect(() -> seen.add(n.get()));
            n.inc();
            assertEquals(List.of(1, 2), seen);
        }
    }

    /// A downstream catch recovers when a failing upstream computed input changes or recovers.
    @Test
    void throwingComputedRecoversDownstream() {
        var failUpstream = Signal.ofBoolean(false);
        var upstream = Signal.computedInt(() -> {
            if (failUpstream.get()) throw new IllegalStateException("boom");
            return 7;
        });
        var recovered = Signal.computedInt(() -> {
            try {
                return upstream.get();
            } catch (IllegalStateException ex) {
                return -1;
            }
        });
        assertEquals(7, recovered.get());
        failUpstream.set(true);
        assertEquals(-1, recovered.get());
        failUpstream.set(false);
        assertEquals(7, recovered.get());
    }

    /// Deferred effect execution runs inside a batch without false cycle errors or torn multi-writes.
    @Test
    void deferredEffectBatchesWritesWithoutFalseCycle() {
        var jobs = new ArrayList<Runnable>();
        var a = Signal.ofInt(1);
        var b = Signal.ofInt(10);
        var snapshots = new ArrayList<String>();
        try (var scope = new EffectScope(jobs::add)) {
            scope.effect(() -> {
                if (a.get() == 2) {
                    a.set(3);
                    b.set(20);
                }
            });
            scope.effect(() -> snapshots.add(a.get() + ":" + b.get()));
            jobs.clear();
            a.set(2);
            while (!jobs.isEmpty()) jobs.removeFirst().run();
            assertFalse(snapshots.contains("3:10"), "Observed torn write: " + snapshots);
            assertEquals("3:20", snapshots.getLast());
        }
    }

    /// Cleanup continues in LIFO order after failure. Uncommitted work never runs again.
    @Test
    void lifetimesAndRollback() {
        var root = new EffectScope();
        var calls = new ArrayList<String>();
        var n = Signal.ofInt(0);
        root.onDispose(() -> calls.add("root"));
        var child = root.childScope();
        child.onDispose(() -> calls.add("child"));
        child.onDispose(() -> { throw new IllegalArgumentException(); });
        root.onDispose(() -> calls.add("last"));
        assertThrows(IllegalStateException.class, () -> {
            try (var tx = root.beginTentativeChild()) {
                tx.scope().onDispose(() -> calls.add("rollback"));
                tx.scope().effect(() -> calls.add("temp " + n.get()));
                throw new IllegalStateException();
            }
        });
        try (var tx = root.beginTentativeChild()) {
            tx.scope().effect(() -> calls.add("active " + n.get()));
            tx.commit();
        }
        n.inc();
        assertThrows(IllegalArgumentException.class, root::close);
        assertTrue(root.isDisposed());
        assertTrue(child.isDisposed());
        root.close();
        n.inc();
        assertEquals(List.of("temp 0", "rollback", "active 0", "active 1", "last", "child", "root"), calls);
    }

    /// Cleanup writes only reach surviving subscribers after the entire subtree disconnects.
    @Test
    void disposalDoesNotWakeDyingEffects() {
        var source = Signal.ofInt(0);
        var dying = new ArrayList<Integer>();
        var survivors = new ArrayList<Integer>();
        try (var root = new EffectScope()) {
            root.effect(() -> survivors.add(source.get()));
            var child = root.childScope();
            child.effect(() -> dying.add(source.get()));
            child.onDispose(source::inc);
            child.close();
            assertEquals(List.of(0), dying);
            assertEquals(List.of(0, 1), survivors);
        }
    }

    /// A failing subscriber must not strand a healthy sibling in the propagation queue.
    @Test
    void failingEffectDoesNotStarveSibling() {
        var source = Signal.ofInt(0);
        var seen = new ArrayList<Integer>();
        try (var scope = new EffectScope()) {
            scope.effect(() -> seen.add(source.get()));
            scope.effect(() -> {
                if (source.get() == 1) throw new IllegalStateException();
            });
            assertThrows(IllegalStateException.class, source::inc);
            source.inc();
            assertEquals(List.of(0, 1, 2), seen);
        }
    }

    /// Epoch and owner checks protect the writer against late completions.
    @Test
    void newerRequestsWin() {
        var owner = new EffectScope();
        var slot = LatestTaskSlot.in(owner);
        var slow = slot.start();
        var fast = slot.start();
        assertEquals(1, slow.epoch());
        assertEquals(2, fast.epoch());
        assertTrue(slow.cancellationToken().isCancelled());
        assertTrue(slow.taskScope().isDisposed());
        var results = new ArrayList<String>();
        assertTrue(slot.runIfCurrent(fast.epoch(), () -> results.add("fast")));
        assertFalse(slot.runIfCurrent(slow.epoch(), () -> results.add("slow")));
        assertEquals(List.of("fast"), results);
        owner.close();
        assertTrue(fast.cancellationToken().isCancelled());
        assertTrue(fast.taskScope().isDisposed());
        assertFalse(slot.isCurrent(fast.epoch()));
        assertThrows(IllegalStateException.class, slot::start);
    }

    /// Each guard has its own cutoff. Nested scopes cannot relax outer restrictions.
    @Test
    @SuppressWarnings("try")
    void guardsAndThreadAffinity() throws Exception {
        var existing = Signal.ofInt(0);
        try (var outer = ReactiveContext.installGuard((signal, local) -> {
            if (!local) throw new IllegalStateException();
        })) {
            assertThrows(IllegalStateException.class, () -> {
                var old = Signal.of("new");
                try (var denied = ReactiveContext.installGuard((s, local) -> {
                    if (!local) throw new IllegalStateException();
                })) {
                    old.update(value -> fail("Update callback should not run"));
                }
            });
            var created = Signal.ofInt(1);
            created.inc();
            try (var inner = ReactiveContext.installGuard((signal, local) -> {
                if (signal == created) assertFalse(local);
                else if (signal != existing) assertTrue(local);
            })) {
                created.inc();
                Signal.ofLong(0).inc();
                assertThrows(IllegalStateException.class, () -> existing.set(0));
            }
        }
        existing.inc();
        var work = new FutureTask<>(existing::inc);
        Thread.startVirtualThread(work);
        assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class, work::get).getCause());
        assertEquals(1, existing.peek());
    }

    /// Acyclic effect chains must converge without false cycle errors regardless of subscription order.
    @Test
    void acyclicEffectChainDoesNotThrowCycle() {
        for (boolean downstreamFirst : new boolean[]{false, true}) {
            var a = Signal.ofInt(1);
            var b = Signal.ofInt(0);
            var observed = new ArrayList<String>();
            try (var scope = new EffectScope()) {
                if (downstreamFirst) {
                    scope.effect(() -> observed.add(a.get() + ":" + b.get()));
                    scope.effect(() -> b.set(a.get() * 10));
                } else {
                    scope.effect(() -> b.set(a.get() * 10));
                    scope.effect(() -> observed.add(a.get() + ":" + b.get()));
                }
                observed.clear();
                a.set(2);
                assertEquals(20, b.peek());
                assertEquals("2:20", observed.getLast());
            }
        }
    }

    /// Initial effect failure must dispose immediately without re-dispatching inside flush.
    @Test
    void failingInitialEffectDoesNotRedispatch() {
        var source = Signal.ofInt(0);
        var runs = new ArrayList<Integer>();
        try (var scope = new EffectScope()) {
            assertThrows(IllegalStateException.class, () -> scope.effect(() -> {
                runs.add(source.get());
                source.set(1);
                throw new IllegalStateException("initial boom");
            }));
            assertEquals(List.of(0), runs);
            source.set(2);
            assertEquals(List.of(0), runs);
        }
    }

    /// Detaching many child scopes keeps LIFO ordering and drops them cleanly.
    @Test
    void detachesManyChildScopesInLifoOrder() {
        var closed = new ArrayList<Integer>();
        try (var parent = new EffectScope()) {
            var children = new ArrayList<EffectScope>();
            for (int i = 0; i < 64; i++) {
                int id = i;
                var child = parent.childScope();
                child.onDispose(() -> closed.add(id));
                children.add(child);
            }
            children.get(10).close();
            children.get(50).close();
            assertEquals(List.of(10, 50), closed);
            closed.clear();
        }
        assertEquals(62, closed.size());
        assertEquals(63, closed.getFirst());
        assertEquals(0, closed.getLast());
    }
}
