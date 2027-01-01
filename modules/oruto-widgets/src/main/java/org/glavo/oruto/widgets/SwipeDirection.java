package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Logical swipe directions permitted by {@link SwipeToDismiss} and {@link SwipeToDismissWidget}.
///
/// Physical directions automatically flip under right-to-left layout direction.
@NotNullByDefault
public enum SwipeDirection {
    /// Disables swiping in both directions.
    NONE,
    /// Swiping from the inline start edge toward the inline end edge (`+X` in LTR, `-X` in RTL).
    START_TO_END,
    /// Swiping from the inline end edge toward the inline start edge (`-X` in LTR, `+X` in RTL).
    END_TO_START,
    /// Allows swiping in both inline directions.
    BOTH
}
