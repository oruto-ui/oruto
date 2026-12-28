package org.glavo.oruto.platform.web;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplaySubpixelOrder;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Single-viewport [DisplayTopologyCapability] tracking browser color gamut and dynamic range.
@NotNullByDefault
final class WebDisplayTopology implements DisplayTopologyCapability {
    /// Synthetic display ID for the browser viewport.
    private final long displayId;
    /// Logical viewport dimensions.
    private Size logicalSize;
    /// Device pixel ratio.
    private float scaleFactor;
    /// Negotiated panel color gamut.
    private DisplayColorSpace colorSpace = DisplayColorSpace.SRGB;
    /// Negotiated HDR headroom multiplier (`>= 1.0f`).
    private float hdrHeadroom = 1.0f;
    /// Cached display snapshot.
    private @Unmodifiable List<DisplayInfo> displays;
    /// Optional change observer on the host thread.
    private @Nullable Runnable listener;

    /// Initializes an SDR sRGB browser display snapshot.
    WebDisplayTopology(long displayId, Size logicalSize, float scaleFactor) {
        this.displayId = displayId;
        this.logicalSize = logicalSize;
        this.scaleFactor = scaleFactor > 0f && Float.isFinite(scaleFactor) ? scaleFactor : 1f;
        this.displays = List.of(snapshot());
    }

    /// Maps browser media-query color gamut and dynamic range payloads into [DisplayCapabilities].
    static DisplayCapabilities interpret(String colorGamut, String dynamicRange, float rawHeadroom) {
        boolean hdr = "high".equalsIgnoreCase(dynamicRange);
        float headroom = hdr
                ? (Float.isFinite(rawHeadroom) && rawHeadroom >= 1f ? rawHeadroom : 2.0f)
                : 1.0f;
        DisplayColorSpace space = hdr
                ? DisplayColorSpace.EXTENDED_LINEAR_SRGB
                : switch (colorGamut.toLowerCase(java.util.Locale.ROOT)) {
                    case "rec2020" -> DisplayColorSpace.REC_2020;
                    case "p3", "display-p3" -> DisplayColorSpace.DISPLAY_P3;
                    default -> DisplayColorSpace.SRGB;
                };
        return new DisplayCapabilities(60f, DisplaySubpixelOrder.UNKNOWN, space, headroom,
                DisplayMedium.STANDARD, Color.REFERENCE_SDR_WHITE_NITS);
    }

    /// Updates logical viewport dimensions and scale without altering color capabilities.
    void updateMetrics(Size nextSize, float nextScale) {
        float validScale = nextScale > 0f && Float.isFinite(nextScale) ? nextScale : 1f;
        if (logicalSize.equals(nextSize) && Float.compare(scaleFactor, validScale) == 0) return;
        logicalSize = nextSize;
        scaleFactor = validScale;
        publish();
    }

    /// Updates color gamut and HDR headroom reported by browser `matchMedia` listeners.
    void updateColorCaps(String colorGamut, String dynamicRange, float rawHeadroom) {
        var caps = interpret(colorGamut, dynamicRange, rawHeadroom);
        if (caps.colorSpace() == colorSpace && Float.compare(caps.hdrHeadroom(), hdrHeadroom) == 0) return;
        colorSpace = caps.colorSpace();
        hdrHeadroom = caps.hdrHeadroom();
        publish();
    }

    /// Rebuilds the snapshot list and notifies the registered listener if any.
    private void publish() {
        displays = List.of(snapshot());
        @Nullable var cb = listener;
        if (cb != null) cb.run();
    }

    /// Materializes the current single-display descriptor.
    private DisplayInfo snapshot() {
        float w = Math.max(0f, logicalSize.width());
        float h = Math.max(0f, logicalSize.height());
        var bounds = new Rect(0f, 0f, w, h);
        var phys = new IntRect(0, 0, Math.max(1, Math.round(w * scaleFactor)), Math.max(1, Math.round(h * scaleFactor)));
        var caps = new DisplayCapabilities(60f, DisplaySubpixelOrder.UNKNOWN, colorSpace, hdrHeadroom,
                DisplayMedium.STANDARD, Color.REFERENCE_SDR_WHITE_NITS);
        return new DisplayInfo(displayId, "Browser Display", true, bounds, bounds, phys, scaleFactor, caps);
    }

    /// Returns the single active browser display descriptor.
    @Override public @Unmodifiable List<DisplayInfo> displays() {
        return displays;
    }

    /// Registers or clears the change listener.
    @Override public void setListener(@Nullable Runnable onTopologyChanged) {
        this.listener = onTopologyChanged;
    }
}
