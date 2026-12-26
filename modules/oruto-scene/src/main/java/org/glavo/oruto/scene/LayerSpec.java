package org.glavo.oruto.scene;

import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Isolated composition with optional local bounds.
@SuppressWarnings("exports")
@NotNullByDefault
public record LayerSpec(float opacity, BlendMode blendMode, @Nullable Rect bounds, float backdropBlurRadius) {
    /// Requires unit opacity and finite nonnegative blur.
    public LayerSpec {
        Objects.requireNonNull(blendMode);
        if (!(opacity >= 0 && opacity <= 1) || !Float.isFinite(backdropBlurRadius) || backdropBlurRadius < 0) {
            throw new IllegalArgumentException("Invalid layer");
        }
    }

    /// Creates a source-over layer.
    public static LayerSpec opacity(float opacity) {
        return of(opacity, BlendMode.SRC_OVER);
    }

    /// Creates a full-opacity layer.
    public static LayerSpec blend(BlendMode mode) {
        return of(1, mode);
    }

    /// Uses implicit bounds without backdrop blur.
    public static LayerSpec of(float opacity, BlendMode blendMode) {
        return new LayerSpec(opacity, blendMode, null, 0);
    }
}
