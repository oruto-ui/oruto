package cloud.oruto.render.gpu;

import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.base.resource.VariationCoordinates;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Raster identity within a shared glyph atlas.
@SuppressWarnings("exports")
@NotNullByDefault
public record GlyphCacheKey(FontResourceId fontId, int glyphId, float pixelSize, int subpixelPhase,
                            VariationCoordinates variations) {
    /// Default design raster identity.
    public GlyphCacheKey(FontResourceId fontId, int glyphId, float pixelSize, int subpixelPhase) {
        this(fontId, glyphId, pixelSize, subpixelPhase, VariationCoordinates.DEFAULT);
    }
    /// Requires a positive size and a nonnegative glyph index.
    public GlyphCacheKey {
        Objects.requireNonNull(fontId);
        Objects.requireNonNull(variations);
        if (glyphId < 0 || !(pixelSize > 0) || !Float.isFinite(pixelSize)) {
            throw new IllegalArgumentException("Invalid glyph key");
        }
    }
}
