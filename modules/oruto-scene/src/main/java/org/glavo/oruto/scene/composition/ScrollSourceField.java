package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;

/// Scroll metric channel sampled from a scene {@link org.glavo.oruto.scene.tree.ScrollNode}.
@NotNullByDefault
public enum ScrollSourceField {
    /// Horizontal logical scroll translation.
    OFFSET_X,
    /// Vertical logical scroll translation.
    OFFSET_Y,
    /// Normalized horizontal scroll progress (`[0, 1]`).
    PROGRESS_X,
    /// Normalized vertical scroll progress (`[0, 1]`).
    PROGRESS_Y
}
