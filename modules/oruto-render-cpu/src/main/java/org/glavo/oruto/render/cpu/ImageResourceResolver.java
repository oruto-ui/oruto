package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.resource.ImageResourceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves logical images for the current frame.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface ImageResourceResolver {
    /// Reports every image as missing.
    ImageResourceResolver EMPTY = id -> null;

    /// Returns a stable view through frame completion or null for missing content.
    @Nullable ImageView resolve(ImageResourceId imageId);
}
