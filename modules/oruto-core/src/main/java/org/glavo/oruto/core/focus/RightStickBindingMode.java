package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.NotNullByDefault;

/// Behavior applied when a gamepad's {@link NavigationInputChannel#RIGHT_STICK} is bound to a group.
@NotNullByDefault
public enum RightStickBindingMode {
    /// Smoothly scrolls the visible, unblocked {@code ScrollableViewport} inside the bound group.
    SCROLL_VIEWPORT,
    /// Drives an independent stick navigation cursor inside the bound group with R3 as confirm.
    NAVIGATE_WITH_R3
}
