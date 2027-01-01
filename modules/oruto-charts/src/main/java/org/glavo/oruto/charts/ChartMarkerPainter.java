package org.glavo.oruto.charts;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.charts.trace.MarkerShape;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared vector marker glyph painter reused across Cartesian and polar chart series.
@NotNullByDefault
public final class ChartMarkerPainter {
    /// Static painter only.
    private ChartMarkerPainter() {}

    /// Renders one vector marker glyph centered at {@code (cx, cy)}.
    public static void paintMarker(Canvas canvas, MarkerShape shape, float cx, float cy, float r,
                                   Brush fill, @Nullable Brush outline, float outlineWidth) {
        switch (shape) {
            case NONE -> {}
            case CIRCLE -> {
                canvas.fillCircle(cx, cy, r, fill);
                if (outline != null && outlineWidth > 0f) canvas.strokeCircle(cx, cy, r, outlineWidth, outline);
            }
            case SQUARE -> {
                var box = new Rect(cx - r, cy - r, r * 2f, r * 2f);
                canvas.fillRect(box, fill);
                if (outline != null && outlineWidth > 0f) {
                    canvas.strokeRoundedRect(
                            RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 0f), outlineWidth, outline);
                }
            }
            case DIAMOND -> {
                var p = Path.builder();
                p.moveTo(cx, cy - r);
                p.lineTo(cx + r, cy);
                p.lineTo(cx, cy + r);
                p.lineTo(cx - r, cy);
                p.closePath();
                var path = p.build();
                canvas.fillPath(path, FillRule.NON_ZERO, fill);
                if (outline != null && outlineWidth > 0f) canvas.strokePath(path, Stroke.width(outlineWidth), outline);
            }
            case TRIANGLE_UP -> {
                var p = Path.builder();
                p.moveTo(cx, cy - r);
                p.lineTo(cx + r * 0.95f, cy + r * 0.85f);
                p.lineTo(cx - r * 0.95f, cy + r * 0.85f);
                p.closePath();
                var path = p.build();
                canvas.fillPath(path, FillRule.NON_ZERO, fill);
                if (outline != null && outlineWidth > 0f) canvas.strokePath(path, Stroke.width(outlineWidth), outline);
            }
            case CROSS -> {
                var p = Path.builder();
                p.moveTo(cx - r, cy);
                p.lineTo(cx + r, cy);
                p.moveTo(cx, cy - r);
                p.lineTo(cx, cy + r);
                canvas.strokePath(p.build(), Stroke.width(Math.max(1.4f, r * 0.4f)).capRound(), fill);
            }
            case RING -> canvas.strokeCircle(cx, cy, r, Math.max(1.5f, r * 0.45f), fill);
        }
    }
}
