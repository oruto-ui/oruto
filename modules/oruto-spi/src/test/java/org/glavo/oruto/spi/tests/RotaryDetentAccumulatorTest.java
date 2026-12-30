package org.glavo.oruto.spi.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.spi.controller.RotaryAcceleration;
import org.glavo.oruto.spi.controller.RotaryDetentAccumulator;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies sub-detent accumulation, direction reversal reset, idle expiry, and acceleration curves.
@NotNullByDefault
final class RotaryDetentAccumulatorTest {
    @Test
    void accumulatesFractionalDetentsAndPreservesRemainder() {
        var acc = new RotaryDetentAccumulator();
        assertEquals(0, acc.accumulate(0.4f, 2f, 10_000_000L, RotaryAcceleration.NONE));
        assertEquals(0.4f, acc.residual(), 1e-5f);
        assertEquals(0, acc.accumulate(0.4f, 2f, 20_000_000L, RotaryAcceleration.NONE));
        assertEquals(0.8f, acc.residual(), 1e-5f);
        assertEquals(1, acc.accumulate(0.4f, 2f, 30_000_000L, RotaryAcceleration.NONE));
        assertEquals(0.2f, acc.residual(), 1e-5f);
    }

    @Test
    void directionReversalClearsOpposingResidueImmediately() {
        var acc = new RotaryDetentAccumulator();
        assertEquals(0, acc.accumulate(0.75f, 2f, 10_000_000L, RotaryAcceleration.NONE));
        assertEquals(0, acc.accumulate(-0.35f, 2f, 20_000_000L, RotaryAcceleration.NONE));
        assertEquals(-0.35f, acc.residual(), 1e-5f);
        assertEquals(-1, acc.accumulate(-0.7f, 2f, 30_000_000L, RotaryAcceleration.NONE));
        assertEquals(-0.05f, acc.residual(), 1e-5f);
    }

    @Test
    void idlePauseExpiresStaleResidue() {
        var acc = new RotaryDetentAccumulator();
        assertEquals(0, acc.accumulate(0.9f, 2f, 10_000_000L, RotaryAcceleration.NONE));
        assertEquals(0, acc.accumulate(0.3f, 2f, 400_000_000L, RotaryAcceleration.NONE));
        assertEquals(0.3f, acc.residual(), 1e-5f);
    }

    @Test
    void progressiveAccelerationScalesHighVelocitySpins() {
        var acc = new RotaryDetentAccumulator();
        assertEquals(1, acc.accumulate(1f, 40f, 10_000_000L, RotaryAcceleration.NONE));
        assertEquals(4, acc.accumulate(1f, 40f, 20_000_000L, RotaryAcceleration.PROGRESSIVE));
        assertEquals(2, acc.accumulate(1f, 12f, 30_000_000L, RotaryAcceleration.PROGRESSIVE));
        assertEquals(3, acc.accumulate(1f, 24f, 40_000_000L, RotaryAcceleration.PROGRESSIVE));
    }

    @Test
    void ignoresNonFiniteAndZeroDeltasAndSupportsReset() {
        var acc = new RotaryDetentAccumulator();
        assertEquals(0, acc.accumulate(0f, 10f, 10_000_000L, RotaryAcceleration.PROGRESSIVE));
        assertEquals(0, acc.accumulate(Float.NaN, 10f, 20_000_000L, RotaryAcceleration.PROGRESSIVE));
        assertEquals(0, acc.accumulate(0.6f, 1f, 30_000_000L, RotaryAcceleration.NONE));
        acc.reset();
        assertEquals(0f, acc.residual(), 1e-6f);
    }
}
