package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Main scrolling axis for {@link M3CarouselWidget}.
@NotNullByDefault
public enum M3CarouselOrientation {
    /// Left-to-right (mirrored to right-to-left in RTL) horizontal carousel.
    HORIZONTAL,
    /// Top-to-bottom vertical carousel (commonly paired with {@link M3CarouselStrategy#FULL_SCREEN}).
    VERTICAL
}
