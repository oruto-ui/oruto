package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Selection behavior applied to cells inside a {@link ButtonMatrixWidget}.
@NotNullByDefault
public enum ButtonMatrixSelectionMode {
    /// Stateless trigger keypad (individual cells with {@code checkable = true} may still toggle).
    NONE,
    /// Exclusive 2D radio matrix where at most one cell ID is active.
    SINGLE,
    /// Multi-toggle panel tracking an independent set of checked cell IDs.
    MULTIPLE
}
