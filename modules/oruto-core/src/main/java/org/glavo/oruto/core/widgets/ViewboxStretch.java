package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Scaling strategy used by {@link ViewboxWidget} and {@link Viewbox}.
@NotNullByDefault
public enum ViewboxStretch {
    /// Content preserves its natural dimensions without scaling.
    NONE,
    /// Content scales independently on each axis to fill the available bounds.
    FILL,
    /// Content scales uniformly to fit inside the available bounds while preserving aspect ratio.
    UNIFORM,
    /// Content scales uniformly to cover the available bounds while preserving aspect ratio; clips overflow by default.
    UNIFORM_TO_FILL
}
