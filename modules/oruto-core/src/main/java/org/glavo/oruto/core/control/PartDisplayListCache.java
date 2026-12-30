package org.glavo.oruto.core.control;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Per-part immutable {@link DisplayList} cache enabling O(1) subtree reuse in {@code SceneDamage}
/// when only a subset of a high-density control's sub-parts changes state.
@NotNullByDefault
public final class PartDisplayListCache {
    /// Cached recording for one sub-part together with the geometry and scale it was recorded for.
    @NotNullByDefault
    private record Entry(Rect bounds, float scale, DisplayList list) {}

    /// Cached entries keyed by stable {@link PartId}.
    private final Map<PartId, Entry> entries = new HashMap<>();
    /// Last full-control invalidation context used to keep cache coherent across resize and DPI shifts.
    private Rect lastControlBounds = Rect.EMPTY;
    /// Last scale factor recorded into this cache.
    private float lastScale = Float.NaN;
    /// Cumulative number of part recordings executed (for profiling and regression verification).
    private int recordCount;

    /// Creates an empty cache.
    public PartDisplayListCache() {}

    /// Invalidates all entries when control bounds, scale factor, or full paint dirty state changed.
    public void prepare(Control<?, ?> control, Rect controlBounds, float scale) {
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(controlBounds, "controlBounds");
        if (control.isFullPaintDirty()
                || !controlBounds.equals(lastControlBounds)
                || Float.floatToRawIntBits(scale) != Float.floatToRawIntBits(lastScale)) {
            entries.clear();
            lastControlBounds = controlBounds;
            lastScale = scale;
        }
    }

    /// Returns the cached immutable {@link DisplayList} for {@code part}, re-recording only when missing,
    /// resized, rescaled, or marked dirty by {@link Control#invalidatePaint(PartId)}.
    public DisplayList getOrRecord(Control<?, ?> control, PartId part, Rect bounds, float scale,
                                   Consumer<Canvas> painter) {
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(painter, "painter");
        @Nullable Entry cached = entries.get(part);
        if (cached != null
                && !control.isPartPaintDirty(part)
                && cached.bounds().equals(bounds)
                && Float.floatToRawIntBits(cached.scale()) == Float.floatToRawIntBits(scale)) {
            return cached.list();
        }
        DisplayList recorded = DisplayList.record(painter);
        entries.put(part, new Entry(bounds, scale, recorded));
        recordCount++;
        return recorded;
    }

    /// Drops all cached recordings (call from {@code ControlSkin.uninstall} or {@code onUnmount}).
    public void clear() {
        entries.clear();
        lastControlBounds = Rect.EMPTY;
        lastScale = Float.NaN;
    }

    /// Number of part recordings performed since creation or the last {@link #resetRecordCount()}.
    public int recordCount() {
        return recordCount;
    }

    /// Resets the diagnostic recording counter.
    public void resetRecordCount() {
        recordCount = 0;
    }
}
