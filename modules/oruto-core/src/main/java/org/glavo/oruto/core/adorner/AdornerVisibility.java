package org.glavo.oruto.core.adorner;

import org.jetbrains.annotations.NotNullByDefault;

/// Visibility rule governing when an attached adorner paints or accepts pointer hits.
@NotNullByDefault
public enum AdornerVisibility {
    /// Hides the adorner when the adorned target is completely clipped or scrolled out of view.
    WHEN_TARGET_VISIBLE,
    /// Keeps the adorner visible while the target is mounted, active, and unblocked by modal barriers.
    ALWAYS_WHILE_ACTIVE
}
