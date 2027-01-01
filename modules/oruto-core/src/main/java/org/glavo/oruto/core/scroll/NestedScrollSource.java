package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Input origin of a nested scroll delta dispatched through {@link NestedScrollConnection}.
@NotNullByDefault
public enum NestedScrollSource {
    /// Direct touch, pen, or mouse drag gesture.
    DRAG,
    /// Phased precision trackpad scroll gesture.
    TRACKPAD,
    /// Discrete or non-phased mouse wheel scroll.
    WHEEL,
    /// Ballistic, spring, or platform momentum continuation.
    FLING,
    /// Programmatic scroll API or synthetic controller stick scrolling.
    PROGRAMMATIC
}
