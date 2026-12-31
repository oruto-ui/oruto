package org.glavo.oruto.base.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests per-run symmetric cleanup via {@link EffectScope#effect(java.util.function.Consumer)}.
@NotNullByDefault
final class EffectPerRunCleanupTest {
    /// Cleans up previous run resources in strict LIFO order before every re-run and on scope close.
    @Test
    void runsSymmetricLifoCleanupOnRerunAndClose() {
        var room = Signal.of("A");
        var trace = new ArrayList<String>();

        try (var scope = new EffectScope()) {
            scope.effect(runScope -> {
                String current = room.get();
                trace.add("setup:" + current);
                runScope.onDispose(() -> trace.add("c1:" + current));
                runScope.onDispose(() -> trace.add("c2:" + current));
                runScope.own(() -> trace.add("sub:" + current));
            });
            assertEquals(List.of("setup:A"), trace);

            room.set("B");
            assertEquals(List.of("setup:A", "sub:A", "c2:A", "c1:A", "setup:B"), trace);

            room.set("C");
            assertEquals(List.of(
                    "setup:A",
                    "sub:A", "c2:A", "c1:A", "setup:B",
                    "sub:B", "c2:B", "c1:B", "setup:C"), trace);
        }

        assertEquals(List.of(
                "setup:A",
                "sub:A", "c2:A", "c1:A", "setup:B",
                "sub:B", "c2:B", "c1:B", "setup:C",
                "sub:C", "c2:C", "c1:C"), trace);
    }

    /// Preserves strict sibling LIFO ordering with parent onDispose entries even after many re-runs.
    @Test
    void preservesSiblingLifoOrderAcrossReruns() {
        var sig = Signal.ofInt(0);
        var order = new ArrayList<String>();

        var scope = new EffectScope();
        scope.onDispose(() -> order.add("first"));
        scope.effect(rs -> {
            sig.get();
            rs.onDispose(() -> order.add("effect"));
        });
        scope.onDispose(() -> order.add("last"));

        for (int i = 1; i <= 5; i++) {
            sig.set(i);
        }
        order.clear();
        scope.close();

        assertEquals(List.of("last", "effect", "first"), order);
    }

    /// Unsubscribing immediately cleans up the active run without double-cleanup or further re-runs.
    @Test
    void manualUnsubscribeCleansUpOnceAndStopsReruns() {
        var sig = Signal.ofInt(0);
        var setups = new AtomicInteger();
        var cleanups = new AtomicInteger();

        try (var scope = new EffectScope()) {
            Subscription sub = scope.effect(rs -> {
                sig.get();
                setups.incrementAndGet();
                rs.onDispose(cleanups::incrementAndGet);
            });
            assertEquals(1, setups.get());
            assertEquals(0, cleanups.get());

            sub.unsubscribe();
            assertEquals(1, cleanups.get());
            sub.unsubscribe();
            assertEquals(1, cleanups.get());

            sig.set(1);
            sig.set(2);
            assertEquals(1, setups.get());
            assertEquals(1, cleanups.get());
        }
        assertEquals(1, cleanups.get());
    }

    /// Signal reads performed inside cleanup callbacks never become dependencies of the effect.
    @Test
    void cleanupReadsAreUntracked() {
        var driver = Signal.ofInt(0);
        var unrelated = Signal.ofInt(10);
        var runs = new AtomicInteger();

        try (var scope = new EffectScope()) {
            scope.effect(rs -> {
                driver.get();
                runs.incrementAndGet();
                rs.onDispose(unrelated::get);
            });
            assertEquals(1, runs.get());

            driver.set(1);
            assertEquals(2, runs.get());

            unrelated.set(20);
            unrelated.set(30);
            assertEquals(2, runs.get(), "Reading a signal during cleanup must not track it");
        }
    }

    /// Rolls back partial registrations on initial and re-run exceptions and suppresses secondary cleanup failures.
    @Test
    void rollsBackPartialRegistrationsAndSuppressesCleanupErrors() {
        var cleaned = new ArrayList<String>();

        // Initial run failure rolls back partial cleanup and leaves the parent scope healthy.
        try (var scope = new EffectScope()) {
            var ex = assertThrows(IllegalStateException.class, () -> scope.effect(rs -> {
                rs.onDispose(() -> cleaned.add("initialPartial"));
                throw new IllegalStateException("initial boom");
            }));
            assertEquals("initial boom", ex.getMessage());
            assertEquals(List.of("initialPartial"), cleaned);
        }

        // Re-run failure runs prior cleanup, rolls back new partial cleanup, and attaches secondary error.
        cleaned.clear();
        var step = Signal.ofInt(0);
        try (var scope = new EffectScope()) {
            scope.effect(rs -> {
                int s = step.get();
                rs.onDispose(() -> cleaned.add("ok:" + s));
                if (s == 1) {
                    rs.onDispose(() -> {
                        cleaned.add("partialThrowing");
                        throw new IllegalArgumentException("cleanup boom");
                    });
                    throw new IllegalStateException("rerun boom");
                }
            });
            assertTrue(cleaned.isEmpty());

            var ex = assertThrows(IllegalStateException.class, () -> step.set(1));
            assertEquals("rerun boom", ex.getMessage());
            assertEquals(1, ex.getSuppressed().length);
            assertInstanceOf(IllegalArgumentException.class, ex.getSuppressed()[0]);
            assertEquals(List.of("ok:0", "partialThrowing", "ok:1"), cleaned);
        }
    }

    /// Self-disposal triggered inside the previous run's cleanup suppresses the pending re-run cleanly.
    @Test
    void selfDisposalInsideCleanupSkipsPendingRerun() {
        var sig = Signal.ofInt(0);
        var runs = new AtomicInteger();
        var subRef = new AtomicReference<Subscription>();

        try (var scope = new EffectScope()) {
            subRef.set(scope.effect(rs -> {
                int v = sig.get();
                runs.incrementAndGet();
                rs.onDispose(() -> {
                    if (v == 0) {
                        var sub = subRef.get();
                        if (sub != null) sub.unsubscribe();
                    }
                });
            }));
            assertEquals(1, runs.get());

            sig.set(1);
            assertEquals(1, runs.get(), "Self-disposed effect must not run the pending re-run");

            sig.set(2);
            assertEquals(1, runs.get());
        }
    }

    /// Nested effects registered on runScope are automatically disposed and replaced on every outer re-run.
    @Test
    void nestedEffectsInsideRunScopeAreReplacedOnOuterRerun() {
        var outer = Signal.of("first");
        var inner = Signal.ofInt(1);
        var innerTrace = new ArrayList<String>();

        try (var scope = new EffectScope()) {
            scope.effect(rs -> {
                String tag = outer.get();
                rs.effect(() -> innerTrace.add(tag + ":" + inner.get()));
            });
            assertEquals(List.of("first:1"), innerTrace);

            inner.set(2);
            assertEquals(List.of("first:1", "first:2"), innerTrace);

            outer.set("second");
            assertEquals(List.of("first:1", "first:2", "second:2"), innerTrace);

            inner.set(3);
            assertEquals(List.of("first:1", "first:2", "second:2", "second:3"), innerTrace);
        }
    }

    /// Paused outer scope pauses nested runScope effects and coalesces outer re-runs until resumed.
    @Test
    void integratesWithEffectScopePauseAndResume() {
        var outer = Signal.of("A");
        var inner = Signal.ofInt(0);
        var trace = new ArrayList<String>();

        try (var scope = new EffectScope()) {
            scope.effect(rs -> {
                String o = outer.get();
                trace.add("setup:" + o);
                rs.onDispose(() -> trace.add("cleanup:" + o));
                rs.effect(() -> trace.add("inner:" + o + ":" + inner.get()));
            });
            assertEquals(List.of("setup:A", "inner:A:0"), trace);

            // Inner-only change while paused resumes the existing runScope without restarting outer.
            scope.setPaused(true);
            inner.set(1);
            inner.set(2);
            assertEquals(List.of("setup:A", "inner:A:0"), trace);

            scope.setPaused(false);
            assertEquals(List.of("setup:A", "inner:A:0", "inner:A:2"), trace);

            // Outer change while paused waits for resume, then cleans up A and runs final C once.
            scope.setPaused(true);
            outer.set("B");
            outer.set("C");
            inner.set(3);
            assertEquals(List.of("setup:A", "inner:A:0", "inner:A:2"), trace);

            scope.setPaused(false);
            assertEquals(List.of(
                    "setup:A", "inner:A:0", "inner:A:2",
                    "cleanup:A", "setup:C", "inner:C:3"), trace);
        }
    }

    /// Resuming after an unchanged computed dependency still resumes dirty effects inside the retained runScope.
    @Test
    void unchangedComputedOuterStillResumesRetainedRunScope() {
        var raw = Signal.ofInt(1);
        var positive = Signal.computedBoolean(() -> raw.get() > 0);
        var inner = Signal.ofInt(0);
        var outerRuns = new AtomicInteger();
        var innerValues = new ArrayList<Integer>();

        try (var scope = new EffectScope()) {
            scope.effect(rs -> {
                positive.get();
                outerRuns.incrementAndGet();
                rs.effect(() -> innerValues.add(inner.get()));
            });
            assertEquals(1, outerRuns.get());
            assertEquals(List.of(0), innerValues);

            scope.setPaused(true);
            raw.set(2); // positive stays true
            inner.set(7);
            assertEquals(1, outerRuns.get());
            assertEquals(List.of(0), innerValues);

            scope.setPaused(false);
            assertEquals(1, outerRuns.get(), "Outer effect must not re-run when computed value stayed equal");
            assertEquals(List.of(0, 7), innerValues, "Retained runScope inner effect must resume");
        }
    }
}
