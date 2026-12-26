package org.glavo.oruto.scene;

import org.jetbrains.annotations.NotNullByDefault;

/// Operations in a vector path.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PathVerb {
    /// Begin a contour.
    MOVE_TO,
    /// Append a line.
    LINE_TO,
    /// Append a quadratic curve.
    QUAD_TO,
    /// Append a cubic curve.
    CUBIC_TO,
    /// Return to the contour start.
    CLOSE
}
