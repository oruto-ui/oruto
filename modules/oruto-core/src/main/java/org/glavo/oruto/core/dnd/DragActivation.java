package org.glavo.oruto.core.dnd;

import org.jetbrains.annotations.NotNullByDefault;

/// How an in-app drag source competes for a pointer.
@SuppressWarnings("exports")
@NotNullByDefault
public enum DragActivation {
    /// Start on reaching the movement threshold.
    DRAG,
    /// Start after 500 ms within the movement threshold.
    LONG_PRESS
}
