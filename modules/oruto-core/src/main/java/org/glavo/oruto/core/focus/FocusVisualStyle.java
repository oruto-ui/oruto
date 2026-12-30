package org.glavo.oruto.core.focus;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.jetbrains.annotations.NotNullByDefault;

/// Dual-ring high-contrast keyboard focus indicator rendered in the top-level unclipped overlay.
@NotNullByDefault
public record FocusVisualStyle(
        Color primaryColor,
        Color secondaryColor,
        float primaryWidth,
        float secondaryWidth,
        float outset,
        CornerRadii defaultRadii) {
    /// Validates colors, stroke widths, outset, and corner radii.
    public FocusVisualStyle {
        Objects.requireNonNull(primaryColor, "primaryColor");
        Objects.requireNonNull(secondaryColor, "secondaryColor");
        Objects.requireNonNull(defaultRadii, "defaultRadii");
        if (!Float.isFinite(primaryWidth) || primaryWidth < 0f
                || !Float.isFinite(secondaryWidth) || secondaryWidth < 0f
                || !Float.isFinite(outset)) {
            throw new IllegalArgumentException("Invalid focus visual metrics");
        }
    }
}
