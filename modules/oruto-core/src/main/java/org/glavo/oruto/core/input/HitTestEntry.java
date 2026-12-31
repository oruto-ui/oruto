package org.glavo.oruto.core.input;

import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Frozen geometry in viewport units, paired with the generation that produced it.
@NotNullByDefault
public record HitTestEntry(Widget widget, MountId mountId, @Nullable PartId partId,
                           Rect worldBounds, Rect clipBounds, HitTestPolicy policy,
                           boolean disabled, boolean touchSlopEnabled,
                           @Nullable HitShape hitShape, @Nullable Insets hitInsets) {
    /// Parts use the same mount generation as their owner.
    public HitTestEntry {
        Objects.requireNonNull(widget);
        Objects.requireNonNull(mountId);
        Objects.requireNonNull(worldBounds);
        Objects.requireNonNull(clipBounds);
        Objects.requireNonNull(policy);
    }

    /// Creates a rectangular entry without custom {@link HitShape} or {@link Insets} expansion.
    public HitTestEntry(Widget widget, MountId mountId, @Nullable PartId partId,
                        Rect worldBounds, Rect clipBounds, HitTestPolicy policy,
                        boolean disabled, boolean touchSlopEnabled) {
        this(widget, mountId, partId, worldBounds, clipBounds, policy, disabled, touchSlopEnabled, null, null);
    }
}
