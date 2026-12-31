package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Order in which sibling {@link Suspense} boundaries inside a {@link SuspenseList} reveal content.
@NotNullByDefault
public enum SuspenseRevealOrder {
    /// Holds every sibling until all registered boundaries are ready, then reveals all atomically.
    TOGETHER,
    /// Reveals siblings strictly in document order (first to last); later siblings wait for earlier ones.
    FORWARDS,
    /// Reveals siblings strictly in reverse document order (last to first); ideal for bottom-anchored feeds.
    BACKWARDS
}
