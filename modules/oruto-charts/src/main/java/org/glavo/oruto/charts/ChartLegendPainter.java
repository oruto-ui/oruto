package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared legend swatch-and-label painter reused across Cartesian, polar, pie, and 3D charts.
@NotNullByDefault
public final class ChartLegendPainter {
    /// Static painter only.
    private ChartLegendPainter() {}

    /// Draws a rounded legend color swatch and vertically centered label, dimming hidden entries.
    public static void paintItem(Canvas canvas, ThemePalette palette, Rect rect, Color color, boolean hidden,
                                 TextLayoutResult text, float swatchWidth, float swatchHeight,
                                 float swatchRadius, float labelOffsetX) {
        Color swatch = hidden ? ChartChrome.withAlpha(color, 0.25f) : color;
        Color ink = hidden ? palette.textDisabled() : palette.textSecondary();
        paintItem(canvas, rect, swatch, ink, text, swatchWidth, swatchHeight, swatchRadius, labelOffsetX);
    }

    /// Draws a rounded legend color swatch and vertically centered label with explicit colors.
    public static void paintItem(Canvas canvas, Rect rect, Color swatch, Color ink,
                                 TextLayoutResult text, float swatchWidth, float swatchHeight,
                                 float swatchRadius, float labelOffsetX) {
        canvas.fillRoundedRect(
                RoundedRect.of(rect.x(), rect.centerY() - swatchHeight * 0.5f, swatchWidth, swatchHeight, swatchRadius),
                Brush.solid(swatch));
        canvas.drawGlyphRuns(text.glyphRuns(), rect.x() + labelOffsetX,
                rect.centerY() - text.extent().height() * 0.5f, Brush.solid(ink));
    }
}
