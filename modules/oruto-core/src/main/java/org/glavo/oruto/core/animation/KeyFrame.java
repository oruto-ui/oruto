package org.glavo.oruto.core.animation;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A scalar target. Easing applies to the interval ending at this frame.
@SuppressWarnings("exports")
@NotNullByDefault
public record KeyFrame(float fraction, float value, Easing easing) {
    /// Requires a normalized time and finite value.
    public KeyFrame {
        if (!(fraction >= 0 && fraction <= 1) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("Invalid key frame");
        }
        Objects.requireNonNull(easing);
    }

    /// Creates a linear segment endpoint.
    public KeyFrame(float fraction, float value) {
        this(fraction, value, Easing.LINEAR);
    }
}
