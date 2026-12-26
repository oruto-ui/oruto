package org.glavo.oruto.core.style;

import org.jetbrains.annotations.NotNullByDefault;

/// Independent flags that can be combined in a single style rule.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PseudoState {
    /// Interaction is disabled.
    DISABLED,
    /// An activation is in progress.
    PRESSED,
    /// A pointer is above the widget.
    HOVERED,
    /// The widget holds focus.
    FOCUSED,
    /// Focus should receive a visible indicator.
    FOCUS_VISIBLE,
    /// A selection includes the widget.
    SELECTED,
    /// The widget has a checked value.
    CHECKED,
    /// The widget or one of its descendants holds focus.
    FOCUS_WITHIN,
    /// Directional input adjusts the focused value.
    EDITED;

    /// Returns this state's bit in a widget mask.
    public int mask() {
        return 1 << ordinal();
    }
}
