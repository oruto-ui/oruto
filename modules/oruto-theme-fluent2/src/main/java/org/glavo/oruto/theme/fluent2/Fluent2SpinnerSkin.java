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
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.widgets.WholeControlRotationSkin;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.widgets.SkinDrawing.measureBox;

/// Windows 11 `ProgressRing` skin with crisp variable-sweep Accent arc offloaded via {@link WholeControlRotationSkin}.
@NotNullByDefault
final class Fluent2SpinnerSkin implements ControlSkin<SpinnerWidget>, WholeControlRotationSkin {
    /// Stationary reduced-motion fallback arc (`240deg`).
    private static final Path REST_ARC = ProgressRingWidget.buildArcPath(0, Math.PI * 4.0 / 3.0, 36);
    /// Subtle full circular background track.
    private static final Path FULL_TRACK = ProgressRingWidget.buildArcPath(0, Math.TAU, 48);
    /// Reusable Fluent 2 compositor fan-out sweep.
    private final CircularProgressComposition sweep = CircularProgressComposition.fluent2();

    @Override
    public LayoutMetrics measure(SpinnerWidget c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 32f, 32f);
    }

    private static boolean moving(SpinnerWidget c) {
        return !c.isEffectivelyDisabled()
                && c.animationsEnabled()
                && c.theme().motion() != ThemeMotion.REDUCED;
    }

    @Override
    public void paint(SpinnerWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        float radius = Math.min(box.width(), box.height()) * 0.5f - 2f;
        if (radius <= 0f) return;
        var p = c.theme().palette();
        CircularProgressComposition.drawArc(canvas, box, FULL_TRACK, Brush.solid(p.borderSubtle()), radius, 3f);
        if (!moving(c)) {
            CircularProgressComposition.drawArc(canvas, box, REST_ARC,
                    Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : p.accent()), radius, 3f);
        }
    }

    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            SpinnerWidget c, Rect bounds, float scale, long nowNanos) {
        float radius = Math.min(bounds.width(), bounds.height()) * 0.5f - 2f;
        return sweep.buildLayers(moving(c), bounds, radius, 3f, Brush.solid(c.theme().palette().accent()), nowNanos);
    }
}
