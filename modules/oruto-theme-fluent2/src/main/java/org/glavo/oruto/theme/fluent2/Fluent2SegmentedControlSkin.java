package org.glavo.oruto.theme.fluent2;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;

/// Fluent 2 recessed `4dp` segmented tray with elevated active thumb and `Fluent2ElevationBorder`.
@NotNullByDefault
final class Fluent2SegmentedControlSkin<T> implements ControlSkin<SegmentedControlWidget<T>> {
    /// Cached option labels indexed by segment position.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();

    @Override
    public LayoutMetrics measure(SegmentedControlWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        float longest = 0f;
        for (var option : c.options()) {
            String title = option.iconOnly() ? "" : option.label();
            @Nullable var shaped = label(c, title, c.size(), 500);
            captions.add(shaped);
            longest = Math.max(longest, span(advance(c, shaped, title), option.icon(), null, 14f));
        }
        float available = c.isVerticalWriting() ? limits.maxHeight() : limits.maxWidth();
        float extent = c.isFullWidth() && Float.isFinite(available)
                ? available : (longest + 18f) * captions.size() + 4f;
        return measureBox(c, limits, extent, c.theme().height(c.size()));
    }

    private Rect cell(SegmentedControlWidget<T> c, Rect box, int i) {
        var inner = box.inset(2f, 2f);
        float w = length(c, inner) / c.options().size();
        return slot(c, inner, w * i, w, thickness(c, inner));
    }

    @Override
    public @Unmodifiable List<SubPart> subParts(SegmentedControlWidget<T> c, Rect box) {
        var parts = new ArrayList<SubPart>(c.options().size());
        for (int i = 0; i < c.options().size(); i++) {
            var item = c.options().get(i);
            parts.add(new SubPart(c.part(i), cell(c, box, i), !item.disabled(), true,
                    SemanticRole.RADIO, item.label(), null, null, null));
        }
        return List.copyOf(parts);
    }

    @Override
    public void paint(SegmentedControlWidget<T> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = c.theme();
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        var outer = rounded(box, 4f);
        canvas.fillRoundedRect(outer, Brush.solid(p.surfaceSubtle()));
        border(canvas, box, 4f, 1f, hc ? p.border() : p.borderSubtle());

        for (int i = 0; i < captions.size(); i++) {
            var item = c.options().get(i);
            var part = c.part(i);
            var cell = cell(c, box, i);
            if (cell.isEmpty()) continue;
            boolean selected = item.value().equals(c.selected());
            boolean disabled = c.isEffectivelyDisabled() || item.disabled();
            boolean pressed = !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED);
            boolean hovered = !disabled && c.hasPartPseudoState(part, PseudoState.HOVERED);
            var shape = rounded(cell, 3f);

            if (selected) {
                canvas.drawShadow(shape, theme.metrics().elevationSm());
                canvas.fillRoundedRect(shape, Brush.solid(p.surfaceElevated()));
                paintElevationBorder(canvas, shape, dark, pressed, false, hc);
                paintSelectionPillHorizontal(canvas, cell, disabled ? p.textDisabled() : p.accent());
            } else if (pressed) {
                canvas.fillRoundedRect(shape, Brush.solid(p.surfaceActive()));
            } else if (hovered) {
                canvas.fillRoundedRect(shape, Brush.solid(p.surfaceHover()));
            }
            var ink = disabled ? p.textDisabled() : selected ? p.textPrimary() : p.textSecondary();
            content(c, canvas, cell, captions.get(i), item.icon(), null, 14f, ink);
            focus(c, canvas, cell, 3f, part);
        }
    }
}
