package org.glavo.oruto.platform.macos.internal;

import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;

/// AppKit scalar conversions independent of the native bridge.
@NotNullByDefault
public final class MacOSWindowPolicy {
    /// Static helpers.
    private MacOSWindowPolicy() {}
    /// AppKit attention request code.
    public static long attention(AttentionUrgency urgency) { return urgency == AttentionUrgency.CRITICAL ? 0 : 10; }
    /// Unbounded size for an unspecified maximum.
    public static double maximum(float value) { return value > 0 ? value : Double.MAX_VALUE; }
    /// Tablet tilt uses signed normalized components.
    public static float tilt(double value) { return (float) (Math.clamp(value, -1.0, 1.0) * Math.PI / 2); }
    /// Tablet tool and axis normalization.
    public static HostPointerEvent tablet(HostPointerEvent event, boolean eraser, float pressure,
                                          double x, double y, float rotation) {
        return event.withStylusAxes(eraser ? HostStylusTool.ERASER : HostStylusTool.TIP,
                Math.clamp(pressure, 0f, 1f), tilt(x), tilt(y), (float) Math.toRadians(rotation));
    }
}
