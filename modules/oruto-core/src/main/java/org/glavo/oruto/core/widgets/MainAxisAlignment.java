package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Distribution of spare space after flex allocation.
@SuppressWarnings("exports")
@NotNullByDefault
public enum MainAxisAlignment {
    /// Pack against the leading edge.
    START,
    /// Center the group.
    CENTER,
    /// Pack against the trailing edge.
    END,
    /// Distribute space between neighbors.
    SPACE_BETWEEN,
    /// Use half a gap at each outer edge.
    SPACE_AROUND,
    /// Use equal interior and edge gaps.
    SPACE_EVENLY
}
