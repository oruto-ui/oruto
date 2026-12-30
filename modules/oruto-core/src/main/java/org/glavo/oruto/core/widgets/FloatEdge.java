package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Logical edge along which a {@link FloatingItem} anchors inside an {@link ExclusionFlowWidget}.
@NotNullByDefault
public enum FloatEdge {
    /// Leading edge (left in LTR, right in RTL).
    START,
    /// Trailing edge (right in LTR, left in RTL).
    END
}
