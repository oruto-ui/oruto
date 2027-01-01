package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.RadioGroupSkinLayout;
import org.glavo.oruto.widgets.RadioGroupWidget;
import org.glavo.oruto.theme.ControlSize;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;

/// Radio options with a thick selected ring around a surface-colored center.
@NotNullByDefault
final class S2RadioGroupSkin<T> implements ControlSkin<RadioGroupWidget<T>> {
    /// Captions retained for the current layout.
    private final RadioGroupSkinLayout layout = new RadioGroupSkinLayout();

    /// Reserves space for the indicator and the longest caption.
    @Override public LayoutMetrics measure(RadioGroupWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        return layout.measure(c, limits, 36f, Math.max(24f, c.theme().height(ControlSize.M)),
                text -> label(c, text, ControlSize.M, 400));
    }

    /// Exposes the same option cells used during painting.
    @Override public @Unmodifiable List<SubPart> subParts(RadioGroupWidget<T> c, Rect box) {
        return RadioGroupSkinLayout.subParts(c, box);
    }

    /// Uses a five-unit selected ring and two-unit empty ring.
    @Override public void paint(RadioGroupWidget<T> c, Canvas canvas, Rect box, float scale) {
        var p = c.theme().palette();
        for (int i = 0; i < c.options().size(); i++) {
            var cell = RadioGroupSkinLayout.cell(c, box, i);
            if (cell.isEmpty()) continue;
            var part = c.part(i);
            var item = c.options().get(i);
            boolean checked = item.value().equals(c.selected());
            boolean disabled = item.disabled() || c.isEffectivelyDisabled();
            var ink = disabled ? p.textDisabled() : c.hasPartPseudoState(part, PseudoState.PRESSED) ? p.accentActive()
                    : c.hasPartPseudoState(part, PseudoState.HOVERED) ? p.accentHover()
                    : checked ? p.accent() : p.borderStrong();
            var dot = slot(c, cell, 4, 16, 16);
            @Nullable var caption = layout.caption(i);
            canvas.withClip(cell, clip -> {
                clip.fillCircle(dot.centerX(), dot.centerY(), 8, Brush.solid(ink));
                clip.fillCircle(dot.centerX(), dot.centerY(), checked ? 3 : 6, Brush.solid(p.surface()));
                text(c, clip, cell, 28, caption, disabled ? p.textDisabled() : p.textPrimary());
            });
            focus(c, canvas, cell, dot, 8, part);
        }
    }
}
