package org.glavo.oruto.scene;

import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.FontResourceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves optional immutable baseline-relative artwork in local screen coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface GlyphColorResolver {
    /// Always uses the outline resolver.
    GlyphColorResolver EMPTY = (font, glyph, size, color) -> null;

    /// Whether glyph artwork may sample the backdrop or write outside the run bounds.
    /// Return false only if all resolved fragments stay local to the run.
    default boolean mayDrawOutsideRun() {
        return this != EMPTY;
    }

    /// Return null to request monochrome fallback. Artwork must not reference itself.
    @Nullable DisplayList resolve(FontResourceId font, int glyphId, float fontSize, Color foreground);

    /// Resolves variable paints at the same coordinates as the shaped outline.
    default @Nullable DisplayList resolve(FontResourceId font, int glyphId, float fontSize, Color foreground,
                                          VariationCoordinates variations) {
        return resolve(font, glyphId, fontSize, foreground);
    }
}
