package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Optional presence indicator badge rendered on the bottom-end corner of an {@link Avatar}.
@SuppressWarnings("exports")
@NotNullByDefault
public enum AvatarStatus {
    /// No presence dot is shown.
    NONE,
    /// User is active and reachable.
    ONLINE,
    /// User is temporarily idle or away.
    AWAY,
    /// User is busy or in do-not-disturb mode.
    BUSY,
    /// User is offline or disconnected.
    OFFLINE
}
