package org.glavo.oruto.scene;

import org.jetbrains.annotations.*;

/// Grid fitting policy for upright glyphs below 1.5x display scale.
@NotNullByDefault
public enum GlyphHintingMode {
    /// Preserve the design geometry.
    NONE,
    /// Use native light fitting when available, otherwise apply script-specific automatic fitting.
    AUTO_VERTICAL,
    /// Fit instructed TrueType outlines, falling back to automatic fitting.
    NATIVE;

    /// Whether the device scale and physical size permit this policy.

    public boolean active(float scale, float ppem) {
        return scale < 1.5f && (this == AUTO_VERTICAL && ppem <= 24 || this == NATIVE && ppem <= 32);
    }

    /// Whether a resolver should be queried for native grid fitting.
    public boolean prefersNative(float scale, float ppem) {
        return this == NATIVE && active(scale, ppem);
    }
}
