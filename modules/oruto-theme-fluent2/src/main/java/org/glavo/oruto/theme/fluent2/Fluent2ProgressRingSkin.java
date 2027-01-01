package org.glavo.oruto.theme.fluent2;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.widgets.CircularProgressComposition;
import org.glavo.oruto.widgets.ProgressRingWidget;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.WholeControlRotationSkin;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// WinUI 3 Fluent 2 circular {@link ProgressRingWidget} skin supporting determinate Accent arcs
/// and compositor-driven indeterminate variable-sweep rotation.
@NotNullByDefault
final class Fluent2ProgressRingSkin implements ControlSkin<ProgressRingWidget>, WholeControlRotationSkin {
    /// Stationary reduced-motion fallback arc (`240deg`).
    private static final Path REST_ARC = ProgressRingWidget.buildArcPath(-Math.PI * 0.5, Math.PI * 5.0 / 6.0, 36);
    /// Reusable Fluent 2 compositor fan-out sweep.
    private final CircularProgressComposition sweep = CircularProgressComposition.fluent2();

    @Override
    public LayoutMetrics measure(ProgressRingWidget c, LayoutContext cx, BoxConstraints limits) {
        return c.measureWithCenter(cx, limits, 32f, 3f);
    }

    private static boolean moving(ProgressRingWidget c) {
        return c.isIndeterminate()
                && !c.isEffectivelyDisabled()
                && c.animationsEnabled()
                && c.theme().motion() != ThemeMotion.REDUCED;
    }

    private static Brush activeInk(ProgressRingWidget c) {
        var p = c.theme().palette();
        if (c.isEffectivelyDisabled()) return Brush.solid(p.textDisabled());
        return Brush.solid(c.tone() == Tone.ACCENT ? p.accent() : SkinDrawing.tone(c.tone(), p));
    }

    @Override
    public void paint(ProgressRingWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        float stroke = c.resolvedStrokeWidth(3f);
        float radius = Math.min(box.width(), box.height()) * 0.5f - stroke * 0.5f - 1f;
        if (radius <= 0f) return;
        var p = c.theme().palette();
        if (c.isTrackVisible()) {
            canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, Brush.solid(p.borderSubtle()));
        }
        var ink = activeInk(c);
        if (c.isIndeterminate()) {
            if (!moving(c)) {
                CircularProgressComposition.drawArc(canvas, box, REST_ARC, ink, radius, stroke);
            }
            return;
        }
        float progress = c.value();
        if (progress <= 0f) return;
        if (progress >= 1f) {
            canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, ink);
            return;
        }
        double start = -Math.PI * 0.5;
        Path arc = ProgressRingWidget.buildArcPath(start, start + progress * Math.TAU, Math.max(4, (int) Math.ceil(64 * progress)));
        CircularProgressComposition.drawArc(canvas, box, arc, ink, radius, stroke);
    }

    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ProgressRingWidget c, Rect bounds, float scale, long nowNanos) {
        float stroke = c.resolvedStrokeWidth(3f);
        float radius = Math.min(bounds.width(), bounds.height()) * 0.5f - stroke * 0.5f - 1f;
        return sweep.buildLayers(moving(c), bounds, radius, stroke, activeInk(c), nowNanos);
    }
}
