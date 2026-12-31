package org.glavo.oruto.render.gpu.internal;
import org.glavo.oruto.base.resource.GlyphOrientation;

import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.GlyphHintingMode;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.VariationCoordinates;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Raster identity within a shared glyph atlas.
@NotNullByDefault
public record GlyphCacheKey(FontResourceId fontId, int glyphId, float pixelSize, int subpixelPhase,
                            VariationCoordinates variations, SubpixelLayout layout, GlyphHintingMode hinting,
                            GlyphOrientation orientation, boolean autoLight) {
    /// Requires a positive size and a nonnegative glyph index.
    public GlyphCacheKey {
        Objects.requireNonNull(hinting);
        Objects.requireNonNull(layout);
        Objects.requireNonNull(orientation);
        Objects.requireNonNull(fontId);
        Objects.requireNonNull(variations);
        if (glyphId < 0 || !(pixelSize > 0) || !Float.isFinite(pixelSize)) {
            throw new IllegalArgumentException("Invalid glyph key");
        }
    }
}
