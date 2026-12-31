package org.glavo.oruto.base.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.OptimisticSignal;
import org.glavo.oruto.base.reactive.ReactiveContext;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link OptimisticSignal} FIFO composition, atomic commits, equality suppression, and guard safety.
@NotNullByDefault
final class OptimisticSignalTest {
    /// With zero patches, reads forward upstream directly.
    @Test
    void steadyStatePassesThroughUpstream() {
        var source = Signal.of("A");
        var optimistic = OptimisticSignal.of(source);

        assertSame(source, optimistic.source());
        assertEquals("A", optimistic.get());
        assertEquals("A", optimistic.peek());
        assertFalse(optimistic.isPending());
        assertEquals(0, optimistic.pendingCount());

        source.set("B");
        assertEquals("B", optimistic.get());
        assertFalse(optimistic.isPending());
    }

    /// Composes multiple FIFO patches over live upstream pushes and removes them independently.
    @Test
    void composesConcurrentFifoPatchesOverLiveUpstreamUpdates() {
        var source = Signal.of(List.of("A"));
        var optimistic = OptimisticSignal.of(source);

        Subscription p1 = optimistic.apply(list -> append(list, "B*"));
        Subscription p2 = optimistic.apply(list -> append(list, "C*"));
        assertEquals(List.of("A", "B*", "C*"), optimistic.get());
        assertEquals(2, optimistic.pendingCount());
        assertTrue(optimistic.isPending());

        // Live server update arrives while both optimistic patches remain in flight.
        source.set(List.of("A", "Server"));
        assertEquals(List.of("A", "Server", "B*", "C*"), optimistic.get());

        p1.unsubscribe();
        p1.unsubscribe(); // Idempotent.
        assertEquals(List.of("A", "Server", "C*"), optimistic.get());
        assertEquals(1, optimistic.pendingCount());

        p2.unsubscribe();
        assertEquals(List.of("A", "Server"), optimistic.get());
        assertEquals(0, optimistic.pendingCount());
        assertFalse(optimistic.isPending());
    }

    /// Atomic commit suppresses equal updates and transitions directly from optimistic to normalized server value.
    @Test
    void atomicCommitSuppressesEqualValueAndAvoidsIntermediateRollback() {
        var source = Signal.of(false);
        var optimistic = OptimisticSignal.of(source);
        var seen = new ArrayList<Boolean>();
        var runs = new AtomicInteger();

        try (var scope = new EffectScope()) {
            scope.effect(() -> {
                runs.incrementAndGet();
                seen.add(optimistic.get());
            });
            assertEquals(List.of(false), seen);

            Subscription patch = optimistic.applyValue(true);
            assertEquals(List.of(false, true), seen);
            assertTrue(optimistic.isPending());

            optimistic.commit(patch, () -> source.set(true));
            assertEquals(2, runs.get(), "Confirming matching optimistic value must not re-run downstream effect");
            assertFalse(optimistic.isPending());
            assertTrue(source.peek());
        }

        // Normalized server value transitions directly without flashing pre-optimistic value.
        var name = Signal.of("old");
        var optName = OptimisticSignal.of(name);
        var names = new ArrayList<String>();
        try (var scope = new EffectScope()) {
            scope.effect(() -> names.add(optName.get()));
            Subscription p = optName.applyValue("draft");
            optName.commit(p, () -> name.set("DRAFT"));
            assertEquals(List.of("old", "draft", "DRAFT"), names);
            assertFalse(optName.isPending());
        }
    }

    /// commit always rolls back patch on failure, and write guards leave patches unchanged.
    @Test
    void exceptionSafetyInCommitAndWriteGuards() {
        var source = Signal.of("base");
        var optimistic = OptimisticSignal.of(source);

        Subscription patch = optimistic.applyValue("optimistic");
        assertTrue(optimistic.isPending());
        assertThrows(IllegalStateException.class, () -> optimistic.commit(patch, () -> {
            throw new IllegalStateException("commit boom");
        }));
        assertFalse(optimistic.isPending());
        assertEquals("base", optimistic.get());

        // Write guard throws before internal patches list mutates.
        try (var _ = ReactiveContext.installGuard((_, _) -> {
            throw new IllegalStateException("guarded");
        })) {
            assertThrows(IllegalStateException.class, () -> optimistic.applyValue("blocked"));
        }
        assertFalse(optimistic.isPending());
        assertEquals(0, optimistic.pendingCount());
        assertEquals("base", optimistic.get());
    }

    /// Scoped patches auto-rollback on scope close and clearPending resets all overlays atomically.
    @Test
    void scopedAutoRollbackAndClearPending() {
        var source = Signal.of(0);
        var optimistic = OptimisticSignal.of(source);

        try (var scope = new EffectScope()) {
            Subscription p1 = optimistic.applyValue(scope, 10);
            assertEquals(10, optimistic.get());
            p1.unsubscribe();
            assertEquals(0, optimistic.get());

            optimistic.apply(scope, v -> v + 5);
            assertEquals(5, optimistic.get());
        }
        assertEquals(0, optimistic.get());
        assertFalse(optimistic.isPending());

        Subscription a = optimistic.apply(v -> v + 1);
        Subscription b = optimistic.apply(v -> v + 2);
        assertEquals(3, optimistic.get());
        assertEquals(2, optimistic.pendingCount());

        optimistic.clearPending();
        assertEquals(0, optimistic.get());
        assertEquals(0, optimistic.pendingCount());
        assertFalse(optimistic.isPending());
        // Old handles are idempotent no-ops after clearPending.
        a.unsubscribe();
        b.unsubscribe();
        assertEquals(0, optimistic.pendingCount());
    }

    /// Verifies fluent combinators compose naturally over OptimisticSignal and pendingSignal.
    @Test
    void supportsReadableSignalCombinators() {
        var source = Signal.of(2);
        var optimistic = OptimisticSignal.of(source);
        var doubled = optimistic.map(v -> v * 2);
        var idle = optimistic.pendingSignal().not();

        assertEquals(4, doubled.peek());
        assertTrue(idle.peek());

        Subscription patch = optimistic.apply(v -> v + 3);
        assertEquals(10, doubled.peek());
        assertFalse(idle.peek());

        patch.unsubscribe();
        assertEquals(4, doubled.peek());
        assertTrue(idle.peek());
    }

    /// Appends {@code item} to a new immutable list copy.
    private static List<String> append(List<String> list, String item) {
        var copy = new ArrayList<>(list);
        copy.add(item);
        return List.copyOf(copy);
    }
}
