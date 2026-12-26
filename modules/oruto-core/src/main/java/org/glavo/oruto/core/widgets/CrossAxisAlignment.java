package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Position perpendicular to a flex container's main axis.
@SuppressWarnings("exports")
@NotNullByDefault
public enum CrossAxisAlignment {
    /// Align leading edges.
    START,
    /// Center the child.
    CENTER,
    /// Align trailing edges.
    END,
    /// Fill the available finite cross extent.
    STRETCH,
    /// Share the writing mode baseline.
    BASELINE
}
