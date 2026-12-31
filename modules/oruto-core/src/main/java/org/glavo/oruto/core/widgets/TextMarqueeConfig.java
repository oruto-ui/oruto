package org.glavo.oruto.core.widgets;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable configuration for compositor-driven single-line {@link TextWidget} marquee scrolling.
@NotNullByDefault
public record TextMarqueeConfig(
        TextMarqueeMode mode,
        TextMarqueeTrigger trigger,
        float speedDpPerSecond,
        Duration dwellDuration,
        float circularGapDp
) {
    /// Default scrolling speed in logical pixels per second.
    public static final float DEFAULT_SPEED_DP_PER_SECOND = 48f;
    /// Default pause duration at start and turnaround stops.
    public static final Duration DEFAULT_DWELL_DURATION = Duration.ofMillis(900);
    /// Default gap between repeated copies in {@link TextMarqueeMode#CIRCULAR} mode.
    public static final float DEFAULT_CIRCULAR_GAP_DP = 40f;

    /// Disabled marquee configuration (default).
    public static final TextMarqueeConfig NONE = new TextMarqueeConfig(
            TextMarqueeMode.NONE,
            TextMarqueeTrigger.ON_FOCUS_OR_HOVER,
            DEFAULT_SPEED_DP_PER_SECOND,
            DEFAULT_DWELL_DURATION,
            DEFAULT_CIRCULAR_GAP_DP);

    /// Validates non-null enums, positive finite speed, non-negative dwell, and non-negative gap.
    public TextMarqueeConfig {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(dwellDuration, "dwellDuration");
        if (!Float.isFinite(speedDpPerSecond) || speedDpPerSecond <= 0f) {
            throw new IllegalArgumentException("speedDpPerSecond must be finite and positive: " + speedDpPerSecond);
        }
        if (dwellDuration.isNegative()) {
            throw new IllegalArgumentException("dwellDuration must be non-negative: " + dwellDuration);
        }
        if (!Float.isFinite(circularGapDp) || circularGapDp < 0f) {
            throw new IllegalArgumentException("circularGapDp must be finite and non-negative: " + circularGapDp);
        }
    }

    /// Creates a {@link TextMarqueeMode#PING_PONG} configuration with default trigger, speed, and dwell.
    public static TextMarqueeConfig pingPong() {
        return ofMode(TextMarqueeMode.PING_PONG);
    }

    /// Creates a {@link TextMarqueeMode#CIRCULAR} configuration with default trigger, speed, dwell, and gap.
    public static TextMarqueeConfig circular() {
        return ofMode(TextMarqueeMode.CIRCULAR);
    }

    /// Creates a configuration for {@code mode} using standard defaults.
    public static TextMarqueeConfig ofMode(TextMarqueeMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (mode == TextMarqueeMode.NONE) return NONE;
        return new TextMarqueeConfig(mode, TextMarqueeTrigger.ON_FOCUS_OR_HOVER,
                DEFAULT_SPEED_DP_PER_SECOND, DEFAULT_DWELL_DURATION, DEFAULT_CIRCULAR_GAP_DP);
    }

    /// Creates an explicit marquee configuration.
    public static TextMarqueeConfig of(TextMarqueeMode mode, TextMarqueeTrigger trigger,
                                       float speedDpPerSecond, Duration dwellDuration, float circularGapDp) {
        return new TextMarqueeConfig(mode, trigger, speedDpPerSecond, dwellDuration, circularGapDp);
    }
}
