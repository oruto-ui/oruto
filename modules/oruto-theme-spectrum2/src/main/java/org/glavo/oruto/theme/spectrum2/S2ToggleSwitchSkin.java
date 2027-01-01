package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.IndependentCompositionSkin;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.theme.ControlSize;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;
import static org.glavo.oruto.widgets.ToggleSwitchWidget.*;

/// Binary switch with a bordered off state and an animated round thumb.
@NotNullByDefault
final class S2ToggleSwitchSkin implements ControlSkin<ToggleSwitchWidget>, IndependentCompositionSkin, ToggleSwitchWidget.TrackGeometry {
    /// Label retained until the next measure.
    private @Nullable TextLayoutResult caption;

    /// Exact thumb travel between unchecked and checked positions.
    @Override public float thumbTravel(ToggleSwitchWidget control) { return 16f; }

    /// Reserves the entire track and focus halo before the caption.
    @Override public LayoutMetrics measure(ToggleSwitchWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), ControlSize.M, 400);
        return measureBox(c, limits, c.label().isEmpty() ? 42 : 46 + advance(c, caption, c.label()),
                Math.max(26, c.theme().height(ControlSize.M)));
    }

    /// Moves the thumb along the logical inline axis.
    @Override public void paint(ToggleSwitchWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        boolean disabled = c.isEffectivelyDisabled();
        boolean on = c.visualChecked();
        var off = disabled ? p.textDisabled() : c.hasPseudoState(PseudoState.HOVERED) ? p.textPrimary() : p.borderStrong();
        var track = slot(c, box, 4, 34, 18);
        var shape = c.partShape(TRACK, rounded(track, 9));
        canvas.fillRoundedRect(shape, c.partBrush(TRACK, on ? accent(c) : p.surfaceSubtle()));
        c.paintPartBorder(TRACK, canvas, shape, on ? 0 : 2, off);
        if (!c.usesIndependentComposition()) {
            float position = c.thumbPosition();
            float radius = 6 + position;
            var thumb = slot(c, track, 9 - radius + position * 16, 2 * radius, 2 * radius);
            c.paintPartCircle(THUMB, canvas, thumb,
                    on ? disabled ? p.surface() : p.onAccent() : off, 0, p.border(), null);
        }
        var labelInk = c.partInk(LABEL, disabled ? p.textDisabled() : p.textPrimary());
        canvas.withClip(box, clip -> text(c, clip, box, 46, caption, labelInk));
        focus(c, canvas, box, track, 9, null);
    }

    /// Lifts the sliding, growing thumb onto an independent compositor transform layer.
    @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ToggleSwitchWidget c, Rect bounds, float scale, long nowNanos) {
        if (bounds.isEmpty() || !c.usesIndependentComposition()) return List.of();
        var p = c.theme().palette();
        boolean disabled = c.isEffectivelyDisabled();
        var off = disabled ? p.textDisabled() : c.hasPseudoState(PseudoState.HOVERED) ? p.textPrimary() : p.borderStrong();
        var local = new Rect(0, 0, bounds.width(), bounds.height());
        var track = slot(c, local, 4, 34, 18);
        var startThumb = slot(c, track, 2, 14, 14);
        var endThumb = slot(c, track, 18, 14, 14);
        float pivotX = bounds.x() + startThumb.centerX();
        float pivotY = bounds.y() + startThumb.centerY();
        var fill = c.visualChecked() ? (disabled ? p.surface() : p.onAccent()) : off;
        var border = p.border();
        return List.of(new CompositionSubLayer(1,
                canvas -> c.paintPartCircle(THUMB, canvas, startThumb, fill, 0, border, null),
                c.thumbCompositionBinding(endThumb.x() - startThumb.x(), endThumb.y() - startThumb.y(),
                        6f / 7f, 1f, pivotX, pivotY, nowNanos)));
    }
}
