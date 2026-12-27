package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Direction used to decide whether a drag can start. Samples retain both coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
public enum DragDirection {
    /// Horizontal displacement must dominate.
    HORIZONTAL,
    /// Vertical displacement must dominate.
    VERTICAL,
    /// Any direction may cross the radial threshold.
    FREE
}
