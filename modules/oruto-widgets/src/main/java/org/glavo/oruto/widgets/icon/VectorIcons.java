package org.glavo.oruto.widgets.icon;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Shared icon centerlines in a normalized 16 by 16 view box.
@NotNullByDefault
public final class VectorIcons {
    /// One immutable geometry per icon.
    private static final Path @Unmodifiable [] PATHS = Arrays.stream(StandardIcon.values())
            .map(VectorIcons::compile).toArray(Path[]::new);

    /// Static access only.
    private VectorIcons() {}

    /// Returns a shared centerline for custom skins.
    public static Path path(StandardIcon icon) {
        return PATHS[icon.ordinal()];
    }

    /// Strokes an aspect-preserving icon in logical units.
    public static void paint(Canvas canvas, StandardIcon icon, Rect bounds, Color color, float strokeWidth) {
        if (bounds.isEmpty()) return;
        float scale = Math.min(bounds.width(), bounds.height()) / 16;
        var matrix = new Affine(scale, 0, bounds.centerX() - 8 * scale, 0, scale, bounds.centerY() - 8 * scale);
        canvas.withTransform(matrix, c -> c.strokePath(path(icon),
                Stroke.width(strokeWidth / scale).capRound().joinRound(), Brush.solid(color)));
    }

    /// Appends a polyline with rounded joins.
    private static void line(Path.Builder path, float... points) {
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
    }

    /// Builds icon geometry once at class initialization.
    private static Path compile(StandardIcon icon) {
        var p = Path.builder();
        switch (icon) {
            case CHECK -> line(p, 2, 8, 6, 12, 14, 4);
            case PLUS -> {
                line(p, 3, 8, 13, 8);
                line(p, 8, 3, 8, 13);
            }
            case EYE, EYE_OFF -> {
                p.moveTo(1.5f, 8);
                p.cubicTo(5, 2, 11, 2, 14.5f, 8);
                p.cubicTo(11, 14, 5, 14, 1.5f, 8);
                p.addCircle(8, 8, 2.3f);
                if (icon == StandardIcon.EYE_OFF) line(p, 2.5f, 2.5f, 13.5f, 13.5f);
            }
            case MINUS -> line(p, 3, 8, 13, 8);
            case CHEVRON_DOWN -> line(p, 3, 6, 8, 11, 13, 6);
            case CHEVRON_UP -> line(p, 3, 10, 8, 5, 13, 10);
            case CHEVRON_LEFT -> line(p, 10, 3, 5, 8, 10, 13);
            case CHEVRON_RIGHT -> line(p, 6, 3, 11, 8, 6, 13);
            case CLOSE, WINDOW_CLOSE -> {
                line(p, 3, 3, 13, 13);
                line(p, 3, 13, 13, 3);
            }
            case CALENDAR -> {
                p.addRoundedRect(org.glavo.oruto.base.geometry.RoundedRect.of(2, 3, 12, 11, 2));
                line(p, 2, 6.5f, 14, 6.5f);
                line(p, 5, 1.5f, 5, 4.5f);
                line(p, 11, 1.5f, 11, 4.5f);
            }
            case SEARCH -> {
                p.addCircle(6.5f, 6.5f, 5);
                line(p, 10, 10, 14, 14);
            }
            case INFO -> {
                p.addCircle(8, 8, 6.5f);
                line(p, 8, 4.5f, 8, 4.7f);
                line(p, 7, 7, 8, 7, 8, 11, 9, 11);
            }
            case WARNING -> {
                line(p, 8, 1, 15, 14, 1, 14);
                p.closePath();
                line(p, 8, 6, 8, 9);
                line(p, 8, 11.5f, 8, 11.7f);
            }
            case ERROR -> {
                p.addCircle(8, 8, 6.5f);
                line(p, 5.5f, 5.5f, 10.5f, 10.5f);
                line(p, 5.5f, 10.5f, 10.5f, 5.5f);
            }
            case SUCCESS -> {
                p.addCircle(8, 8, 6.5f);
                line(p, 4.5f, 8, 7, 10.5f, 11.5f, 6);
            }
            case WINDOW_MINIMIZE -> line(p, 3, 9, 13, 9);
            case WINDOW_MAXIMIZE -> p.addRect(new Rect(3, 3, 10, 10));
            case WINDOW_RESTORE -> {
                p.addRect(new Rect(2, 5, 9, 9));
                line(p, 5, 5, 5, 2, 14, 2, 14, 11, 11, 11);
            }
            case SETTINGS -> {
                p.addCircle(8, 8, 2.5f);
                p.addCircle(8, 8, 5.2f);
                for (int i = 0; i < 8; i++) {
                    double angle = i * Math.PI / 4.0;
                    float cos = (float) Math.cos(angle);
                    float sin = (float) Math.sin(angle);
                    line(p, 8 + cos * 5.2f, 8 + sin * 5.2f, 8 + cos * 7.0f, 8 + sin * 7.0f);
                }
            }
            case CLOCK -> {
                p.addCircle(8, 8, 6.5f);
                line(p, 8, 4.2f, 8, 8.2f, 11.0f, 10.0f);
            }
            case STAR -> {
                for (int i = 0; i < 10; i++) {
                    double angle = -Math.PI / 2.0 + i * Math.PI / 5.0;
                    float r = (i % 2 == 0) ? 6.8f : 2.9f;
                    float x = 8f + (float) Math.cos(angle) * r;
                    float y = 8.4f + (float) Math.sin(angle) * r;
                    if (i == 0) p.moveTo(x, y);
                    else p.lineTo(x, y);
                }
                p.closePath();
            }
        }
        return p.build();
    }
}
