package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.IntRect;
import java.util.Objects;

/// Bounds and visible clip in window physical pixels.
@NotNullByDefault
@SuppressWarnings("exports")
public record NativeViewPlacement(IntRect physicalBounds, IntRect physicalClip, float scaleFactor,
                                  boolean visible, boolean occludedByModal) {
    /// Requires a valid logical-to-physical scale.
    public NativeViewPlacement {
        Objects.requireNonNull(physicalBounds);
        Objects.requireNonNull(physicalClip);
        if (!(scaleFactor > 0 && Float.isFinite(scaleFactor))) throw new IllegalArgumentException("Invalid scale");
    }
}
