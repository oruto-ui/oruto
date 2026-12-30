package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java sub-detent rotary accumulator supporting fractional motion, crisp direction reversal,
/// idle residue expiry, and optional progressive spin acceleration.
@NotNullByDefault
public final class RotaryDetentAccumulator {
    /// Default idle duration after which stale fractional residue is discarded (350 ms).
    public static final long DEFAULT_IDLE_TIMEOUT_NANOS = 350_000_000L;
    /// Default upper bound for progressive angular-velocity scaling.
    public static final float DEFAULT_MAX_MULTIPLIER = 4f;

    /// Idle pause threshold in nanoseconds.
    private final long idleTimeoutNanos;
    /// Maximum multiplier applied under {@link RotaryAcceleration#PROGRESSIVE}.
    private final float maxMultiplier;
    /// Accumulated sub-detent fraction strictly within {@code (-1, 1)}.
    private float residual;
    /// Timestamp of the previous sample.
    private long lastTimestampNanos = Long.MIN_VALUE;

    /// Creates an accumulator with default idle timeout and progressive multiplier cap.
    public RotaryDetentAccumulator() {
        this(DEFAULT_IDLE_TIMEOUT_NANOS, DEFAULT_MAX_MULTIPLIER);
    }

    /// Creates an accumulator with explicit idle timeout and progressive multiplier cap.
    public RotaryDetentAccumulator(long idleTimeoutNanos, float maxMultiplier) {
        if (idleTimeoutNanos < 0L) throw new IllegalArgumentException("idleTimeoutNanos must be non-negative");
        if (!(maxMultiplier >= 1f) || !Float.isFinite(maxMultiplier)) {
            throw new IllegalArgumentException("maxMultiplier must be finite and >= 1");
        }
        this.idleTimeoutNanos = idleTimeoutNanos;
        this.maxMultiplier = maxMultiplier;
    }

    /// Accumulates a signed fractional detent delta and returns whole integer detents emitted now.
    ///
    /// Positive deltas represent clockwise motion; negative deltas represent counter-clockwise motion.
    /// Opposing stale residue and residue older than the idle timeout are cleared immediately.
    public int accumulate(float deltaDetents, float velocityDetentsPerSec, long timestampNanos,
                          RotaryAcceleration acceleration) {
        if (deltaDetents == 0f || !Float.isFinite(deltaDetents)) return 0;
        if (lastTimestampNanos != Long.MIN_VALUE && timestampNanos - lastTimestampNanos > idleTimeoutNanos) {
            residual = 0f;
        }
        lastTimestampNanos = timestampNanos;
        // Reversing direction clears opposing residue immediately so response never feels spongy.
        if ((residual > 0f && deltaDetents < 0f) || (residual < 0f && deltaDetents > 0f)) {
            residual = 0f;
        }
        float scale = acceleration == RotaryAcceleration.PROGRESSIVE
                ? multiplier(Math.abs(velocityDetentsPerSec))
                : 1f;
        float total = residual + deltaDetents * scale;
        int whole = (int) total; // Truncates toward zero.
        residual = total - whole;
        return whole;
    }

    /// Returns the currently buffered fractional remainder.
    public float residual() {
        return residual;
    }

    /// Clears buffered residue and timestamp history.
    public void reset() {
        residual = 0f;
        lastTimestampNanos = Long.MIN_VALUE;
    }

    /// Computes a stepped progressive multiplier from absolute angular velocity in detents/sec.
    private float multiplier(float absVelocity) {
        if (!Float.isFinite(absVelocity) || absVelocity < 8f) return 1f;
        if (absVelocity < 18f) return Math.min(maxMultiplier, 2f);
        if (absVelocity < 32f) return Math.min(maxMultiplier, 3f);
        return maxMultiplier;
    }
}
