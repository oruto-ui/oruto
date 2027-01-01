package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Placement mode for {@link NumberFieldWidget} increment and decrement spin buttons.
@NotNullByDefault
public enum NumberFieldSpinMode {
    /// Horizontal side-by-side decrement and increment buttons inside the trailing accessory (default).
    INLINE,
    /// Stacked vertical up/down chevron spin buttons inside the trailing edge (WinUI 3 compact style).
    COMPACT,
    /// No visible spin buttons; stepping remains available via keyboard and mouse wheel.
    HIDDEN
}
