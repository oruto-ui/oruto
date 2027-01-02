package org.glavo.oruto.theme.material3;

import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.PropertyKey;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Positional role of a row inside an M3 Expressive segmented list container, driving outer/inner corner radii
/// and automatic bottom-divider suppression.
@NotNullByDefault
public enum M3ListSegmentPosition {
    /// Single standalone item using outer (`16dp`) radii on all four corners.
    ONLY,
    /// Leading item using outer (`16dp`) top corners and inner (`4dp`) bottom corners.
    FIRST,
    /// Interior item using inner (`4dp`) radii on all four corners.
    MIDDLE,
    /// Trailing item using inner (`4dp`) top corners and outer (`16dp`) bottom corners.
    LAST;

    /// Sparse property key storing the injected segment position on list row widgets.
    public static final PropertyKey<M3ListSegmentPosition> KEY = new PropertyKey<>();

    /// Assigns or clears the segment position on {@code widget}, invalidating paint and layout if changed.
    public static void set(Widget widget, @Nullable M3ListSegmentPosition position) {
        if (widget.property(KEY) == position) return;
        widget.setProperty(KEY, position);
        widget.markDirty(DirtyDomain.LAYOUT);
        widget.markDirty(DirtyDomain.PAINT);
    }

    /// Reads the assigned segment position from {@code widget}, or {@code null} when unsegmented.
    public static @Nullable M3ListSegmentPosition of(Widget widget) {
        return widget.property(KEY);
    }
}
