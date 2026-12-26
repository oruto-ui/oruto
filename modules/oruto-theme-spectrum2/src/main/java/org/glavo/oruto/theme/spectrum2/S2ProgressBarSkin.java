package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.ProgressBar.*;

/// Slim pill track with a moving indeterminate segment.
@NotNullByDefault
final class S2ProgressBarSkin implements ControlSkin<ProgressBar> {
    /// Leaves block-axis padding for adjacent controls.
    @Override public LayoutMetrics measure(ProgressBar c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 160, c.theme().height(ControlSize.M) / 2);
    }

    /// Moves the segment smoothly between the inline edges.
    @Override public void paint(ProgressBar c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        float width = length(c, box);
        float height = Math.min(6, thickness(c, box));
        var track = slot(c, box, 0, width, height);
        float span = width * (c.isIndeterminate() ? .34f : c.value());
        float start = c.isIndeterminate() ? (width - span) * (float) (.5 - .5 * Math.cos(Math.TAU * c.phase())) : 0;
        var shape = c.partShape(TRACK, rounded(track, 3));
        canvas.fillRoundedRect(shape, c.partBrush(TRACK, p.surfaceActive()));
        if (span > 0) {
            var bar = c.partShape(INDICATOR, rounded(slot(c, track, start, span, height), 3));
            canvas.withClip(shape, clip -> clip.fillRoundedRect(bar,
                    c.partBrush(INDICATOR, c.isEffectivelyDisabled() ? p.textDisabled() : p.accent())));
        }
        c.paintPartBorder(TRACK, canvas, shape, c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST ? 1 : 0, p.border());
    }
}
