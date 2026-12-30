package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.RadioGroupWidget;
import org.glavo.oruto.theme.ControlSize;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;

/// Radio options with a thick selected ring around a surface-colored center.
@NotNullByDefault
final class S2RadioGroupSkin<T> implements ControlSkin<RadioGroupWidget<T>> {
    /// Retained captions in option order.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();

    /// Aligns options in equal columns even when the labels run vertically.
    @Override public LayoutMetrics measure(RadioGroupWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        float longest = 0;
        for (var option : c.options()) {
            @Nullable var shape = label(c, option.label(), ControlSize.M, 400);
            captions.add(shape);
            longest = Math.max(longest, advance(c, shape, option.label()));
        }
        float height = Math.max(24, c.theme().height(ControlSize.M));
        int n = captions.size();
        return c.isVerticalWriting() ? measureBox(c, limits, longest + 36, height * n)
                : measureBox(c, limits, (longest + 36) * n, height);
    }

    /// Mirrors the column order for right-to-left text and vertical right-to-left lines.
    private Rect cell(RadioGroupWidget<T> c, Rect b, int i) {
        int count = c.options().size();
        boolean reverse = c.isRtlHorizontal() || c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        float width = b.width() / count;
        return new Rect(b.x() + (reverse ? count - 1 - i : i) * width, b.y(), width, b.height());
    }

    /// Includes disabled options in the accessibility tree.
    @Override public @Unmodifiable List<SubPart> subParts(RadioGroupWidget<T> c, Rect b) {
        var parts = new ArrayList<SubPart>();
        for (int i = 0; i < c.options().size(); i++) {
            var item = c.options().get(i);
            parts.add(new SubPart(c.part(i), cell(c, b, i), !item.disabled(), true, SemanticRole.RADIO,
                    item.label(), null, null, null));
        }
        return List.copyOf(parts);
    }

    /// Uses a five-unit selected ring and two-unit empty ring.
    @Override public void paint(RadioGroupWidget<T> c, Canvas canvas, Rect box, float scale) {
        var p = c.theme().palette();
        for (int i = 0; i < captions.size(); i++) {
            var cell = cell(c, box, i);
            if (cell.isEmpty()) continue;
            var part = c.part(i);
            var item = c.options().get(i);
            boolean checked = item.value().equals(c.selected());
            boolean disabled = item.disabled() || c.isEffectivelyDisabled();
            var ink = disabled ? p.textDisabled() : c.hasPartPseudoState(part, PseudoState.PRESSED) ? p.accentActive()
                    : c.hasPartPseudoState(part, PseudoState.HOVERED) ? p.accentHover()
                    : checked ? p.accent() : p.borderStrong();
            var dot = slot(c, cell, 4, 16, 16);
            @Nullable var caption = captions.get(i);
            canvas.withClip(cell, clip -> {
                clip.fillCircle(dot.centerX(), dot.centerY(), 8, Brush.solid(ink));
                clip.fillCircle(dot.centerX(), dot.centerY(), checked ? 3 : 6, Brush.solid(p.surface()));
                text(c, clip, cell, 28, caption, disabled ? p.textDisabled() : p.textPrimary());
            });
            focus(c, canvas, cell, dot, 8, part);
        }
    }
}
