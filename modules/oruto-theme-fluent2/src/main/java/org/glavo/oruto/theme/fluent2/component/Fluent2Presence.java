package org.glavo.oruto.theme.fluent2.component;

import org.glavo.oruto.widgets.AvatarStatus;
import org.jetbrains.annotations.NotNullByDefault;

/// WinUI 3 / Fluent 2 contact presence status rendered on {@link Fluent2Persona}.
@NotNullByDefault
public enum Fluent2Presence {
    /// No presence indicator dot.
    NONE,
    /// Available and active.
    AVAILABLE,
    /// Temporarily away or idle.
    AWAY,
    /// Busy in a meeting or activity.
    BUSY,
    /// Do not disturb (high-priority negative ring).
    DO_NOT_DISTURB,
    /// Offline or disconnected.
    OFFLINE;

    /// Maps this Fluent 2 presence state onto the shared {@link AvatarStatus} indicator.
    public AvatarStatus toAvatarStatus() {
        return switch (this) {
            case NONE -> AvatarStatus.NONE;
            case AVAILABLE -> AvatarStatus.ONLINE;
            case AWAY -> AvatarStatus.AWAY;
            case BUSY, DO_NOT_DISTURB -> AvatarStatus.BUSY;
            case OFFLINE -> AvatarStatus.OFFLINE;
        };
    }
}
