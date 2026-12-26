package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Tri-state selection.
@SuppressWarnings("exports")
@NotNullByDefault
public enum CheckState {
    /// No selection.
    UNCHECKED,
    /// Full selection.
    CHECKED,
    /// Partial selection.
    INDETERMINATE
}
