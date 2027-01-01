package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.CheckboxWidget.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;

/// Tri-state choice with a two-unit stroke and rounded tick.
@NotNullByDefault
final class S2CheckboxSkin implements ControlSkin<CheckboxWidget> {
    /// Measured label for the current font chain.
    private @Nullable TextLayoutResult caption;

    /// Allows a four-unit focus halo around the indicator.
    @Override public LayoutMetrics measure(CheckboxWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), ControlSize.M, 400);
        return measureBox(c, limits, c.label().isEmpty() ? 24 : 28 + advance(c, caption, c.label()),
                Math.max(24, c.theme().height(ControlSize.M)));
    }

    /// Displays the selection state separately from the caption.
    @Override public void paint(CheckboxWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        var mark = slot(c, box, 4, 16, 16);
        var shape = c.partShape(BOX, rounded(mark, 4));
        boolean empty = c.state() == CheckState.UNCHECKED;
        canvas.fillRoundedRect(shape, c.partBrush(BOX, !empty ? accent(c) : hover ? p.surfaceHover() : p.surface()));
        c.paintPartBorder(BOX, canvas, shape, empty ? 2 : 0,
                disabled ? p.textDisabled() : hover ? p.textPrimary() : p.borderStrong());
        if (!empty) {
            VectorIcons.paint(canvas, c.state() == CheckState.CHECKED ? StandardIcon.CHECK : StandardIcon.MINUS,
                    mark.inset(1, 1), c.partInk(CHECKMARK, disabled ? p.surface() : p.onAccent()), 2.2f);
        }
        var labelInk = c.partInk(LABEL, disabled ? p.textDisabled() : p.textPrimary());
        canvas.withClip(box, clip -> text(c, clip, box, 28, caption, labelInk));
        focus(c, canvas, box, mark, 4, null);
    }
}
