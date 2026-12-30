package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls how inline box decorations (borders, rounded corners, and padding) behave across wrapped lines.
@NotNullByDefault
public enum BoxDecorationBreak {
    /// Rounds leading corners only on the first fragment and trailing corners only on the last fragment,
    /// omitting interior split vertical borders.
    SLICE,
    /// Draws complete rounded corners and full borders on every wrapped fragment.
    CLONE
}
