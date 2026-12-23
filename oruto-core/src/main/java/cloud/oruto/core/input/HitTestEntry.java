package cloud.oruto.core.input;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.MountId;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.PartId;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Frozen geometry in viewport units, paired with the generation that produced it.
@SuppressWarnings("exports")
@NotNullByDefault
public record HitTestEntry(Widget widget, MountId mountId, @Nullable PartId partId,
                           Rect worldBounds, Rect clipBounds, HitTestPolicy policy,
                           boolean disabled, boolean touchSlopEnabled) {
    /// Parts use the same mount generation as their owner.
    public HitTestEntry {
        Objects.requireNonNull(widget);
        Objects.requireNonNull(mountId);
        Objects.requireNonNull(worldBounds);
        Objects.requireNonNull(clipBounds);
        Objects.requireNonNull(policy);
    }
}
