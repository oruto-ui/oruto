package org.glavo.oruto.core.animation;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Zero-reflection flyweight sample passed to a {@link KeyframeTimeline} assembler lambda.
@NotNullByDefault
public final class KeyframeSample {
    /// Evaluated float channel values indexed by {@link FloatTrackKey#index}.
    final float[] floats;
    /// Evaluated color channel values indexed by {@link ColorTrackKey#index}.
    final Color[] colors;
    /// Overall normalized timeline progress in `[0, 1]`.
    float progress;

    /// Allocates backing storage for a fixed track layout.
    KeyframeSample(int floatCount, int colorCount) {
        this.floats = new float[floatCount];
        this.colors = new Color[colorCount];
    }

    /// Reads the sampled float value for {@code key}.
    public float get(FloatTrackKey key) {
        Objects.requireNonNull(key, "key");
        return floats[key.index];
    }

    /// Reads the sampled color value for {@code key}.
    public Color get(ColorTrackKey key) {
        Objects.requireNonNull(key, "key");
        return colors[key.index];
    }

    /// Overall normalized timeline progress in `[0, 1]`.
    public float progress() {
        return progress;
    }
}
