package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.IndependentCompositionSkin;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeAppearance;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.widgets.ProgressBarWidget.*;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Slim pill track with a moving indeterminate segment.
@NotNullByDefault
final class S2ProgressBarSkin implements ControlSkin<ProgressBarWidget>, IndependentCompositionSkin {
    /// Leaves block-axis padding for adjacent controls.
    @Override public LayoutMetrics measure(ProgressBarWidget c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 160, c.theme().height(ControlSize.M) / 2);
    }

    /// Moves the segment smoothly between the inline edges.
    @Override public void paint(ProgressBarWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        float width = length(c, box);
        float height = Math.min(6, thickness(c, box));
        var track = slot(c, box, 0, width, height);
        float span = width * (c.isIndeterminate() ? .34f : c.value());
        float start = c.isIndeterminate() ? (width - span) * (float) (.5 - .5 * Math.cos(Math.TAU * c.phase())) : 0;
        var shape = c.partShape(TRACK, rounded(track, 3));
        canvas.fillRoundedRect(shape, c.partBrush(TRACK, p.surfaceActive()));
        if (span > 0 && (!c.isIndeterminate() || !c.usesIndependentIndicator())) {
            var bar = c.partShape(INDICATOR, rounded(slot(c, track, start, span, height), 3));
            canvas.withClip(shape, clip -> clip.fillRoundedRect(bar,
                    c.partBrush(INDICATOR, c.isEffectivelyDisabled() ? p.textDisabled() : p.accent())));
        }
        c.paintPartBorder(TRACK, canvas, shape, c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST ? 1 : 0, p.border());
    }

    /// Lifts the indeterminate indicator segment onto a track-clipped compositor layer.
    @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ProgressBarWidget c, Rect bounds, float scale, long nowNanos) {
        if (bounds.isEmpty() || !c.isIndeterminate() || !c.usesIndependentIndicator()) return List.of();
        var p = c.theme().palette();
        var local = new Rect(0, 0, bounds.width(), bounds.height());
        float width = length(c, local);
        float height = Math.min(6, thickness(c, local));
        var track = slot(c, local, 0, width, height);
        float span = width * .34f;
        if (span <= 0) return List.of();
        var shape = c.partShape(TRACK, rounded(track, 3));
        var startRect = slot(c, track, 0, span, height);
        var endRect = slot(c, track, width - span, span, height);
        var bar = c.partShape(INDICATOR, rounded(startRect, 3));
        var fillBrush = c.partBrush(INDICATOR, c.isEffectivelyDisabled() ? p.textDisabled() : p.accent());
        var r = shape.normalizedRadii();
        float clipRadius = Math.min(Math.min(r.topLeft(), r.topRight()), Math.min(r.bottomRight(), r.bottomLeft()));
        var trackInParent = new Rect(bounds.x() + shape.bounds().x(), bounds.y() + shape.bounds().y(),
                shape.bounds().width(), shape.bounds().height());
        return List.of(new CompositionSubLayer(1,
                canvas -> canvas.fillRoundedRect(bar, fillBrush),
                c.indeterminateBinding(trackInParent, clipRadius,
                        endRect.x() - startRect.x(), endRect.y() - startRect.y(), nowNanos)));
    }
}
