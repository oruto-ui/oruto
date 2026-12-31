package org.glavo.oruto.base.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link Signal#computedWithPrevious} for seeding, hysteresis, reference stabilization, and recovery.
@NotNullByDefault
final class ComputedWithPreviousTest {
    /// Immutable sample record used to test reference stabilization.
    @NotNullByDefault
    private record Summary(int total, String label) {}

    /// Unseeded computedWithPrevious receives null on first pull and the previous result thereafter.
    @Test
    void unseededReceivesNullThenPreviousValue() {
        var source = Signal.ofInt(10);
        var seenPrevious = new ArrayList<@Nullable Integer>();
        var runningMax = Signal.<Integer>computedWithPrevious(prev -> {
            seenPrevious.add(prev);
            int next = source.get();
            return prev == null ? next : Math.max(prev, next);
        });

        var observed = new ArrayList<Integer>();
        try (var scope = new EffectScope()) {
            scope.effect(() -> observed.add(runningMax.get()));
            assertEquals(List.of(10), observed);
            assertEquals(1, seenPrevious.size());
            assertNull(seenPrevious.getFirst());

            // Lower value keeps previous max (10), suppressing downstream effect execution.
            source.set(5);
            assertEquals(List.of(10), observed);
            assertEquals(10, seenPrevious.getLast());

            // Higher value advances max and notifies downstream.
            source.set(25);
            assertEquals(List.of(10, 25), observed);
            assertEquals(10, seenPrevious.getLast());
        }
    }

    /// Seeded computedWithPrevious supports hysteresis thresholds without downstream jitter.
    @Test
    void seededHysteresisSuppressesBoundaryJitter() {
        var width = Signal.ofFloat(600f);
        var compact = Signal.computedWithPrevious(Boolean.TRUE, prev -> {
            float w = width.get();
            if (prev) return w < 660f;
            return w < 620f;
        });

        var notifications = new AtomicInteger();
        var values = new ArrayList<Boolean>();
        try (var scope = new EffectScope()) {
            scope.effect(() -> {
                notifications.incrementAndGet();
                values.add(compact.get());
            });
            assertEquals(List.of(true), values);
            assertEquals(1, notifications.get());

            // Moving into the deadband [620, 660) stays compact with zero downstream re-run.
            width.set(640f);
            assertEquals(1, notifications.get());
            assertEquals(Boolean.TRUE, compact.peek());

            // Crossing above 660 flips to expanded.
            width.set(670f);
            assertEquals(2, notifications.get());
            assertEquals(List.of(true, false), values);

            // Dropping back into the deadband [620, 660) stays expanded with zero downstream re-run.
            width.set(640f);
            assertEquals(2, notifications.get());
            assertEquals(Boolean.FALSE, compact.peek());

            // Dropping below 620 flips back to compact.
            width.set(610f);
            assertEquals(3, notifications.get());
            assertEquals(List.of(true, false, true), values);
        }
    }

    /// Returning prev when semantically equal stabilizes references and suppresses downstream effects.
    @Test
    void referenceStabilizationSuppressesDownstreamEffects() {
        var raw = Signal.of(List.of(1, 2, 3));
        var stabilized = Signal.computedWithPrevious(new Summary(0, "empty"), prev -> {
            int sum = 0;
            for (int v : raw.get()) sum += v;
            String label = sum == 0 ? "empty" : "sum=" + sum;
            if (prev.total() == sum && prev.label().equals(label)) {
                return prev;
            }
            return new Summary(sum, label);
        });

        var effectRuns = new AtomicInteger();
        var seenRefs = new ArrayList<Summary>();
        try (var scope = new EffectScope()) {
            scope.effect(() -> {
                effectRuns.incrementAndGet();
                seenRefs.add(stabilized.get());
            });
            assertEquals(1, effectRuns.get());
            Summary initialRef = seenRefs.getFirst();

            // Same sum with new list instance returns prev verbatim and skips downstream effect.
            raw.set(List.of(2, 2, 2));
            assertEquals(1, effectRuns.get());
            assertSame(initialRef, stabilized.peek());

            // Distinct sum produces a new instance and triggers downstream effect.
            raw.set(List.of(10));
            assertEquals(2, effectRuns.get());
            assertEquals(new Summary(10, "sum=10"), seenRefs.getLast());
        }
    }

    /// Exceptions keep initialized false on pull 1 and preserve the last committed value on later pulls.
    @Test
    void exceptionRecoveryPreservesSeedAndLastCommittedValue() {
        var trigger = Signal.ofInt(0);
        var fail = new AtomicBoolean(true);
        var seenPrev = new ArrayList<String>();
        var derived = Signal.computedWithPrevious("seed", prev -> {
            seenPrev.add(prev);
            int v = trigger.get();
            if (fail.get()) throw new IllegalStateException("boom " + v);
            return prev + ":" + v;
        });

        // Pull 1 throws: seed must be passed again on retry.
        assertThrows(IllegalStateException.class, derived::peek);
        assertEquals(List.of("seed"), seenPrev);

        fail.set(false);
        assertEquals("seed:0", derived.peek());
        assertEquals(List.of("seed", "seed"), seenPrev);

        // Pull 2 throws: last committed "seed:0" must stay intact for pull 3.
        fail.set(true);
        trigger.set(1);
        assertThrows(IllegalStateException.class, derived::peek);
        assertEquals(List.of("seed", "seed", "seed:0"), seenPrev);

        fail.set(false);
        trigger.set(2);
        assertEquals("seed:0:2", derived.peek());
        assertEquals(List.of("seed", "seed", "seed:0", "seed:0"), seenPrev);
    }
}
