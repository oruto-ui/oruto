package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Geometry preset used by {@link Skeleton} placeholder blocks.
@SuppressWarnings("exports")
@NotNullByDefault
public enum SkeletonShape {
    /// Sharp-cornered rectangle.
    RECT,
    /// Rounded rectangle.
    ROUNDED,
    /// Circular disc.
    CIRCLE,
    /// Text-line placeholder bar sized by fraction of available inline width.
    TEXT
}
