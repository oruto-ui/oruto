package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.PopupChoice;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Fluent 2 combo-box and menu skin featuring elevation borders and WinUI 3's vertical Accent selection pill.
@NotNullByDefault
final class Fluent2PopupChoiceSkin<C extends PopupChoice<C>> extends PopupChoice.Skin<C> {
    @Override
    protected void trigger(C c, Canvas canvas, Rect box) {
        var theme = c.theme();
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = c.isEffectivelyDisabled();
        boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean active = !disabled && (c.isOpen() || c.hasPseudoState(PseudoState.PRESSED));
        boolean quiet = c.isMenuBarItem();
        float r = theme.metrics().radiusSm();
        var shape = rounded(box, r);

        if (!quiet || active || hover) {
            var fill = disabled ? p.surfaceSubtle()
                    : active ? p.surfaceActive()
                    : hover ? p.surfaceHover()
                    : p.surface();
            canvas.fillRoundedRect(shape, Brush.solid(fill));
            if (!quiet || hc) {
                if (disabled) {
                    border(canvas, box, r, 1f, p.borderSubtle());
                } else {
                    paintElevationBorder(canvas, shape, dark, active, false, hc);
                }
            }
        }

        String caption = c.displayLabel();
        var ink = disabled ? p.textDisabled() : caption.isEmpty() ? p.textSecondary() : p.textPrimary();
        @Nullable var title = label(c, caption.isEmpty() ? c.placeholder() : caption, c.size(), 400);
        if (quiet) {
            canvas.withClip(box, clip -> centered(clip, box, title, ink));
        } else {
            float span = length(c, box);
            var body = slot(c, box, 12f, Math.max(0f, span - 38f), thickness(c, box));
            if (!body.isEmpty()) {
                canvas.withClip(body, clip -> text(c, clip, body, 0f, title, ink));
            }
            var arrow = c.isOpen() ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN;
            canvas.withClip(box, clip -> paintIcon(clip, arrow, slot(c, box, span - 22f, 12f, 12f), ink));
        }
        focus(c, canvas, box, r, null);
    }

    @Override
    protected void paintPanelBackground(C c, Canvas canvas, Rect box) {
        var theme = c.theme();
        var p = theme.palette();
        var shape = panelShape(c, box);
        canvas.drawShadow(shape, theme.metrics().elevationMd());
        canvas.fillRoundedRect(shape, Brush.solid(p.surfaceElevated()));
    }

    @Override
    protected void paintPanelBorder(C c, Canvas canvas, RoundedRect shape, float scale) {
        var theme = c.theme();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        paintElevationBorder(canvas, shape, dark, false, false, hc);
    }

    @Override
    protected void paintRowBackground(C c, Canvas canvas, Rect row, int itemIndex,
                                      boolean active, boolean selected, boolean disabled) {
        var p = c.theme().palette();
        boolean hc = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
        if (active || selected) {
            var inset = c.isVerticalWriting() ? row.inset(1f, 4f) : row.inset(4f, 1f);
            var pill = RoundedRect.of(inset, CornerRadii.all(4f));
            canvas.fillRoundedRect(pill, Brush.solid(active ? p.surfaceHover() : p.selectionFill()));
            if (hc && active) {
                canvas.strokeRoundedRect(pill, 1f, Brush.solid(p.accent()));
            }
        }
        if (selected && !disabled) {
            if (c.isVerticalWriting()) {
                paintSelectionPillHorizontal(canvas, row, p.accent());
            } else {
                paintSelectionPillVertical(canvas, row, p.accent(), c.isRtlHorizontal());
            }
        }
    }
}
