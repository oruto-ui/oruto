package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.CheckboxWidget.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;

/// Fluent 2 `20dp` rounded `4dp` Checkbox with full `BOX`/`CHECKMARK`/`LABEL` part-style parity.
@NotNullByDefault
final class Fluent2CheckboxSkin implements ControlSkin<CheckboxWidget> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public LayoutMetrics measure(CheckboxWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), ControlSize.M, 400);
        float inline = c.label().isEmpty() ? 24f : 28f + advance(c, caption, c.label());
        return measureBox(c, limits, inline, Math.max(24f, c.theme().height(ControlSize.M)));
    }

    @Override
    public void paint(CheckboxWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        boolean hc = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = c.isEffectivelyDisabled();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean empty = c.state() == CheckState.UNCHECKED;
        boolean invalid = c.isInvalid() && !disabled;

        var mark = slot(c, box, 2f, 20f, 20f);
        var shape = c.partShape(BOX, rounded(mark, 4f));
        Color fill = disabled ? (empty ? p.surfaceSubtle() : p.textDisabled())
                : !empty ? (invalid ? p.negative() : pressed ? p.accentActive() : hovered ? p.accentHover() : p.accent())
                : pressed ? p.surfaceActive() : hovered ? p.surfaceHover() : p.surface();
        canvas.fillRoundedRect(shape, c.partBrush(BOX, fill));
        Color edge = disabled ? p.borderSubtle()
                : invalid ? p.negative()
                : hc ? p.border()
                : hovered ? p.textPrimary()
                : p.borderStrong();
        c.paintPartBorder(BOX, canvas, shape, empty ? 1f : 0f, edge);

        if (!empty) {
            Color markInk = c.partInk(CHECKMARK, disabled ? p.surface() : invalid ? p.onNegative() : p.onAccent());
            org.glavo.oruto.widgets.icon.VectorIcons.paint(canvas,
                    c.state() == CheckState.CHECKED ? StandardIcon.CHECK : StandardIcon.MINUS,
                    mark.inset(2f, 2f), markInk, 2.2f);
        }
        Color labelInk = c.partInk(LABEL, disabled ? p.textDisabled() : p.textPrimary());
        canvas.withClip(box, clip -> text(c, clip, box, 28f, caption, labelInk));
        focus(c, canvas, mark, 4f, null);
    }
}
