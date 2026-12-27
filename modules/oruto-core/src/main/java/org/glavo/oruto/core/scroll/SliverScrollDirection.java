package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Direction of the latest scroll movement in the viewport.
@SuppressWarnings("exports")
@NotNullByDefault
public enum SliverScrollDirection {
    /// No active directional scroll movement.
    IDLE,
    /// Scrolling toward decreasing scroll offsets (revealing leading content).
    FORWARD,
    /// Scrolling toward increasing scroll offsets (revealing trailing content).
    REVERSE
}
