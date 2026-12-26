package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.ToggleSwitch.*;

/// Binary switch with a bordered off state and an animated round thumb.
@NotNullByDefault
final class S2ToggleSwitchSkin implements ControlSkin<ToggleSwitch> {
    /// Label retained until the next measure.
    private @Nullable TextLayoutResult caption;

    /// Reserves the entire track and focus halo before the caption.
    @Override public LayoutMetrics measure(ToggleSwitch c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), ControlSize.M, 400);
        return measureBox(c, limits, c.label().isEmpty() ? 42 : 46 + advance(c, caption, c.label()),
                Math.max(26, c.theme().height(ControlSize.M)));
    }

    /// Moves the thumb along the logical inline axis.
    @Override public void paint(ToggleSwitch c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        boolean disabled = c.isEffectivelyDisabled();
        var off = disabled ? p.textDisabled() : c.hasPseudoState(PseudoState.HOVERED) ? p.textPrimary() : p.borderStrong();
        var track = slot(c, box, 4, 34, 18);
        var shape = c.partShape(TRACK, rounded(track, 9));
        canvas.fillRoundedRect(shape, c.partBrush(TRACK, c.checked() ? accent(c) : p.surfaceSubtle()));
        c.paintPartBorder(TRACK, canvas, shape, c.checked() ? 0 : 2, off);
        float position = c.thumbPosition();
        float radius = 6 + position;
        var thumb = slot(c, track, 9 - radius + position * 16, 2 * radius, 2 * radius);
        c.paintPartCircle(THUMB, canvas, thumb,
                c.checked() ? disabled ? p.surface() : p.onAccent() : off, 0, p.border(), null);
        var labelInk = c.partInk(LABEL, disabled ? p.textDisabled() : p.textPrimary());
        canvas.withClip(box, clip -> text(c, clip, box, 46, caption, labelInk));
        focus(c, canvas, box, track, 9, null);
    }
}
