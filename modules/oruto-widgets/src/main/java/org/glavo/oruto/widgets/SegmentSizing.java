package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Inline cell width distribution strategy for {@link SegmentedControl}.
@NotNullByDefault
public enum SegmentSizing {
    /// Uses equal cell widths when labels are balanced or available space comfortably fits equal cells;
    /// switches to proportional content-based widths when uniform division would crowd or clip longer options.
    AUTO,
    /// Allocates identical inline widths to every segment, using {@code n * maxSegmentWidth} as natural width.
    EQUAL,
    /// Allocates inline widths based on each segment's natural content width plus symmetric padding,
    /// distributing surplus space evenly and shrinking proportionally only when total width falls below natural sum.
    PROPORTIONAL
}
