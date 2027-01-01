package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.PopupChoice;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Spectrum trigger with the shared scrolling menu and submenu projection.
@NotNullByDefault
final class S2PopupChoiceSkin<C extends PopupChoice<C>> extends PopupChoice.Skin<C> {
    /// Keeps menu-bar commands quiet and reserves a trailing chevron for standalone choices.
    @Override protected void trigger(C c, Canvas canvas, Rect box) {
        var p = c.theme().palette();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean active = !disabled && (c.isOpen() || c.hasPseudoState(PseudoState.PRESSED));
        boolean quiet = c.isMenuBarItem();
        if (!quiet || active || hover) {
            var fill = disabled ? p.surfaceSubtle() : active ? p.surfaceActive() : hover ? p.surfaceHover() : p.surface();
            canvas.fillRoundedRect(rounded(box, 8), Brush.solid(fill));
            if (!quiet || c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST) {
                var edge = disabled ? p.borderSubtle() : active ? p.accent() : hover ? p.borderStrong() : p.border();
                border(canvas, box, 8, active || hover ? 2 : 1.5f, edge);
            }
        }
        String caption = c.displayLabel();
        var ink = disabled ? p.textDisabled() : caption.isEmpty() ? p.textSecondary() : p.textPrimary();
        @Nullable var title = label(c, caption.isEmpty() ? c.placeholder() : caption, c.size(), 400);
        if (quiet) {
            canvas.withClip(box, clip -> centered(clip, box, title, ink));
        } else {
            float span = length(c, box);
            var body = slot(c, box, 12, Math.max(0, span - 40), thickness(c, box));
            if (!body.isEmpty()) canvas.withClip(body, clip -> text(c, clip, body, 0, title, ink));
            var arrow = c.isOpen() ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN;
            canvas.withClip(box, clip -> VectorIcons.paint(clip, arrow, slot(c, box, span - 24, 14, 14), ink, 1.7f));
        }
        focus(c, canvas, box, box, 8, null);
    }
}
