package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Visual insertion cue rendered by {@link DropZone} while a compatible drag hovers over it.
@SuppressWarnings("exports")
@NotNullByDefault
public enum DropIndicator {
    /// No insertion line (only optional highlight fill and border).
    NONE,
    /// Accent insertion bar along the leading edge (top in block flow, start in inline flow).
    BEFORE,
    /// Accent insertion bar along the trailing edge (bottom in block flow, end in inline flow).
    AFTER,
    /// Emphasized inset accent border indicating drop into the container itself.
    INSIDE
}
