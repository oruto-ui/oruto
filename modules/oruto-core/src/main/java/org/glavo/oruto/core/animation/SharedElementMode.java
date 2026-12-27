package org.glavo.oruto.core.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// How an element crosses between containers.
@SuppressWarnings("exports")
@NotNullByDefault
public enum SharedElementMode {
    /// Cross-fades an immutable snapshot of the departed widget into the new mount.
    SNAPSHOT_CROSSFADE,
    /// Moves the existing [org.glavo.oruto.core.component.MovableContent] mount with its state intact.
    LIVE_TRANSFER
}
