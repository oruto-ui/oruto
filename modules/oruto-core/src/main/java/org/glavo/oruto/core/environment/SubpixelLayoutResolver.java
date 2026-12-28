package org.glavo.oruto.core.environment;

import java.util.Objects;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplaySubpixelOrder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves safe text subpixel rasterization without inventing unreliable 2D OLED/PenTile filters.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SubpixelLayoutResolver {
    /// Static helper only.
    private SubpixelLayoutResolver() {}

    /// Maps panel properties to an effective [SubpixelLayout], enabling horizontal LCD AA only for
    /// standard displays below 1.5x scale unless an explicit override is supplied.
    public static SubpixelLayout resolve(DisplaySubpixelOrder order,
                                         DisplayMedium medium,
                                         float scaleFactor,
                                         @Nullable SubpixelLayout explicitOverride) {
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(medium, "medium");
        if (explicitOverride != null) return explicitOverride;
        if (medium != DisplayMedium.STANDARD || !Float.isFinite(scaleFactor) || scaleFactor >= 1.5f) {
            return SubpixelLayout.NONE;
        }
        return switch (order) {
            case RGB_HORIZONTAL -> SubpixelLayout.RGB_HORIZONTAL;
            case BGR_HORIZONTAL -> SubpixelLayout.BGR_HORIZONTAL;
            case UNKNOWN, NONE, RGB_VERTICAL, BGR_VERTICAL, NON_STANDARD -> SubpixelLayout.NONE;
        };
    }
}
