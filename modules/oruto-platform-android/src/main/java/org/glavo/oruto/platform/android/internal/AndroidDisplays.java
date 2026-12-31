package org.glavo.oruto.platform.android.internal;

import java.util.List;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplaySubpixelOrder;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Exposes the active Android display derived from the primary window's [SurfaceMetrics].
@NotNullByDefault
public final class AndroidDisplays implements DisplayTopologyCapability {
    /// Optional host bridge supplying live refresh rate and wide-color capability.
    private final @Nullable AndroidHostBridge bridge;
    /// Current single-display snapshot.
    private @Unmodifiable List<DisplayInfo> displays;
    /// Active topology listener.
    private @Nullable Runnable listener;

    /// Initializes the display list with conservative default capabilities.
    public AndroidDisplays(SurfaceMetrics metrics) {
        this(null, metrics);
    }

    /// Initializes the display list from initial surface metrics and live Android bridge properties.
    public AndroidDisplays(@Nullable AndroidHostBridge bridge, SurfaceMetrics metrics) {
        this.bridge = bridge;
        displays = List.of(fromMetrics(bridge, metrics));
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
        var next = List.of(fromMetrics(bridge, metrics));
        if (displays.equals(next)) return;
        displays = next;
        if (listener != null) listener.run();
    }

    /// Builds a valid [DisplayInfo] clamping safe insets to non-empty work area bounds.
    private static DisplayInfo fromMetrics(@Nullable AndroidHostBridge bridge, SurfaceMetrics metrics) {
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
        int refresh = bridge != null ? bridge.currentRefreshRateHz() : 60;
        float hz = refresh > 0 ? (float) refresh : 60f;
        var gamut = bridge != null && bridge.isWideColorGamut() ? DisplayColorSpace.DISPLAY_P3 : DisplayColorSpace.SRGB;
        var capabilities = new DisplayCapabilities(hz, DisplaySubpixelOrder.NON_STANDARD, gamut, 1f,
                DisplayMedium.STANDARD, org.glavo.oruto.base.color.Color.REFERENCE_SDR_WHITE_NITS);
        return new DisplayInfo(1L, "Android Display", true, bounds, workArea,
                new IntRect(0, 0, pw, ph), metrics.scaleFactor(), capabilities);
    }
}
