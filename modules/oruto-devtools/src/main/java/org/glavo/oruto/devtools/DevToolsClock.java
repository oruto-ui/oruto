package org.glavo.oruto.devtools;

import java.util.function.LongUnaryOperator;
import org.jetbrains.annotations.NotNullByDefault;

/// Scales successive host deltas without rescaling elapsed time.
@SuppressWarnings("exports")
@NotNullByDefault
public final class DevToolsClock implements LongUnaryOperator {
    /// Last host timestamp and accumulated animation time.
    private long raw, scaled;
    /// Whether the clock has an origin.
    private boolean started;
    /// Playback speed.
    private float scale = 1;

    /// Starts at native speed.
    public DevToolsClock() {}

    /// Applies to future deltas only.
    public void setTimeScale(float value) {
        if (!(value > 0 && value <= 1)) throw new IllegalArgumentException("Invalid playback rate");
        scale = value;
    }

    /// Whether removing the clock would preserve the current timeline.
    boolean atHostTime() { return scaled == raw; }

    /// Last unscaled timestamp for telemetry, falling back to {@link System#nanoTime()} before the first tick.
    public long nowNanos() { return started ? raw : System.nanoTime(); }

    /// Clears accumulated clock state when detaching so reopening starts from the next host timestamp.
    void reset() {
        started = false;
        raw = 0L;
        scaled = 0L;
        scale = 1f;
    }

    /// Preserves the host origin and ignores stale samples.
    @Override public long applyAsLong(long now) {
        if (!started) {
            started = true;
            raw = scaled = now;
        } else if (now > raw) {
            scaled += Math.max(1L, (long) ((now - raw) * (double) scale));
            raw = now;
        }
        return scaled;
    }
}
