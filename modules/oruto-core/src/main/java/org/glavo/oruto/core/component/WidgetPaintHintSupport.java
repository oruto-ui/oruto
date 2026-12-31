package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.scene.RasterCachePolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages sparse partial paint invalidation hints, repaint boundaries, and static raster cache policies for {@link Widget}.
@NotNullByDefault
final class WidgetPaintHintSupport {
    /// Sparse local-rect hints accumulated by {@link Widget#invalidatePaint(Rect)}; null means full repaint.
    static final PropertyKey<PaintHintState> PAINT_HINT = new PropertyKey<>();
    /// Whether the scene fragment may be shared across commits.
    static final PropertyKey<Boolean> REPAINT = new PropertyKey<>();
    /// Opt-in raster cache hint attached only to widgets requesting offscreen subtree caching.
    static final PropertyKey<RasterCachePolicy> RASTER_CACHE = new PropertyKey<>();

    /// Tracks pending partial paint rects without allocating on widgets that only use full invalidation.
    @NotNullByDefault
    static final class PaintHintState {
        /// Maximum rects tracked before coalescing back to full invalidation.
        static final int MAX_RECTS = 8;
        /// Pending local damage rectangles.
        final List<Rect> rects = new ArrayList<>(4);
        /// Whether pending hints have collapsed to a full repaint.
        boolean full;
    }

    /// Utility class.
    private WidgetPaintHintSupport() {}

    /// Marks any pending partial paint hint as requiring a full repaint.
    static void markFullPaintInvalidated(Widget widget) {
        @Nullable var hint = widget.property(PAINT_HINT);
        if (hint != null) {
            hint.rects.clear();
            hint.full = true;
        }
        widget.onFullPaintInvalidated();
    }

    /// Records a partial widget-local paint invalidation hint and schedules a paint commit.
    static void invalidatePaint(Widget widget, Rect localBounds) {
        if (localBounds.isEmpty()) return;
        @Nullable var hint = widget.property(PAINT_HINT);
        if (hint == null) {
            hint = new PaintHintState();
            widget.store(PAINT_HINT, hint);
        }
        if (!hint.full) {
            if (hint.rects.size() >= PaintHintState.MAX_RECTS) {
                hint.rects.clear();
                hint.full = true;
                widget.onFullPaintInvalidated();
            } else {
                hint.rects.add(localBounds);
            }
        }
        widget.markDirtyRaw(DirtyDomain.PAINT);
    }

    /// Returns accumulated local paint invalidation hints, or {@code null} when a full repaint is required.
    static @Nullable DamageRegion pendingPaintHint(Widget widget) {
        @Nullable var hint = widget.property(PAINT_HINT);
        if (hint == null || hint.full || hint.rects.isEmpty()) return null;
        var builder = DamageRegion.builder();
        for (int i = 0; i < hint.rects.size(); i++) {
            builder.add(hint.rects.get(i));
        }
        return builder.build();
    }

    /// Clears pending partial paint hints after a projection pass completes.
    static void clearPaintHint(Widget widget) {
        @Nullable var hint = widget.property(PAINT_HINT);
        if (hint != null) {
            hint.rects.clear();
            hint.full = false;
        }
    }

    /// Returns the opt-in raster cache policy for {@code widget}.
    static RasterCachePolicy rasterCachePolicy(Widget widget) {
        var policy = widget.property(RASTER_CACHE);
        return policy == null ? RasterCachePolicy.NONE : policy;
    }
}
