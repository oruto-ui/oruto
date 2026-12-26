package org.glavo.oruto.widgets;

import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.*;

/// Segment label doubles as its accessible name, including in icon-only mode.
@SuppressWarnings("exports")
@NotNullByDefault
public record SegmentOption<T>(T value, String label, @Nullable StandardIcon icon, boolean disabled,
                               boolean iconOnly) {
    public SegmentOption(T value, String label, @Nullable StandardIcon icon, boolean disabled) {
        this(value, label, icon, disabled, false);
    }
    public static <T> SegmentOption<T> of(T value, String label) { return of(value, label, null); }
    public static <T> SegmentOption<T> of(T value, String label, @Nullable StandardIcon icon) {
        return new SegmentOption<>(value, label, icon, false);
    }
    public static <T> SegmentOption<T> iconOnly(T value, StandardIcon icon, String accessibleLabel) {
        return new SegmentOption<>(value, accessibleLabel, icon, false, true);
    }
}
