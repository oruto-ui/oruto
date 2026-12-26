package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// The edge followed when the size of a scrolling document changes.
@SuppressWarnings("exports")
@NotNullByDefault
public enum AnchorGravity {
    /// Preserve the first visible item and its offset.
    START,
    /// Follow the end while pinned there, otherwise preserve the reading position.
    END
}
