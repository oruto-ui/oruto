package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Presentation of an inspector below the docking threshold.
@NotNullByDefault
public enum InspectorCompactPresentation {
    /// Slides from the configured logical edge.
    DRAWER,
    /// Slides from the bottom edge.
    BOTTOM_SHEET
}
