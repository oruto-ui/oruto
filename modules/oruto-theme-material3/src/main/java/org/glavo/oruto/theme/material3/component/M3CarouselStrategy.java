package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Official Material Design 3 Carousel keyline layout strategies.
///
/// @deprecated Use {@link org.glavo.oruto.widgets.CarouselStrategy} directly.
@Deprecated(forRemoval = true)
@NotNullByDefault
public enum M3CarouselStrategy {
    /// Large focal item(s), medium transition item, and small peek item(s) dynamically resizing on scroll.
    MULTI_BROWSE,
    /// Dominant hero item paired with a single small trailing peek item.
    HERO,
    /// Centered hero item symmetrically flanked by small leading and trailing peek items.
    CENTER_ALIGNED_HERO,
    /// Uniform-width items flowing continuously to the viewport edge.
    UNCONTAINED,
    /// Full-viewport snap-per-page carousel (horizontal or vertical).
    FULL_SCREEN
}
