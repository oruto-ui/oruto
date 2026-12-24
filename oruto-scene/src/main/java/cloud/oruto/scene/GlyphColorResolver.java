package cloud.oruto.scene;

import cloud.oruto.base.resource.VariationCoordinates;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.resource.FontResourceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves optional immutable baseline-relative artwork in local screen coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface GlyphColorResolver {
    /// Always uses the outline resolver.
    GlyphColorResolver EMPTY = (font, glyph, size, color) -> null;

    /// Return null to request monochrome fallback. Artwork must not reference itself.
    @Nullable DisplayList resolve(FontResourceId font, int glyphId, float fontSize, Color foreground);

    /// Resolves variable paints at the same coordinates as the shaped outline.
    default @Nullable DisplayList resolve(FontResourceId font, int glyphId, float fontSize, Color foreground,
                                          VariationCoordinates variations) {
        return resolve(font, glyphId, fontSize, foreground);
    }
}
