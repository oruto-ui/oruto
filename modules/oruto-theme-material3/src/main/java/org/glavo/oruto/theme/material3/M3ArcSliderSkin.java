package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.widgets.ArcSliderWidget;
import org.glavo.oruto.widgets.ScaleWidget;
import org.glavo.oruto.widgets.SkinDrawing;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.outerFocusRing;
import static org.glavo.oruto.theme.material3.M3Drawing.tokens;

/// Material Design 3 polar arc slider and rotary knob skin featuring gapped arc tracks,
/// stop indicator dots, tonal dial faces, and Expressive thumb feedback.
@NotNullByDefault
final class M3ArcSliderSkin extends M3InteractiveSkin<ArcSliderWidget> {
    /// Default Material 3 arc track stroke thickness in logical dp.
    private static final float DEFAULT_TRACK = 8f;
    /// Gap in logical dp inserted on each side of the active thumb handle.
    private static final float HANDLE_GAP = 6f;

    @Override
    public LayoutMetrics measure(ArcSliderWidget c, LayoutContext cx, BoxConstraints limits) {
        return c.measureWithContent(cx, limits, c.isKnob() ? 76f : 120f, DEFAULT_TRACK);
    }

    @Override
    public @Unmodifiable List<SubPart> subParts(ArcSliderWidget c, Rect box) {
        return c.ringSubParts(box, DEFAULT_TRACK);
    }

    @Override
    public void paint(ArcSliderWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean pressed = !disabled && (c.hasPseudoState(PseudoState.PRESSED) || c.isDragging());
        boolean focusVisible = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        boolean edited = !disabled && c.hasPseudoState(PseudoState.EDITED);
        boolean useMotion = !disabled && c.animationsEnabled()
                && c.theme().motion() != ThemeMotion.REDUCED
                && tokens.motion() != Material3MotionScheme.REDUCED;

        float cx = box.centerX();
        float cy = box.centerY();
        float trackW = c.resolvedTrackWidth(c.isKnob() ? 6f : DEFAULT_TRACK);
        float radius = c.resolvedRadius(box, trackW);
        double startRad = Math.toRadians(c.startDegrees());
        double sweepRad = Math.toRadians(c.sweepDegrees());
        double absSweep = Math.abs(sweepRad);
        double sign = Math.signum(sweepRad);
        double t = c.fraction();
        boolean centered = c.isCentered();
        double t0 = centered ? c.originFraction() : 0.0;

        Color activeColor = c.partInk(ArcSliderWidget.INDICATOR,
                disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.primary());
        Color inactiveColor = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : colors.secondaryContainer();
        Color activeDot = disabled ? withAlpha(colors.inverseOnSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onPrimary();
        Color inactiveDot = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onSecondaryContainer();

        float targetThumbR = (pressed || focusVisible || edited) ? Math.max(8f, trackW * 0.9f + 1f) : Math.max(6f, trackW * 0.7f);
        float thumbR = useMotion
                ? feedback.spring("thumb").animateTo(c, targetThumbR, tokens.motion().fastSpatial())
                : targetThumbR;

        double gapAngle = Math.min(absSweep * 0.25, (thumbR * 0.5 + HANDLE_GAP) / Math.max(8f, radius));
        double gapFrac = absSweep > 1e-6 ? gapAngle / absSweep : 0.0;

        // Paint inactive track segments with angular gaps around the handle position.
        if (!c.sections().isEmpty()) {
            Path baseArc = ScaleWidget.buildArcPath(cx, cy, radius, startRad, sweepRad);
            canvas.strokePath(baseArc, Stroke.width(trackW).capRound(), c.partBrush(ArcSliderWidget.TRACK, inactiveColor));
            c.paintSections(canvas, cx, cy, radius, trackW);
        } else {
            paintGappedArc(canvas, cx, cy, radius, startRad, sweepRad, 0.0, t - gapFrac,
                    trackW, centered ? inactiveColor : activeColor);
            paintGappedArc(canvas, cx, cy, radius, startRad, sweepRad, t + gapFrac, 1.0,
                    trackW, inactiveColor);
        }

        // Active value segment (bidirectional from origin when centered).
        double lo = Math.min(t0, t);
        double hi = Math.max(t0, t);
        if (centered) {
            if (t >= t0) {
                paintGappedArc(canvas, cx, cy, radius, startRad, sweepRad, t0, Math.min(hi, t - gapFrac),
                        trackW, activeColor);
            } else {
                paintGappedArc(canvas, cx, cy, radius, startRad, sweepRad, Math.max(lo, t + gapFrac), t0,
                        trackW, activeColor);
            }
        } else if (!c.sections().isEmpty()) {
            paintGappedArc(canvas, cx, cy, radius, startRad, sweepRad, 0.0, Math.max(0.0, t - gapFrac),
                    trackW, activeColor);
        }

        // End stop indicator dot when outside the handle gap.
        double endFrac = 1.0;
        if (Math.abs(endFrac - t) > gapFrac) {
            double endTheta = startRad + sweepRad * endFrac;
            canvas.fillCircle(cx + (float) Math.cos(endTheta) * radius,
                    cy + (float) Math.sin(endTheta) * radius,
                    2f, Brush.solid(t >= 1.0 ? activeDot : inactiveDot));
        }

        double theta = startRad + sweepRad * t;
        float cos = (float) Math.cos(theta);
        float sin = (float) Math.sin(theta);

        if (c.isKnob()) {
            float dialR = Math.max(8f, radius - trackW - 4f);
            canvas.fillCircle(cx, cy, dialR, Brush.solid(
                    disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                            : colors.surfaceContainerHigh()));
            canvas.strokeCircle(cx, cy, dialR, 1f, Brush.solid(colors.outlineVariant()));
            float n0 = dialR * 0.32f;
            float n1 = dialR * 0.84f;
            float notchWidth = (pressed || focusVisible || edited) ? 3f : 4f;
            Path notch = ScaleWidget.linePath(cx + cos * n0, cy + sin * n0, cx + cos * n1, cy + sin * n1);
            canvas.strokePath(notch, Stroke.width(notchWidth).capRound(), Brush.solid(activeColor));
            outerFocusRing(c, canvas, box,
                    new Rect(cx - dialR, cy - dialR, dialR * 2f, dialR * 2f), dialR, null, tokens);
        } else {
            // Radial Expressive pill thumb handle perpendicular to the arc.
            float halfLen = Math.max(9f, trackW + 4f);
            float handleW = (pressed || focusVisible || edited) ? 2.5f : 4f;
            Path pill = ScaleWidget.linePath(
                    cx + cos * (radius - halfLen), cy + sin * (radius - halfLen),
                    cx + cos * (radius + halfLen), cy + sin * (radius + halfLen));
            canvas.strokePath(pill, Stroke.width(handleW).capRound(), Brush.solid(activeColor));
            float tx = cx + cos * radius;
            float ty = cy + sin * radius;
            outerFocusRing(c, canvas, box,
                    new Rect(tx - halfLen, ty - halfLen, halfLen * 2f, halfLen * 2f), halfLen, null, tokens);
        }

        if (c.showsValueLabel() && !c.hasCenterContent()) {
            @Nullable TextLayoutResult shaped = c.valueLabelLayout(tokens.typography().labelLarge().fontSize());
            if (shaped != null) {
                Color labelColor = c.partInk(ArcSliderWidget.VALUE_LABEL,
                        disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.onSurface());
                SkinDrawing.centered(canvas, box, shaped, labelColor);
            }
        }
    }

    /// Strokes a normalized arc sub-range when its span is strictly positive.
    private static void paintGappedArc(Canvas canvas, float cx, float cy, float radius,
                                       double startRad, double sweepRad, double f0, double f1,
                                       float width, Color color) {
        double lo = Math.max(0.0, f0);
        double hi = Math.min(1.0, f1);
        if (hi <= lo + 1e-4) return;
        Path arc = ScaleWidget.buildArcPath(cx, cy, radius, startRad + sweepRad * lo, sweepRad * (hi - lo));
        canvas.strokePath(arc, Stroke.width(width).capRound(), Brush.solid(color));
    }
}
