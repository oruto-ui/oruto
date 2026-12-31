package org.glavo.oruto.example.benchmark.scenes;

import java.util.Objects;
import org.glavo.oruto.app.AppAssets;
import org.glavo.oruto.base.geometry.Size;
import org.jetbrains.annotations.NotNullByDefault;

/// Viewport and shared-asset services passed to each {@link BenchmarkScene#build(BenchmarkSceneContext)} call.
@NotNullByDefault
public record BenchmarkSceneContext(
        Size viewportSize,
        float scaleFactor,
        AppAssets assets,
        long seed
) {
    /// Validates non-null assets and viewport size.
    public BenchmarkSceneContext {
        Objects.requireNonNull(viewportSize, "viewportSize");
        Objects.requireNonNull(assets, "assets");
        if (!Float.isFinite(scaleFactor) || scaleFactor <= 0f) {
            throw new IllegalArgumentException("scaleFactor must be positive and finite");
        }
    }

    /// Logical viewport width in pixels.
    public float width() {
        return viewportSize.width();
    }

    /// Logical viewport height in pixels.
    public float height() {
        return viewportSize.height();
    }
}
