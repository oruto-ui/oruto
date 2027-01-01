package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Main scrolling axis for {@link CarouselWidget}.
@NotNullByDefault
public enum CarouselOrientation {
    /// Left-to-right (mirrored to right-to-left in RTL) horizontal carousel.
    HORIZONTAL,
    /// Top-to-bottom vertical carousel (commonly paired with {@link CarouselStrategy#FULL_SCREEN}).
    VERTICAL
}
