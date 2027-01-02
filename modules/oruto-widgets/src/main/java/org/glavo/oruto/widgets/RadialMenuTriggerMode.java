package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Interaction mode governing how a {@link RadialMenu} tracks and confirms sector selection.
@NotNullByDefault
public enum RadialMenuTriggerMode {
    /// Opens and remains visible until the user clicks a sector, presses a hotkey/Enter, or dismisses.
    CLICK,
    /// Blender-style flick mode: tracks the pointer ray past {@code innerRadius} even beyond
    /// {@code outerRadius}, and activates the hovered sector immediately when the trigger is released.
    HOLD_RELEASE
}
