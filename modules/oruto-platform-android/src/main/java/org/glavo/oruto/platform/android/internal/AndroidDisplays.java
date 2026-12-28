package org.glavo.oruto.platform.android.internal;

import java.util.List;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Exposes the active Android display derived from the primary window's [SurfaceMetrics].
@NotNullByDefault
public final class AndroidDisplays implements DisplayTopologyCapability {
    /// Current single-display snapshot.
    private @Unmodifiable List<DisplayInfo> displays;
    /// Active topology listener.
    private @Nullable Runnable listener;

    /// Initializes the display list from initial surface metrics.
    public AndroidDisplays(SurfaceMetrics metrics) {
        displays = List.of(fromMetrics(metrics));
    }

    /// Returns the immutable display snapshot.
    @Override
    public @Unmodifiable List<DisplayInfo> displays() {
        return displays;
    }

    /// Installs or clears the topology change listener.
    @Override
    public void setListener(@Nullable Runnable onTopologyChanged) {
        listener = onTopologyChanged;
    }

    /// Updates the display geometry from new surface metrics and notifies listeners on change.
    public void update(SurfaceMetrics metrics) {
        var next = List.of(fromMetrics(metrics));
        if (displays.equals(next)) return;
        displays = next;
        if (listener != null) listener.run();
    }

    /// Builds a valid [DisplayInfo] clamping safe insets to non-empty work area bounds.
    private static DisplayInfo fromMetrics(SurfaceMetrics metrics) {
        float w = Math.max(1f, metrics.logicalSize().width());
        float h = Math.max(1f, metrics.logicalSize().height());
        var bounds = new Rect(0, 0, w, h);
        var insets = metrics.safeInsets();
        float left = Math.clamp(insets.x(), 0f, w);
        float top = Math.clamp(insets.y(), 0f, h);
        float right = Math.clamp(insets.width(), 0f, Math.max(0f, w - left));
        float bottom = Math.clamp(insets.height(), 0f, Math.max(0f, h - top));
        float workW = w - left - right;
        float workH = h - top - bottom;
        var workArea = workW > 0f && workH > 0f ? new Rect(left, top, workW, workH) : bounds;
        int pw = Math.max(1, metrics.physicalSize().width());
        int ph = Math.max(1, metrics.physicalSize().height());
        return new DisplayInfo(1L, "Android Display", true, bounds, workArea,
                new IntRect(0, 0, pw, ph), metrics.scaleFactor());
    }
}
