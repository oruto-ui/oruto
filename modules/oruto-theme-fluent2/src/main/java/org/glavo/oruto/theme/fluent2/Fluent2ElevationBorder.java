package org.glavo.oruto.theme.fluent2;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LinearGradient;
import org.jetbrains.annotations.NotNullByDefault;

/// Generates Microsoft Fluent 2's signature 1px top-light gradient Control Elevation Border.
@NotNullByDefault
public final class Fluent2ElevationBorder {
    /// Helper factory only.
    private Fluent2ElevationBorder() {}

    /// Returns the vertical gradient brush simulating Fluent 2 specular top highlight and bottom lip shadow.
    public static Brush controlBorder(Rect bounds, boolean dark, boolean pressed, boolean accent) {
        Objects.requireNonNull(bounds, "bounds");
        Color top;
        Color bottom;
        if (accent) {
            if (pressed) {
                top = Color.argb8(0x08FFFFFF);
                bottom = Color.argb8(0x08FFFFFF);
            } else {
                top = Color.argb8(0x0AFFFFFF);
                bottom = Color.argb8(0x66000000);
            }
        } else if (dark) {
            if (pressed) {
                top = Color.argb8(0x05FFFFFF);
                bottom = Color.argb8(0x05FFFFFF);
            } else {
                // Linear-calibrated subtle specular highlight and resting bottom stroke over dark surfaces.
                top = Color.argb8(0x09FFFFFF);
                bottom = Color.argb8(0x05FFFFFF);
            }
        } else {
            if (pressed) {
                top = Color.argb8(0x1E000000);
                bottom = Color.argb8(0x1E000000);
            } else {
                // Linear-calibrated top highlight and bottom bevel lip over light surfaces.
                top = Color.argb8(0x1E000000);
                bottom = Color.argb8(0x52000000);
            }
        }
        float y0 = bounds.y();
        float y1 = bounds.height() > 0f ? bounds.maxY() : y0 + 1f;
        return new LinearGradient(
                new Point(bounds.x(), y0),
                new Point(bounds.x(), y1),
                List.of(new ColorStop(0f, top), new ColorStop(1f, bottom)),
                GradientSpread.CLAMP,
                GradientInterpolation.SRGB);
    }
}
