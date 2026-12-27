package org.glavo.oruto.core.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// How a widget approaches its new layout geometry.
@SuppressWarnings("exports")
@NotNullByDefault
public enum LayoutAnimationMode {
    /// Moves the origin without distorting the contents.
    POSITION,
    /// Moves and scales around the new top-left corner.
    BOUNDS_SCALE,
    /// Moves while revealing the contents through an animated aperture.
    BOUNDS_CLIP,
    /// Reflows the child of an [org.glavo.oruto.core.widgets.AnimatedSizeBox] on UI frames.
    RELAYOUT
}
