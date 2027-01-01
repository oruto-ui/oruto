package org.glavo.oruto.example.launcher;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;

/// Layered pixel landscape reused by the dashboard and preset swatches.
@NotNullByDefault
final class LauncherBackdrop extends Widget implements OverlayPainter {
    /// Landscape colors from horizon to foreground.
    private final BackdropPreset preset;
    /// Background softening in logical pixels.
    private final float blur;

    /// Creates a static backdrop for the current preference.
    LauncherBackdrop(BackdropPreset preset, float blur) {
        this.preset = preset;
        this.blur = blur;
    }

    /// Fills a bounded stage.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(new Size(Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 160,
                Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 180));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Draws a setting sun, staggered ridgelines and silhouettes of firs.
    @Override
    public void paintOverlay(Canvas canvas, Rect area) {
        float w = area.width(), h = area.height();
        if (w <= 0 || h <= 0) return;
        if (preset == BackdropPreset.CLEAN_SURFACE) {
            canvas.fillRect(area, Brush.solid(Theme.from(environment()).palette().canvas()));
            return;
        }
        int sky = switch (preset) {
            case TWILIGHT_PEAKS -> 0x3c438c;
            case EMERALD_VALLEY -> 0x116c72;
            case DEEP_SLATE -> 0x233954;
            default -> 0x661f48;
        };
        int horizon = switch (preset) {
            case TWILIGHT_PEAKS -> 0xffb69c;
            case EMERALD_VALLEY -> 0xace3a4;
            case DEEP_SLATE -> 0x85a4bb;
            default -> 0xff8847;
        };
        Color top = Color.argb8(0xff000000 | sky);
        Color low = Color.argb8(0xff000000 | horizon);
        canvas.fillRect(area, Gradient.linear(0, 0, 0, h * 0.74f, top, low));
        canvas.withClip(area, c -> {
            for (int i = 0; i < 42; i++) {
                c.fillRect(new Rect(w * (i * 37 % 101) / 101, h * (i * 17 % 43) / 100, 2, 2),
                        Brush.solid(Color.argb8(0xaaffffea)));
            }
            float r = Math.min(w * 0.11f, h * 0.18f);
            if (h <= 300) {
                c.fillCircle(w * 0.79f, h * 0.38f, r * 1.18f, Brush.solid(Color.argb8(0x37fff5cd)));
                c.fillCircle(w * 0.79f, h * 0.38f, r, Brush.solid(Color.argb8(0xfffff1cd)));
            }
            float dx = w / 96;
            for (int layer = 0; layer < 4; layer++) {
                var ink = Brush.solid(top.lerpOklab(layer == 0 ? low : Color.BLACK, layer == 0 ? 0.38f : 0.13f * layer));
                for (int i = 0; i < 96; i++) {
                    double ridge = Math.abs(Math.sin(i * 0.089 + layer * 2.1)) + 0.3 * Math.sin(i * 0.24 + layer);
                    float y = h * (0.61f + layer * 0.135f - (float) Math.round(ridge * 11) / 48);
                    c.fillRect(new Rect(dx * i, y, dx + 0.6f, Math.max(0, h - y)), ink);
                    if (layer == 3 && i % 5 == 0) {
                        for (int j = 0; j < 4; j++) {
                            c.fillRect(new Rect(dx * (i - j * 0.5f), y - (4 - j) * h * 0.049f,
                                    dx * (j + 1), h * 0.056f), ink);
                        }
                    }
                }
            }
        });
        if (blur > 0) canvas.drawOpticalGlass(RoundedRect.of(0, 0, w, h, 0), OpticalGlassSpec.frosted(blur, Color.TRANSPARENT));
    }
}
