package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Direction constraint limiting scaling applied by {@link ViewboxWidget} and {@link Viewbox}.
@NotNullByDefault
public enum ViewboxStretchDirection {
    /// Scales up when smaller than the parent, never shrinking below natural size.
    UP_ONLY,
    /// Scales down when larger than the parent, never enlarging above natural size.
    DOWN_ONLY,
    /// Scales freely both up and down.
    BOTH
}
