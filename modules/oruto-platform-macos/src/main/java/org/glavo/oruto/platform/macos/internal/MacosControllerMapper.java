package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import java.util.Locale;

/// GameController framework value conversions.
@NotNullByDefault
public final class MacosControllerMapper {
    /// Static conversions only.
    private MacosControllerMapper() {}

    /// Uses both available device labels.
    public static ControllerGlyphStyle inferGlyphStyle(@Nullable String vendor, @Nullable String category) {
        String name = (vendor == null ? "" : vendor) + " " + (category == null ? "" : category);
        return ControllerGlyphStyle.infer(0, 0, name, name.toLowerCase(Locale.ROOT).contains("steam"));
    }

    /// Converts positive up to positive down.
    public static float normalizeStickY(float value) { return Math.clamp(-value, -1f, 1f); }

    /// Negative levels denote missing battery telemetry.
    public static int batteryPercent(float level) {
        return level < 0 || !Float.isFinite(level) ? -1 : Math.clamp(Math.round(level * 100), 0, 100);
    }

    /// GCDeviceBatteryStateCharging.
    public static boolean isCharging(long state) { return state == 2; }
}
