package org.glavo.oruto.theme.fluent2;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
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
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.ArcSliderWidget;
import org.glavo.oruto.widgets.ScaleWidget;
import org.glavo.oruto.widgets.SkinDrawing;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.focus;
import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.paintElevationBorder;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Fluent 2 polar arc slider and rotary knob skin featuring rounded tracks,
/// elevation-bordered dial faces, and concentric scaling thumbs (`5 -> 6 -> 4dp`).
@NotNullByDefault
final class Fluent2ArcSliderSkin implements ControlSkin<ArcSliderWidget> {
    /// Default Fluent 2 arc track stroke thickness in logical dp.
    private static final float DEFAULT_TRACK = 4f;

    @Override
    public LayoutMetrics measure(ArcSliderWidget c, LayoutContext cx, BoxConstraints limits) {
        return c.measureWithContent(cx, limits, c.isKnob() ? 72f : 112f, DEFAULT_TRACK);
    }

    @Override
    public @Unmodifiable List<SubPart> subParts(ArcSliderWidget c, Rect box) {
        return c.ringSubParts(box, DEFAULT_TRACK);
    }

    @Override
    public void paint(ArcSliderWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = c.theme();
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = c.isEffectivelyDisabled();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean pressed = !disabled && (c.hasPseudoState(PseudoState.PRESSED) || c.isDragging());

        float cx = box.centerX();
        float cy = box.centerY();
        float trackW = c.resolvedTrackWidth(DEFAULT_TRACK);
        float radius = c.resolvedRadius(box, trackW);
        double startRad = Math.toRadians(c.startDegrees());
        double sweepRad = Math.toRadians(c.sweepDegrees());
        double t = c.fraction();
        double t0 = c.isCentered() ? c.originFraction() : 0.0;
        double lo = Math.min(t0, t);
        double hi = Math.max(t0, t);
        Color accentColor = c.partInk(ArcSliderWidget.INDICATOR, disabled ? p.textDisabled() : p.accent());

        // Inactive rounded track arc.
        Path baseArc = ScaleWidget.buildArcPath(cx, cy, radius, startRad, sweepRad);
        canvas.strokePath(baseArc, Stroke.width(trackW).capRound(), c.partBrush(ArcSliderWidget.TRACK, p.border()));

        // Optional colored alert sections.
        c.paintSections(canvas, cx, cy, radius, trackW);

        // Active fill arc.
        if (hi > lo) {
            Path activeArc = ScaleWidget.buildArcPath(cx, cy, radius,
                    startRad + sweepRad * lo, sweepRad * (hi - lo));
            canvas.strokePath(activeArc, Stroke.width(trackW).capRound(), Brush.solid(accentColor));
        }

        double theta = startRad + sweepRad * t;
        float cos = (float) Math.cos(theta);
        float sin = (float) Math.sin(theta);

        if (c.isKnob()) {
            float dialR = Math.max(8f, radius - trackW - 4f);
            var dialRect = new Rect(cx - dialR, cy - dialR, dialR * 2f, dialR * 2f);
            var dialShape = rounded(dialRect, dialR);
            canvas.fillCircle(cx, cy, dialR, Brush.solid(disabled ? p.surfaceSubtle() : p.surfaceElevated()));
            paintElevationBorder(canvas, dialShape, dark, pressed, false, hc);
            float n0 = dialR * 0.35f;
            float n1 = dialR * 0.85f;
            Path notch = ScaleWidget.linePath(cx + cos * n0, cy + sin * n0, cx + cos * n1, cy + sin * n1);
            canvas.strokePath(notch, Stroke.width(pressed ? 2f : 2.5f).capRound(), Brush.solid(accentColor));
            focus(c, canvas, dialRect, dialR, null);
        } else {
            float tx = cx + cos * radius;
            float ty = cy + sin * radius;
            var thumbRect = new Rect(tx - 9f, ty - 9f, 18f, 18f);
            var thumbShape = rounded(thumbRect, 9f);
            canvas.fillCircle(tx, ty, 9f, Brush.solid(p.surfaceElevated()));
            paintElevationBorder(canvas, thumbShape, dark, pressed, false, hc);
            float innerRadius = pressed ? 4f : hovered ? 6f : 5f;
            canvas.fillCircle(tx, ty, innerRadius, Brush.solid(accentColor));
            focus(c, canvas, thumbRect, 9f, null);
        }

        if (c.showsValueLabel() && !c.hasCenterContent()) {
            @Nullable TextLayoutResult shaped = c.valueLabelLayout(theme.fontSize(ControlSize.S));
            if (shaped != null) {
                Color labelColor = c.partInk(ArcSliderWidget.VALUE_LABEL, disabled ? p.textDisabled() : p.textPrimary());
                SkinDrawing.centered(canvas, box, shaped, labelColor);
            }
        }
    }
}
