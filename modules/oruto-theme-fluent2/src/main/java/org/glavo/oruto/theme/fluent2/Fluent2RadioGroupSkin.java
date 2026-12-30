package org.glavo.oruto.theme.fluent2;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.RadioGroupWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;

/// Windows 11 Fluent 2 concentric radio group (resting outlined ring -> Accent disc + scaling inner dot).
@NotNullByDefault
final class Fluent2RadioGroupSkin<T> implements ControlSkin<RadioGroupWidget<T>> {
    /// Cached option captions in logical order.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();

    @Override
    public LayoutMetrics measure(RadioGroupWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        float longest = 0f;
        for (var option : c.options()) {
            @Nullable var shaped = label(c, option.label(), ControlSize.M, 400);
            captions.add(shaped);
            longest = Math.max(longest, advance(c, shaped, option.label()));
        }
        float height = Math.max(24f, c.theme().height(ControlSize.M));
        int count = captions.size();
        return c.isVerticalWriting()
                ? measureBox(c, limits, longest + 38f, height * count)
                : measureBox(c, limits, (longest + 38f) * count, height);
    }

    private Rect cell(RadioGroupWidget<T> c, Rect b, int i) {
        int count = c.options().size();
        boolean reverse = c.isRtlHorizontal()
                || c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        if (c.isVerticalWriting()) {
            float h = b.height() / count;
            return new Rect(b.x(), b.y() + i * h, b.width(), h);
        }
        float w = b.width() / count;
        return new Rect(b.x() + (reverse ? count - 1 - i : i) * w, b.y(), w, b.height());
    }

    @Override
    public @Unmodifiable List<SubPart> subParts(RadioGroupWidget<T> c, Rect b) {
        var parts = new ArrayList<SubPart>(c.options().size());
        for (int i = 0; i < c.options().size(); i++) {
            var item = c.options().get(i);
            parts.add(new SubPart(c.part(i), cell(c, b, i), !item.disabled(), true,
                    SemanticRole.RADIO, item.label(), null, null, null));
        }
        return List.copyOf(parts);
    }

    @Override
    public void paint(RadioGroupWidget<T> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        for (int i = 0; i < captions.size(); i++) {
            var cell = cell(c, box, i);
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
            @Nullable var caption = captions.get(i);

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
