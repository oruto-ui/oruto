package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Column-width allocation strategy for {@link FlowTableWidget}.
@NotNullByDefault
public enum TableLayoutMode {
    /// Content-driven column sizing interpolating between {@code minContent} and {@code maxContent}.
    AUTO,
    /// Fixed proportional distribution dividing available width evenly or by explicit weights.
    FIXED
}
