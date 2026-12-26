package org.glavo.oruto.charts.scale;

import org.glavo.oruto.base.color.Color;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Categorical color cycle assigning distinct series colors with cyclic wrap-around.
@NotNullByDefault
public final class ChartPalette {
    /// Colorblind-safe scientific palette (Okabe-Ito 8-color cycle).
    public static final ChartPalette OKABE_ITO = of(List.of(
            Color.argb8(0xff0072b2), // Blue
            Color.argb8(0xffe69f00), // Orange
            Color.argb8(0xff009e73), // Bluish green
            Color.argb8(0xffd55e00), // Vermilion
            Color.argb8(0xffcc79a7), // Reddish purple
            Color.argb8(0xff56b4e9), // Sky blue
            Color.argb8(0xfff0e442), // Yellow
            Color.argb8(0xff6b7280)  // Neutral slate
    ));

    /// Crisp 10-color OKLCH-balanced categorical palette tuned for light and dark surfaces.
    public static final ChartPalette ORUTO_MODERN = of(List.of(
            Color.argb8(0xff2563eb), // Indigo blue
            Color.argb8(0xff0ea5e9), // Cyan
            Color.argb8(0xff10b981), // Emerald
            Color.argb8(0xfff59e0b), // Amber
            Color.argb8(0xffef4444), // Coral red
            Color.argb8(0xff8b5cf6), // Violet
            Color.argb8(0xffec4899), // Pink
            Color.argb8(0xff14b8a6), // Teal
            Color.argb8(0xff84cc16), // Lime
            Color.argb8(0xfff97316)  // Orange
    ));

    /// Immutable color entries.
    private final @Unmodifiable List<Color> colors;

    /// Rejects empty palettes.
    private ChartPalette(List<Color> colors) {
        this.colors = List.copyOf(colors);
        if (this.colors.isEmpty()) {
            throw new IllegalArgumentException("ChartPalette must contain at least one color");
        }
    }

    /// Creates a palette from a non-empty list of colors.
    public static ChartPalette of(List<Color> colors) {
        return new ChartPalette(Objects.requireNonNull(colors, "colors"));
    }

    /// Number of distinct colors before cycling.
    public int size() {
        return colors.size();
    }

    /// Immutable color entries.
    public @Unmodifiable List<Color> colors() {
        return colors;
    }

    /// Returns the color at {@code index}, wrapping cleanly for any non-negative index.
    public Color colorAt(int index) {
        return colors.get(Math.floorMod(index, colors.size()));
    }
}
