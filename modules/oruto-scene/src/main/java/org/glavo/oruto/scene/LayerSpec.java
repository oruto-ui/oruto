package org.glavo.oruto.scene;

import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Isolated composition with optional local bounds and opt-in raster cache hint.
@NotNullByDefault
public record LayerSpec(float opacity, BlendMode blendMode, @Nullable Rect bounds,
                        float backdropBlurRadius, RasterCachePolicy cachePolicy) {
    /// Requires unit opacity, finite nonnegative blur, and non-null policy.
    public LayerSpec {
        Objects.requireNonNull(blendMode);
        Objects.requireNonNull(cachePolicy);
        if (!(opacity >= 0 && opacity <= 1) || !Float.isFinite(backdropBlurRadius) || backdropBlurRadius < 0) {
            throw new IllegalArgumentException("Invalid layer");
        }
    }

    /// Creates a layer without raster caching.
    public LayerSpec(float opacity, BlendMode blendMode, @Nullable Rect bounds, float backdropBlurRadius) {
        this(opacity, blendMode, bounds, backdropBlurRadius, RasterCachePolicy.NONE);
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
        return new LayerSpec(opacity, blendMode, null, 0, RasterCachePolicy.NONE);
    }

    /// Creates an opaque source-over layer opting in to static subtree raster caching.
    public static LayerSpec staticCache() {
        return staticCache(null);
    }

    /// Creates an opaque source-over bounded layer opting in to static subtree raster caching.
    public static LayerSpec staticCache(@Nullable Rect bounds) {
        return new LayerSpec(1f, BlendMode.SRC_OVER, bounds, 0f, RasterCachePolicy.STATIC_SUBTREE);
    }

    /// Returns a copy carrying the requested {@link RasterCachePolicy}.
    public LayerSpec withCachePolicy(RasterCachePolicy policy) {
        return new LayerSpec(opacity, blendMode, bounds, backdropBlurRadius, Objects.requireNonNull(policy));
    }
}
