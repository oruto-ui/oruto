package org.glavo.oruto.svg;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Dynamic rendering parameters applied when painting an immutable {@link SVGDocument}.
@NotNullByDefault
public record SVGRenderOptions(Color currentColor, @Nullable Color tintOverride, SVGAspectFit fit,
                               @Unmodifiable List<Color> paletteColors) {
    /// Creates options without a font palette.
    public SVGRenderOptions(Color currentColor, @Nullable Color tintOverride, SVGAspectFit fit) {
        this(currentColor, tintOverride, fit, List.of());
    }

    /// Replaces the indexed OpenType colors.
    public SVGRenderOptions withPaletteColors(List<Color> colors) {
        return new SVGRenderOptions(currentColor, tintOverride, fit, colors);
    }

    /// Default rendering options: black `currentColor`, no tint override, document aspect ratio.
    public static final SVGRenderOptions DEFAULT = new SVGRenderOptions(Color.BLACK, null, SVGAspectFit.SVG_DEFAULT);

    /// Validates non-null required fields.
    public SVGRenderOptions {
        Objects.requireNonNull(currentColor, "currentColor");
        Objects.requireNonNull(fit, "fit");
        paletteColors = List.copyOf(paletteColors);
    }

    /// Returns a copy with a new dynamic `currentColor`.
    public SVGRenderOptions withCurrentColor(Color color) {
        return new SVGRenderOptions(Objects.requireNonNull(color, "color"), tintOverride, fit, paletteColors);
    }

    /// Returns a copy with a solid tint override (or `null` to disable tinting).
    public SVGRenderOptions withTintOverride(@Nullable Color tint) {
        return new SVGRenderOptions(currentColor, tint, fit, paletteColors);
    }

    /// Returns a copy with a new viewport fitting mode.
    public SVGRenderOptions withFit(SVGAspectFit aspectFit) {
        return new SVGRenderOptions(currentColor, tintOverride, Objects.requireNonNull(aspectFit, "aspectFit"), paletteColors);
    }
}
