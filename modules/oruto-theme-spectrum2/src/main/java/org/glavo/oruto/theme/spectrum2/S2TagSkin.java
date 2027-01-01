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
import org.glavo.oruto.widgets.TagWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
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

/// Selectable tag with an independent round removal affordance.
@NotNullByDefault
final class S2TagSkin implements ControlSkin<TagWidget> {
    /// Label for the current control size.
    private @Nullable TextLayoutResult caption;

    /// Reserves the trailing target separately from the label.
    @Override public LayoutMetrics measure(TagWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), c.size(), 400);
        float width = advance(c, caption, c.label()) + (c.icon() == null ? 0 : 20) + (c.isRemovable() ? 36 : 16);
        return measureBox(c, limits, width, c.theme().height(c.size()));
    }

    /// Returns the trailing part in both physical orientations.
    private Rect close(TagWidget c, Rect b) {
        float width = Math.min(length(c, b), 24);
        return slot(c, b, length(c, b) - width, width, thickness(c, b));
    }

    /// Projects a keyboard-accessible remove button when present.
    @Override public @Unmodifiable List<SubPart> subParts(TagWidget c, Rect b) {
        return c.isRemovable() ? List.of(new SubPart(c.removePart(), close(c, b), true, false,
                SemanticRole.BUTTON, "Remove " + c.label(), null, null, null)) : List.of();
    }

    /// Highlights selection and removal independently.
    @Override public void paint(TagWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        boolean disabled = c.isEffectivelyDisabled();
        var ink = disabled ? p.textDisabled() : c.isSelected() ? p.textPrimary() : tone(c.tone(), p);
        var fill = disabled ? p.surfaceSubtle() : c.isSelected() ? p.selectionFill()
                : c.isSelectable() && c.hasPseudoState(PseudoState.HOVERED) ? p.surfaceHover() : p.surface();
        canvas.fillRoundedRect(rounded(box, 8), Brush.solid(fill));
        border(canvas, box, 8, 1, disabled ? p.borderSubtle() : c.isSelected() ? p.accent() : p.border());
        var body = slot(c, box, 0, Math.max(0, length(c, box) - (c.isRemovable() ? 24 : 0)), thickness(c, box));
        canvas.withClip(body, clip -> {
            if (c.icon() != null) VectorIcons.paint(clip, c.icon(), slot(c, body, 8, 14, 14), ink, 1.5f);
            text(c, clip, body, c.icon() == null ? 8 : 28, caption, ink);
        });
        if (c.isRemovable()) {
            var area = close(c, box);
            var icon = new Rect(area.centerX() - 6, area.centerY() - 6, 12, 12);
            if (!disabled && c.hasPartPseudoState(c.removePart(), PseudoState.HOVERED)) {
                canvas.fillCircle(area.centerX(), area.centerY(), 9, Brush.solid(p.surfaceActive()));
            }
            VectorIcons.paint(canvas, StandardIcon.CLOSE, icon, ink, 1.6f);
            focus(c, canvas, area, icon, 6, c.removePart());
        }
        focus(c, canvas, box, box, 8, null);
    }
}
