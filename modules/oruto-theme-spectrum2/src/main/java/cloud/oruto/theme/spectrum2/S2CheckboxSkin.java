package cloud.oruto.theme.spectrum2;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.control.ControlSkin;
import cloud.oruto.core.layout.*;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.text.TextLayoutResult;
import cloud.oruto.widgets.CheckState;
import cloud.oruto.widgets.Checkbox;
import cloud.oruto.widgets.icon.StandardIcon;
import cloud.oruto.widgets.icon.VectorIcons;
import cloud.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static cloud.oruto.theme.spectrum2.S2Drawing.*;

/// Tri-state choice with a two-unit stroke and rounded tick.
@NotNullByDefault
final class S2CheckboxSkin implements ControlSkin<Checkbox> {
    /// Measured label for the current font chain.
    private @Nullable TextLayoutResult caption;

    /// Allows a four-unit focus halo around the indicator.
    @Override public LayoutMetrics measure(Checkbox c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), ControlSize.M, 400);
        return measureBox(c, limits, c.label().isEmpty() ? 24 : 28 + advance(c, caption, c.label()),
                Math.max(24, c.theme().height(ControlSize.M)));
    }

    /// Displays the selection state separately from the caption.
    @Override public void paint(Checkbox c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        var mark = slot(c, box, 4, 16, 16);
        if (c.state() == CheckState.UNCHECKED) {
            canvas.fillRoundedRect(rounded(mark, 4), Brush.solid(hover ? p.surfaceHover() : p.surface()));
            border(canvas, mark, 4, 2, disabled ? p.textDisabled() : hover ? p.textPrimary() : p.borderStrong());
        } else {
            canvas.fillRoundedRect(rounded(mark, 4), Brush.solid(accent(c)));
            VectorIcons.paint(canvas, c.state() == CheckState.CHECKED ? StandardIcon.CHECK : StandardIcon.MINUS,
                    mark.inset(1, 1), disabled ? p.surface() : p.onAccent(), 2.2f);
        }
        canvas.withClip(box, clip -> text(c, clip, box, 28, caption, disabled ? p.textDisabled() : p.textPrimary()));
        focus(c, canvas, box, mark, 4, null);
    }
}
