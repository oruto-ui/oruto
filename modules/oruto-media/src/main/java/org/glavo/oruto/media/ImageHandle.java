package org.glavo.oruto.media;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.Objects;

/// Borrowed poster resource and its logical dimensions.
@SuppressWarnings("exports")
@NotNullByDefault
public record ImageHandle(ImageResourceId imageId, Size intrinsicSize) {
    /// Requires a drawable image with positive dimensions.
    public ImageHandle {
        Objects.requireNonNull(imageId);
        if (intrinsicSize.isEmpty()) throw new IllegalArgumentException("Empty poster");
    }
}
