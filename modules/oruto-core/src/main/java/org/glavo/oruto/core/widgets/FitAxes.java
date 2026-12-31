package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Axes checked by {@link ViewThatFits} and {@link ViewThatFitsWidget} when testing candidate fit.
@NotNullByDefault
public enum FitAxes {
    /// Tests only the current writing mode's inline axis.
    INLINE,
    /// Tests only the current writing mode's block axis.
    BLOCK,
    /// Tests both inline and block axes.
    BOTH
}
