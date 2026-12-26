package org.glavo.oruto.render.gpu;

import org.glavo.oruto.base.resource.ImageResourceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves immutable image identities on cache misses.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface GpuImageResolver {
    /// Skips all images.
    GpuImageResolver EMPTY = id -> null;

    /// Returns null for an unavailable image.
    @Nullable GpuImageData resolve(ImageResourceId id);
}
