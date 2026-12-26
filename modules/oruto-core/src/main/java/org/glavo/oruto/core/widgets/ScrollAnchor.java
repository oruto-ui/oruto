package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A reading position measured from the start of a stable item in logical units.
@SuppressWarnings("exports")
@NotNullByDefault
public record ScrollAnchor(Object businessKey, double intraItemOffsetDp, AnchorGravity gravity) {
    /// Requires a stable key and a finite local offset.
    public ScrollAnchor {
        Objects.requireNonNull(businessKey);
        Objects.requireNonNull(gravity);
        if (!Double.isFinite(intraItemOffsetDp)) throw new IllegalArgumentException("Invalid anchor offset");
    }
}
