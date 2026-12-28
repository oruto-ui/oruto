package org.glavo.oruto.render.gpu;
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
    /// Keys from providers without pre-flattening automatic fitting.
    public GlyphCacheKey(FontResourceId fontId, int glyphId, float pixelSize, int subpixelPhase,
                         VariationCoordinates variations, SubpixelLayout layout, GlyphHintingMode hinting,
                         GlyphOrientation orientation) {
        this(fontId, glyphId, pixelSize, subpixelPhase, variations, layout, hinting, orientation, false);
    }

    /// Preserves the previous boolean constructor, including rotated keys.
    public GlyphCacheKey(FontResourceId fontId, int glyphId, float pixelSize, int subpixelPhase,
                         VariationCoordinates variations, SubpixelLayout layout, boolean hinted,
                         GlyphOrientation orientation) {
        this(fontId, glyphId, pixelSize, subpixelPhase, variations, layout,
                hinted ? GlyphHintingMode.AUTO_VERTICAL : GlyphHintingMode.NONE, orientation);
    }

    /// Horizontal coverage with an explicit grid-fitting policy.
    public GlyphCacheKey(FontResourceId fontId, int glyphId, float pixelSize, int subpixelPhase,
                         VariationCoordinates variations, SubpixelLayout layout, GlyphHintingMode hinting) {
        this(fontId, glyphId, pixelSize, subpixelPhase, variations, layout, hinting, GlyphOrientation.HORIZONTAL_0);
    }

    /// Whether either grid-fitting policy is enabled.
    public boolean hinted() { return hinting != GlyphHintingMode.NONE; }

    /// Horizontal coverage key for existing atlas clients.
    public GlyphCacheKey(FontResourceId fontId, int glyphId, float pixelSize, int subpixelPhase,
                         VariationCoordinates variations, SubpixelLayout layout, boolean hinted) {
        this(fontId, glyphId, pixelSize, subpixelPhase, variations, layout, hinted, GlyphOrientation.HORIZONTAL_0);
    }

    public GlyphCacheKey(FontResourceId fontId, int glyphId, float pixelSize, int subpixelPhase,
                         VariationCoordinates variations) {
        this(fontId, glyphId, pixelSize, subpixelPhase, variations, SubpixelLayout.NONE, false);
    }
    /// Default design raster identity.
    public GlyphCacheKey(FontResourceId fontId, int glyphId, float pixelSize, int subpixelPhase) {
        this(fontId, glyphId, pixelSize, subpixelPhase, VariationCoordinates.DEFAULT);
    }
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
