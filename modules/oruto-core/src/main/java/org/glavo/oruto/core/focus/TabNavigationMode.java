package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls how sequential {@code Tab} and {@code Shift+Tab} traversal interacts with a container's descendants.
@NotNullByDefault
public enum TabNavigationMode {
    /// Descendants participate individually in sequential tab order (default).
    CONTINUE,
    /// The container occupies a single sequential tab stop, entering its remembered, auto-focused,
    /// or first candidate once and exiting on the next {@code Tab} or {@code Shift+Tab}.
    ONCE,
    /// Omits the container's subtree from sequential tab order while allowing pointer or programmatic focus
    /// when permitted by its {@link FocusPolicy}.
    NONE
}
