package org.glavo.oruto.scene;

import org.jetbrains.annotations.NotNullByDefault;

/// How a {@link NinePatch} fills an edge or center band when the destination exceeds the slice size.
@NotNullByDefault
public enum NinePatchRepeatMode {
    /// Stretches the source slice continuously to fill the destination band.
    STRETCH,
    /// Repeats the source slice at its `sliceScale`-adjusted natural size, cropping the trailing tile.
    TILE
}
