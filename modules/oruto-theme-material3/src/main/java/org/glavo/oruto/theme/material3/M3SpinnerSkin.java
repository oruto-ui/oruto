package org.glavo.oruto.theme.material3;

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

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.tokens;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;

/// Material Design 3 circular progress indicator offloaded via `WholeControlRotationSkin`.
@NotNullByDefault
final class M3SpinnerSkin implements ControlSkin<SpinnerWidget>, WholeControlRotationSkin {
    /// Stationary reduced-motion active arc (`270deg`).
    private static final Path REST = ProgressRingWidget.buildArcPath(0, Math.PI * 1.5, 48);
    /// Stationary reduced-motion track arc spanning the remainder with `4dp` gaps at radius `18dp`.
    private static final Path REST_TRACK = ProgressRingWidget.buildArcPath(Math.PI * 1.5 + 8.0 / 18.0, Math.TAU - 8.0 / 18.0, 16);
    /// Full circular track path used behind the animated indeterminate sweep.
    private static final Path FULL_TRACK = ProgressRingWidget.buildArcPath(0, Math.TAU, 48);
    /// Reusable Material 3 compositor fan-out sweep.
    private final CircularProgressComposition sweep = CircularProgressComposition.material3();

    /// Uses the canonical `40x40dp` MD3 circular progress indicator size.
    @Override
    public LayoutMetrics measure(SpinnerWidget c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 40f, 40f);
    }

    /// Paints a `4dp` round-capped active arc and subtle `secondaryContainer` track.
    @Override
    public void paint(SpinnerWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        float radius = Math.min(box.width(), box.height()) / 2f - 2f;
        if (radius <= 0f) return;
        var colors = tokens(c).colors();
        var trackColor = c.isEffectivelyDisabled()
                ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : colors.secondaryContainer();
        if (!moving(c)) {
            CircularProgressComposition.drawArc(canvas, box, REST_TRACK, Brush.solid(trackColor), radius, 4f);
            CircularProgressComposition.drawArc(canvas, box, REST, Brush.solid(c.isEffectivelyDisabled()
                    ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.primary()), radius, 4f);
        } else {
            CircularProgressComposition.drawArc(canvas, box, FULL_TRACK, Brush.solid(trackColor), radius, 4f);
        }
    }

    /// Matches the widget's rotation policy including `ThemeMotion.REDUCED`.
    private boolean moving(SpinnerWidget c) {
        return !c.isEffectivelyDisabled()
                && c.animationsEnabled()
                && c.theme().motion() != ThemeMotion.REDUCED
                && tokens(c).motion() != Material3MotionScheme.REDUCED;
    }

    /// Fans sections out from a common tail and gathers them at the head while the parent rotates.
    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            SpinnerWidget c, Rect bounds, float scale, long nowNanos) {
        float radius = Math.min(bounds.width(), bounds.height()) / 2f - 2f;
        return sweep.buildLayers(moving(c), bounds, radius, 4f, Brush.solid(tokens(c).colors().primary()), nowNanos);
    }
}
