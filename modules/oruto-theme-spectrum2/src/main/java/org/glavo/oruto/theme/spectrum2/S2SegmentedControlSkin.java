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
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.theme.ThemeAppearance;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;

/// Recessed tray with an elevated selected segment.
@NotNullByDefault
final class S2SegmentedControlSkin<T> implements ControlSkin<SegmentedControlWidget<T>> {
    /// Measured labels, including null slots for icon-only segments.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();

    /// Makes all segments as wide as the longest label unless filling a finite viewport.
    @Override public LayoutMetrics measure(SegmentedControlWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        float longest = 0;
        for (var option : c.options()) {
            String title = option.iconOnly() ? "" : option.label();
            @Nullable var shape = label(c, title, c.size(), 500);
            captions.add(shape);
            longest = Math.max(longest, span(advance(c, shape, title), option.icon(), null, 14));
        }
        float available = c.isVerticalWriting() ? limits.maxHeight() : limits.maxWidth();
        float extent = c.isFullWidth() && Float.isFinite(available) ? available : (longest + 18) * captions.size() + 4;
        return measureBox(c, limits, extent, c.theme().height(c.size()));
    }

    /// Computes a segment inside the tray's two-unit padding.
    private Rect cell(SegmentedControlWidget<T> c, Rect box, int i) {
        var inner = box.inset(2, 2);
        float width = length(c, inner) / c.options().size();
        return slot(c, inner, width * i, width, thickness(c, inner));
    }

    /// Projects the same cells used for painting as independent input targets.
    @Override public @Unmodifiable List<SubPart> subParts(SegmentedControlWidget<T> c, Rect box) {
        var parts = new ArrayList<SubPart>();
        for (int i = 0; i < c.options().size(); i++) {
            var item = c.options().get(i);
            parts.add(new SubPart(c.part(i), cell(c, box, i), !item.disabled(), true, SemanticRole.RADIO,
                    item.label(), null, null, null));
        }
        return List.copyOf(parts);
    }

    /// Distinguishes the current value from the focused or hovered segment.
    @Override public void paint(SegmentedControlWidget<T> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
        canvas.fillRoundedRect(rounded(box, 8), Brush.solid(p.surfaceSubtle()));
        if (contrast) border(canvas, box, 8, 1, p.border());
        for (int i = 0; i < captions.size(); i++) {
            var item = c.options().get(i);
            var part = c.part(i);
            var cell = cell(c, box, i);
            if (cell.isEmpty()) continue;
            boolean selected = item.value().equals(c.selected());
            boolean disabled = c.isEffectivelyDisabled() || item.disabled();
            var shape = rounded(cell, 6);
            if (selected) {
                canvas.drawShadow(shape, c.theme().metrics().elevationSm());
                canvas.fillRoundedRect(shape, Brush.solid(p.surface()));
                border(canvas, cell, 6, 1, contrast ? p.accent() : p.borderSubtle());
            } else if (!disabled && c.hasPartPseudoState(part, PseudoState.PRESSED)) {
                canvas.fillRoundedRect(shape, Brush.solid(p.surfaceActive()));
            } else if (!disabled && c.hasPartPseudoState(part, PseudoState.HOVERED)) {
                canvas.fillRoundedRect(shape, Brush.solid(p.surfaceHover()));
            }
            var ink = disabled ? p.textDisabled() : selected ? p.textPrimary() : p.textSecondary();
            content(c, canvas, cell, captions.get(i), item.icon(), null, 14, ink);
            focus(c, canvas, cell, cell, 6, part);
        }
    }
}
