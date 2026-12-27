package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

import java.util.Objects;

/// Stable section, item and intra-item reading position.
@SuppressWarnings("exports")
@NotNullByDefault
public record SliverAnchor(Object sectionKey, Object itemKey, double intraItemOffsetDp) {
    /// Requires stable keys and a finite offset within the item.
    public SliverAnchor {
        Objects.requireNonNull(sectionKey);
        Objects.requireNonNull(itemKey);
        if (!Double.isFinite(intraItemOffsetDp)) throw new IllegalArgumentException("Nonfinite intra-item offset");
    }
}
