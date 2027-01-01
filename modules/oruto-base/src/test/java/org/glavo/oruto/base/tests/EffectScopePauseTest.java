package org.glavo.oruto.base.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.LatestTaskSlot;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests nesting-safe {@link EffectScope} pause/resume semantics and dirty-effect coalescing.
@NotNullByDefault
final class EffectScopePauseTest {
    /// Suppresses effect runs across multiple writes and replays exactly once with the final value on resume.
    @Test
    void pausesAndCoalescesDirtyEffectsOnResume() {
        var source = Signal.ofInt(0);
        var runs = new AtomicInteger();
        var observed = new ArrayList<Integer>();

        try (var scope = new EffectScope()) {
            scope.effect(() -> {
                runs.incrementAndGet();
                observed.add(source.get());
            });
            assertEquals(1, runs.get());
            assertEquals(List.of(0), observed);

            scope.setPaused(true);
            assertTrue(scope.isPaused());
            assertTrue(scope.isLocallyPaused());

            for (int i = 1; i <= 10; i++) {
                source.set(i);
            }
            assertEquals(1, runs.get(), "Paused effect must not run during upstream writes");

            scope.setPaused(false);
            assertFalse(scope.isPaused());
            assertFalse(scope.isLocallyPaused());
            assertEquals(2, runs.get(), "Resuming must replay dirty effect exactly once");
            assertEquals(List.of(0, 10), observed);
        }
    }

    /// Effects whose dependencies did not change while paused do not replay on resume.
    @Test
    void unchangedEffectsDoNotReplayOnResume() {
        var dirty = Signal.ofInt(1);
        var clean = Signal.ofInt(100);
        var dirtyRuns = new AtomicInteger();
        var cleanRuns = new AtomicInteger();

        try (var scope = new EffectScope()) {
            scope.effect(() -> {
                dirty.get();
                dirtyRuns.incrementAndGet();
            });
            scope.effect(() -> {
                clean.get();
                cleanRuns.incrementAndGet();
            });
            assertEquals(1, dirtyRuns.get());
            assertEquals(1, cleanRuns.get());

            scope.setPaused(true);
            dirty.set(2);
            dirty.set(3);
            scope.setPaused(false);

            assertEquals(2, dirtyRuns.get());
            assertEquals(1, cleanRuns.get(), "Clean effect must not replay on resume");
        }
    }

    /// Pausing a parent scope must pause effects registered inside an active {@link LatestTaskSlot} handle.
    @Test
    void latestTaskSlotInheritsParentPause() {
        var source = Signal.ofInt(0);
        var runs = new AtomicInteger();
        try (var owner = new EffectScope()) {
            var slot = LatestTaskSlot.in(owner);
            var handle = slot.start();
            handle.taskScope().effect(() -> {
                source.get();
                runs.incrementAndGet();
            });
            assertEquals(1, runs.get());
            owner.setPaused(true);
            source.set(1);
            source.set(2);
            assertEquals(1, runs.get(), "Task-scoped effect must pause with parent EffectScope");
            owner.setPaused(false);
            assertEquals(2, runs.get(), "Task-scoped effect must replay once when parent resumes");
        }
    }

    /// Child scopes inherit parent pause, and resuming the parent never resumes a locally paused child.
    @Test
    void nestedPausePreservesLocalChildPause() {
        var sig = Signal.ofInt(0);
        var childRuns = new AtomicInteger();
        var siblingRuns = new AtomicInteger();

        try (var parent = new EffectScope()) {
            var locallyPaused = parent.childScope();
            var inheriting = parent.childScope();

            locallyPaused.effect(() -> {
                sig.get();
                childRuns.incrementAndGet();
            });
            inheriting.effect(() -> {
                sig.get();
                siblingRuns.incrementAndGet();
            });
            assertEquals(1, childRuns.get());
            assertEquals(1, siblingRuns.get());

            locallyPaused.setPaused(true);
            parent.setPaused(true);
            assertTrue(locallyPaused.isPaused());
            assertTrue(locallyPaused.isLocallyPaused());
            assertTrue(inheriting.isPaused());
            assertFalse(inheriting.isLocallyPaused());

            sig.set(1);
            sig.set(2);
            assertEquals(1, childRuns.get());
            assertEquals(1, siblingRuns.get());

            parent.setPaused(false);
            assertFalse(inheriting.isPaused());
            assertTrue(locallyPaused.isPaused(), "Resuming parent must keep locally paused child paused");
            assertEquals(2, siblingRuns.get());
            assertEquals(1, childRuns.get());

            locallyPaused.setPaused(false);
            assertFalse(locallyPaused.isPaused());
            assertEquals(2, childRuns.get());
        }
    }

    /// Disposing a paused scope runs cleanups cleanly without replaying suppressed effects.
    @Test
    void disposingPausedScopeRunsCleanupWithoutReplayingEffects() {
        var sig = Signal.ofInt(0);
        var runs = new AtomicInteger();
        var disposed = new AtomicInteger();

        var scope = new EffectScope();
        scope.effect(() -> {
            sig.get();
            runs.incrementAndGet();
        });
        scope.onDispose(disposed::incrementAndGet);

        scope.setPaused(true);
        sig.set(42);
        scope.close();

        assertEquals(1, runs.get(), "Pending paused effect must not execute on dispose");
        assertEquals(1, disposed.get(), "onDispose cleanup must execute when closing paused scope");
    }

    /// Resuming replays interdependent dirty effects once each inside a single coalesced batch.
    @Test
    void resumeCoalescesInterdependentEffects() {
        var a = Signal.ofInt(1);
        var b = Signal.ofInt(0);
        var effect1Runs = new AtomicInteger();
        var effect2Runs = new AtomicInteger();

        try (var scope = new EffectScope()) {
            scope.effect(() -> {
                effect1Runs.incrementAndGet();
                b.set(a.get() * 10);
            });
            scope.effect(() -> {
                a.get();
                b.get();
                effect2Runs.incrementAndGet();
            });
            int initial1 = effect1Runs.get();
            int initial2 = effect2Runs.get();

            scope.setPaused(true);
            a.set(2);
            a.set(3);
            scope.setPaused(false);

            assertEquals(initial1 + 1, effect1Runs.get());
            assertEquals(initial2 + 1, effect2Runs.get());
            assertEquals(30, b.peek());
        }
    }
}
