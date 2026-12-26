package org.glavo.oruto.scene;

import org.jetbrains.annotations.*;

/// Grid fitting policy for upright glyphs below 1.5x display scale.
@NotNullByDefault
public enum GlyphHintingMode {
    NONE, AUTO_VERTICAL;

    public boolean active(float scale, float ppem) {
        return this == AUTO_VERTICAL && scale < 1.5f && ppem <= 24;
    }
}
