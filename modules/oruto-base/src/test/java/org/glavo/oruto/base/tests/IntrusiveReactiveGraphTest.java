package org.glavo.oruto.base.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReactiveCycleException;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests intrusive orthogonal doubly-linked reactive graph invariants, topology mutations,
/// nested deduplication, exception/cycle recovery, self-disposal, and high fan-in scaling.
@NotNullByDefault
final class IntrusiveReactiveGraphTest {
    /// Duplicate reads and nested computed evaluations deduplicate cleanly without leaking activeLink.
    @Test
    void deduplicatesRepeatedAndNestedReads() {
        var a = Signal.ofInt(1);
        var b = Signal.ofInt(2);
        var runs = new AtomicInteger();

        var sum = Signal.computedInt(() -> {
            runs.incrementAndGet();
            return a.get() + b.get() + a.get();
        });

        try (var scope = new EffectScope()) {
            var observed = new ArrayList<Integer>();
            scope.effect(() -> observed.add(sum.get()));
            assertEquals(List.of(4), observed);
            assertEquals(1, runs.get());

            a.set(5);
            assertEquals(List.of(4, 12), observed);
            assertEquals(2, runs.get(), "Duplicate read of 'a' must invalidate once");
        }

        // Nested computedB reads the same source `s` inside computedA (both tracked and untracked).
        var s = Signal.ofInt(1);
        var bRuns = new AtomicInteger();
        var aRuns = new AtomicInteger();
        var compB = Signal.computedInt(() -> {
            bRuns.incrementAndGet();
            return s.get() * 10;
        });
        var compA = Signal.computedInt(() -> {
            aRuns.incrementAndGet();
            int first = s.get();
            int nested = compB.get();
            int untracked = Signal.untracked(compB::get);
            int second = s.get();
            return first + nested + untracked + second;
        });

        try (var scope = new EffectScope()) {
            var observed = new ArrayList<Integer>();
            scope.effect(() -> observed.add(compA.get()));
            assertEquals(List.of(22), observed);
            assertEquals(1, aRuns.get());
            assertEquals(1, bRuns.get());

            s.set(3);
            assertEquals(List.of(22, 66), observed);
            assertEquals(2, aRuns.get());
            assertEquals(2, bRuns.get());
        }
    }

    /// Dynamic leading deletion, adjacent swap, full reversal, middle insertion, and full disconnect work cleanly.
    @Test
    void handlesDynamicTopologyMutations() {
        var a = Signal.ofInt(1);
        var b = Signal.ofInt(2);
        var c = Signal.ofInt(3);
        var d = Signal.ofInt(4);
        var mode = Signal.of("abcd");
        var upstreamComputedEvaluations = new AtomicInteger();
        var wrappedA = Signal.computedInt(() -> {
            upstreamComputedEvaluations.incrementAndGet();
            return a.get();
        });
        var wrappedB = Signal.computedInt(() -> b.get());

        var result = Signal.computedInt(() -> switch (mode.get()) {
            case "abcd" -> wrappedA.get() + wrappedB.get() + c.get() + d.get();
            case "bcd" -> wrappedB.get() + c.get() + d.get();
            case "ba" -> wrappedB.get() + wrappedA.get();
            case "dcba" -> d.get() + c.get() + wrappedB.get() + wrappedA.get();
            case "ac" -> wrappedA.get() + c.get();
            case "abc" -> wrappedA.get() + wrappedB.get() + c.get();
            default -> 0;
        });

        try (var scope = new EffectScope()) {
            var observed = new ArrayList<Integer>();
            scope.effect(() -> observed.add(result.get()));
            assertEquals(10, observed.getLast());

            // [A, B, C, D] -> [B, C, D] (1-step lookahead drops A).
            mode.set("bcd");
            assertEquals(9, observed.getLast());
            int evalsBefore = upstreamComputedEvaluations.get();
            a.set(100);
            assertEquals(9, observed.getLast(), "Disconnected A must not trigger updates");
            assertEquals(evalsBefore, upstreamComputedEvaluations.get());

            // [B, C, D] -> [B, A] -> [D, C, B, A] (adjacent reorder & full reversal without spurious churn).
            a.set(1);
            mode.set("ba");
            assertEquals(3, observed.getLast());
            mode.set("dcba");
            assertEquals(10, observed.getLast());
            d.set(5);
            assertEquals(11, observed.getLast());
            a.set(2);
            assertEquals(12, observed.getLast());

            // [A, C] -> [A, B, C] (middle insertion).
            mode.set("ac");
            assertEquals(5, observed.getLast());
            mode.set("abc");
            assertEquals(7, observed.getLast());
            b.set(10);
            assertEquals(15, observed.getLast());

            // Complete disconnect.
            mode.set("none");
            assertEquals(0, observed.getLast());
            a.set(99);
            b.set(99);
            c.set(99);
            d.set(99);
            assertEquals(0, observed.getLast());
        }
    }

    /// Exceptions mid-evaluation, cycles, and observeFailed recovery leave the graph consistent and usable.
    @Test
    void recoversFromExceptionsCyclesAndUpstreamFailures() {
        var shouldFail = Signal.ofBoolean(false);
        var a = Signal.ofInt(1);
        var b = Signal.ofInt(2);
        var c = Signal.ofInt(3);

        var failingUpstream = Signal.computedInt(() -> {
            int val = b.get();
            if (shouldFail.get()) throw new IllegalStateException("upstream boom");
            return val;
        });
        var recovering = Signal.computedInt(() -> {
            int first = a.get();
            int second;
            try {
                second = failingUpstream.get();
            } catch (IllegalStateException _) {
                return -first;
            }
            return first + second + c.get();
        });

        try (var scope = new EffectScope()) {
            var seen = new ArrayList<Integer>();
            scope.effect(() -> seen.add(recovering.get()));
            assertEquals(List.of(6), seen);

            shouldFail.set(true);
            assertEquals(List.of(6, -1), seen);

            // Stale C link was trimmed on exception path.
            c.set(10);
            assertEquals(List.of(6, -1), seen);

            // Recovery re-evaluates cleanly and reattaches C.
            shouldFail.set(false);
            assertEquals(List.of(6, -1, 13), seen);
            c.set(20);
            assertEquals(List.of(6, -1, 13, 23), seen);
        }

        // Self-cycle and mutual 2-node cycle throw cleanly without poisoning later reads.
        var selfRef = new AtomicReference<ReadableIntSignal>();
        var self = Signal.computedInt(() -> selfRef.get().get() + 1);
        selfRef.set(self);
        assertThrows(ReactiveCycleException.class, self::get);

        var xRef = new AtomicReference<ReadableIntSignal>();
        var yRef = new AtomicReference<ReadableIntSignal>();
        var x = Signal.computedInt(() -> yRef.get().get() + 1);
        var y = Signal.computedInt(() -> xRef.get().get() + 1);
        xRef.set(x);
        yRef.set(y);
        assertThrows(ReactiveCycleException.class, x::get);

        // Graph remains healthy on unrelated nodes after cycles.
        assertEquals(2, a.get() + 1);
    }

    /// Self-disposal inside evaluate() ignores subsequent reads and leaves zero active subscriptions.
    @Test
    void effectSelfDisposalDuringEvaluateLeavesNoSubscriptions() {
        var s1 = Signal.ofInt(1);
        var s2 = Signal.ofInt(2);
        var runs = new AtomicInteger();
        var trigger = new AtomicBoolean(false);
        var subRef = new AtomicReference<Subscription>();

        try (var scope = new EffectScope()) {
            subRef.set(scope.effect(() -> {
                runs.incrementAndGet();
                s1.get();
                if (trigger.get()) {
                    subRef.get().unsubscribe();
                }
                s2.get();
            }));
            assertEquals(1, runs.get());

            trigger.set(true);
            s1.set(10);
            assertEquals(2, runs.get());

            s1.set(20);
            s2.set(30);
            assertEquals(2, runs.get(), "Self-disposed effect must ignore subsequent reads and mutations");
        }

        // Per-run cleanup self-disposing during re-run.
        var outer = Signal.ofInt(0);
        var scopedRuns = new AtomicInteger();
        var scopedSub = new AtomicReference<Subscription>();
        try (var scope = new EffectScope()) {
            scopedSub.set(scope.effect(rs -> {
                int v = outer.get();
                scopedRuns.incrementAndGet();
                rs.onDispose(() -> {
                    if (v == 0) scopedSub.get().unsubscribe();
                });
            }));
            assertEquals(1, scopedRuns.get());

            outer.set(1);
            assertEquals(1, scopedRuns.get());
            outer.set(2);
            assertEquals(1, scopedRuns.get());
        }
    }

    /// High fan-in computed with 2,000 signals and duplicate reads remains linear without O(K^2) blowup.
    @Test
    void highFanInScalingRemainsLinear() {
        int count = 2_000;
        var signals = new IntSignal[count];
        for (int i = 0; i < count; i++) {
            signals[i] = Signal.ofInt(1);
        }
        var sum = Signal.computedInt(() -> {
            int total = 0;
            for (int i = 0; i < count; i++) {
                total += signals[i].get();
            }
            // Non-adjacent duplicate reads exercise O(1) activeLink deduplication.
            total += signals[0].get();
            total += signals[count - 1].get();
            return total;
        });

        try (var scope = new EffectScope()) {
            var latest = new AtomicInteger();
            scope.effect(() -> latest.set(sum.get()));
            assertEquals(count + 2, latest.get());

            long start = System.nanoTime();
            for (int i = 1; i <= 100; i++) {
                signals[count / 2].set(i);
            }
            long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
            assertEquals(count + 2 + 99, latest.get());
            assertTrue(elapsedMs < 2_000L, "High fan-in updates took unexpectedly long: " + elapsedMs + "ms");
        }
    }
}
