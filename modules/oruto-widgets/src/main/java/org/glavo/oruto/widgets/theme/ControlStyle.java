package org.glavo.oruto.widgets.theme;

import org.jetbrains.annotations.NotNullByDefault;

/// Treatment of control surfaces.
@NotNullByDefault
public enum ControlStyle {
    /// Solid surface.
    FILL,
    /// Stroke with an open interior.
    OUTLINE,
    /// Background on interaction only.
    QUIET
}
