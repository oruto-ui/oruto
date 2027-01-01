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
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.RadioGroupSkinLayout;
import org.glavo.oruto.widgets.RadioGroupWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;

/// Windows 11 Fluent 2 concentric radio group (resting outlined ring -> Accent disc + scaling inner dot).
@NotNullByDefault
final class Fluent2RadioGroupSkin<T> implements ControlSkin<RadioGroupWidget<T>> {
    /// Captions retained for the current layout.
    private final RadioGroupSkinLayout layout = new RadioGroupSkinLayout();

    /// Reserves space for the indicator and the longest caption.
    @Override public LayoutMetrics measure(RadioGroupWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        return layout.measure(c, limits, 38f, Math.max(24f, c.theme().height(ControlSize.M)),
                text -> label(c, text, ControlSize.M, 400));
    }

    /// Exposes the same option cells used during painting.
    @Override public @Unmodifiable List<SubPart> subParts(RadioGroupWidget<T> c, Rect box) {
        return RadioGroupSkinLayout.subParts(c, box);
    }

    /// Paints each option in its measured cell.
    @Override
    public void paint(RadioGroupWidget<T> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        for (int i = 0; i < c.options().size(); i++) {
            var cell = RadioGroupSkinLayout.cell(c, box, i);
            if (cell.isEmpty()) continue;
            var part = c.part(i);
            var item = c.options().get(i);
            boolean checked = item.value().equals(c.selected());
            boolean disabled = item.disabled() || c.isEffectivelyDisabled();
            boolean hovered = !disabled && c.hasPartPseudoState(part, PseudoState.HOVERED);
            boolean pressed = !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED);

            var dotBounds = slot(c, cell, 2f, 20f, 20f);
            float cx = dotBounds.centerX();
            float cy = dotBounds.centerY();
            @Nullable var caption = layout.caption(i);

            canvas.withClip(cell, clip -> {
                if (checked) {
                    Color outer = disabled ? p.textDisabled()
                            : pressed ? p.accentActive() : hovered ? p.accentHover() : p.accent();
                    clip.fillCircle(cx, cy, 10f, Brush.solid(outer));
                    float innerRadius = pressed ? 3.5f : hovered ? 5f : 4f;
                    clip.fillCircle(cx, cy, innerRadius, Brush.solid(disabled ? p.surface() : p.onAccent()));
                } else {
                    Color ringFill = disabled ? p.surfaceSubtle()
                            : pressed ? p.surfaceActive() : hovered ? p.surfaceHover() : p.surface();
                    Color ringBorder = disabled ? p.borderSubtle() : hovered ? p.textPrimary() : p.borderStrong();
                    clip.fillCircle(cx, cy, 10f, Brush.solid(ringFill));
                    clip.strokeCircle(cx, cy, 9.5f, 1f, Brush.solid(ringBorder));
                }
                text(c, clip, cell, 28f, caption, disabled ? p.textDisabled() : p.textPrimary());
            });
            focus(c, canvas, dotBounds, 10f, part);
        }
    }
}
