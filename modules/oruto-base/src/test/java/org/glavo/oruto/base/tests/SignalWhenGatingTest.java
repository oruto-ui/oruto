package org.glavo.oruto.base.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Tests lazy {@code when(ReadableBooleanSignal)} gating semantics across reference and all five primitive signals.
@NotNullByDefault
final class SignalWhenGatingTest {
    @Test
    void gatingDisconnectsUpstreamWhileInactiveAndReconcilesOnReactivation() {
        var active = Signal.ofBoolean(true);
        var raw = Signal.of(10);
        var downstreamRuns = new AtomicInteger();
        var gated = raw.when(active);

        try (var scope = new EffectScope()) {
            var seen = new int[1];
            scope.effect(() -> {
                downstreamRuns.incrementAndGet();
                seen[0] = gated.get();
            });
            assertEquals(10, seen[0]);
            assertEquals(1, downstreamRuns.get());

            active.set(false);
            int runsWhenClosed = downstreamRuns.get();
            for (int i = 0; i < 100; i++) {
                raw.set(i);
            }
            assertEquals(runsWhenClosed, downstreamRuns.get(), "Inactive gate must block downstream recomputation");
            assertEquals(10, seen[0], "Frozen value must remain unchanged while inactive");

            active.set(true);
            assertEquals(99, seen[0], "Reactivation must immediately publish latest upstream value");
            assertEquals(runsWhenClosed + 1, downstreamRuns.get());
        }
    }

    @Test
    void initialInactivePullSamplesPeekOnceWithoutSubscribing() {
        var active = Signal.ofBoolean(false);
        var source = Signal.of("initial");
        var gated = source.when(active);
        var runs = new AtomicInteger();

        try (var scope = new EffectScope()) {
            var seen = new String[1];
            scope.effect(() -> {
                runs.incrementAndGet();
                seen[0] = gated.get();
            });
            assertEquals("initial", seen[0]);
            assertEquals(1, runs.get());

            source.set("updated-while-inactive");
            assertEquals(1, runs.get());
            assertEquals("initial", seen[0]);

            active.set(true);
            assertEquals(2, runs.get());
            assertEquals("updated-while-inactive", seen[0]);
        }
    }

    @Test
    void unobservedGateTogglesReconcileCleanly() {
        var active = Signal.ofBoolean(false);
        var source = Signal.ofInt(1);
        var gated = source.when(active);

        assertEquals(1, gated.peek());
        active.set(true);
        source.set(2);
        active.set(false);
        source.set(3);
        // Gate was never observed during false->true->false; still reads frozen value while inactive.
        assertEquals(1, gated.peek());
        active.set(true);
        assertEquals(3, gated.peek());
    }

    @Test
    void whenWorksAcrossAllFivePrimitiveSignalInterfaces() {
        var gate = Signal.ofBoolean(false);
        var b = Signal.ofBoolean(true);
        var i = Signal.ofInt(7);
        var l = Signal.ofLong(42L);
        var f = Signal.ofFloat(3.5f);
        var d = Signal.ofDouble(9.25);

        var gb = b.when(gate);
        var gi = i.when(gate);
        var gl = l.when(gate);
        var gf = f.when(gate);
        var gd = d.when(gate);

        assertTrue(gb.get());
        assertEquals(7, gi.get());
        assertEquals(42L, gl.get());
        assertEquals(3.5f, gf.get());
        assertEquals(9.25, gd.get());

        b.set(false);
        i.set(99);
        l.set(1000L);
        f.set(8.5f);
        d.set(123.75);

        assertTrue(gb.get());
        assertEquals(7, gi.get());
        assertEquals(42L, gl.get());
        assertEquals(3.5f, gf.get());
        assertEquals(9.25, gd.get());

        gate.set(true);
        assertFalse(gb.get());
        assertEquals(99, gi.get());
        assertEquals(1000L, gl.get());
        assertEquals(8.5f, gf.get());
        assertEquals(123.75, gd.get());
    }
}
