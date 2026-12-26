package org.glavo.oruto.spi.surface;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Frame rate and maximum number of presentations awaiting completion.
@SuppressWarnings("exports")
@NotNullByDefault
public record FramePacingConfig(FramePacingMode mode, int maxFps, int maxInFlightFrames) {
    /// Idle until needed, with at most two outstanding frames.
    public static final FramePacingConfig DEFAULT = new FramePacingConfig(FramePacingMode.ON_DEMAND_VSYNC, 0, 2);

    /// Limits queue depth to one or two and requires a positive explicit cap.
    public FramePacingConfig {
        Objects.requireNonNull(mode);
        if (maxInFlightFrames != 1 && maxInFlightFrames != 2) {
            throw new IllegalArgumentException("Expected one or two frames in flight");
        }
        if (mode == FramePacingMode.CAPPED && maxFps <= 0) {
            throw new IllegalArgumentException("Capped pacing requires a positive rate");
        }
    }
}
