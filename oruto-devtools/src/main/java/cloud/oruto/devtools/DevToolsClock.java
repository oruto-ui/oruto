package cloud.oruto.devtools;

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

    /// Last unscaled timestamp for telemetry.
    public long nowNanos() { return raw; }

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
