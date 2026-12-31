package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Visibility and lifecycle activity state of an {@link Activity} subtree.
@NotNullByDefault
public enum ActivityMode {
    /// Rendered, interactive, with active effects, tickers, and activeScope.
    VISIBLE,
    /// Retained in memory with preserved state, excluded from layout, paint, hit-testing, and focus,
    /// with paused mountScope effects and tickers and closed activeScope.
    HIDDEN
}
