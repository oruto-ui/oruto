package org.glavo.oruto.theme.fluent2;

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
import org.glavo.oruto.widgets.TagWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;
import static org.glavo.oruto.widgets.SkinDrawing.tone;

/// Fluent 2 `4dp` hairline-bordered tag chip with hover tint and independent remove button.
@NotNullByDefault
final class Fluent2TagSkin implements ControlSkin<TagWidget> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public LayoutMetrics measure(TagWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), c.size(), 400);
        float w = advance(c, caption, c.label()) + (c.icon() == null ? 0f : 20f) + (c.isRemovable() ? 32f : 16f);
        return measureBox(c, limits, w, c.theme().height(c.size()));
    }

    private Rect closeRect(TagWidget c, Rect b) {
        float w = Math.min(length(c, b), 24f);
        return slot(c, b, length(c, b) - w, w, thickness(c, b));
    }

    @Override
    public @Unmodifiable List<SubPart> subParts(TagWidget c, Rect b) {
        return c.isRemovable()
                ? List.of(new SubPart(c.removePart(), closeRect(c, b), true, false,
                        SemanticRole.BUTTON, "Remove " + c.label(), null, null, null))
                : List.of();
    }

    @Override
    public void paint(TagWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = c.theme();
        var p = theme.palette();
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = c.isEffectivelyDisabled();
        boolean selected = !disabled && c.isSelected();
        boolean hovered = !disabled && c.isSelectable() && c.hasPseudoState(PseudoState.HOVERED);
        boolean pressed = !disabled && c.isSelectable() && c.hasPseudoState(PseudoState.PRESSED);

        var ink = disabled ? p.textDisabled() : selected ? p.textPrimary() : tone(c.tone(), p);
        var fill = disabled ? p.surfaceSubtle()
                : selected ? p.selectionFill()
                : pressed ? p.surfaceActive()
                : hovered ? p.surfaceHover()
                : p.surface();
        float r = theme.metrics().radiusSm();
        canvas.fillRoundedRect(rounded(box, r), Brush.solid(fill));
        border(canvas, box, r, 1f, disabled ? p.borderSubtle() : selected ? p.accent() : hc ? p.border() : p.borderSubtle());

        var body = slot(c, box, 0f, Math.max(0f, length(c, box) - (c.isRemovable() ? 24f : 0f)), thickness(c, box));
        canvas.withClip(body, clip -> {
            if (c.icon() != null) {
                paintIcon(clip, c.icon(), slot(c, body, 8f, 14f, 14f), ink);
            }
            text(c, clip, body, c.icon() == null ? 8f : 26f, caption, ink);
        });
        if (c.isRemovable()) {
            var area = closeRect(c, box);
            var icon = new Rect(area.centerX() - 6f, area.centerY() - 6f, 12f, 12f);
            if (!disabled && c.hasPartPseudoState(c.removePart(), PseudoState.HOVERED)) {
                canvas.fillRoundedRect(rounded(area.inset(2f, 2f), 4f), Brush.solid(p.surfaceActive()));
            }
            paintIcon(canvas, StandardIcon.CLOSE, icon, ink);
            focus(c, canvas, area, 4f, c.removePart());
        }
        focus(c, canvas, box, r, null);
    }
}
