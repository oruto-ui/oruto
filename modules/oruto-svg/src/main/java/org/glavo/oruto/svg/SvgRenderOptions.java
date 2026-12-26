package org.glavo.oruto.svg;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Dynamic rendering parameters applied when painting an immutable {@link SvgDocument}.
@SuppressWarnings("exports")
@NotNullByDefault
public record SvgRenderOptions(Color currentColor, @Nullable Color tintOverride, SvgAspectFit fit) {
    /// Default rendering options: black `currentColor`, no tint override, document aspect ratio.
    public static final SvgRenderOptions DEFAULT = new SvgRenderOptions(Color.BLACK, null, SvgAspectFit.SVG_DEFAULT);

    /// Validates non-null required fields.
    public SvgRenderOptions {
        Objects.requireNonNull(currentColor, "currentColor");
        Objects.requireNonNull(fit, "fit");
    }

    /// Returns a copy with a new dynamic `currentColor`.
    public SvgRenderOptions withCurrentColor(Color color) {
        return new SvgRenderOptions(Objects.requireNonNull(color, "color"), tintOverride, fit);
    }

    /// Returns a copy with a solid tint override (or `null` to disable tinting).
    public SvgRenderOptions withTintOverride(@Nullable Color tint) {
        return new SvgRenderOptions(currentColor, tint, fit);
    }

    /// Returns a copy with a new viewport fitting mode.
    public SvgRenderOptions withFit(SvgAspectFit aspectFit) {
        return new SvgRenderOptions(currentColor, tintOverride, Objects.requireNonNull(aspectFit, "aspectFit"));
    }
}
