package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.PopupChoice;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 popup trigger skin reusing `PopupChoice.Skin`'s menu and submenu projection.
@NotNullByDefault
final class M3PopupChoiceSkin<C extends PopupChoice<C>> extends PopupChoice.Skin<C> {
    /// Renders an MD3 Outlined picker field or a quiet tonal menu-bar trigger with trailing vector chevron.
    @Override
    protected void trigger(C c, Canvas canvas, Rect box) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUSED);
        boolean active = !disabled && (c.isOpen() || c.hasPseudoState(PseudoState.PRESSED));
        boolean quiet = c.isMenuBarItem();

        float radius = quiet ? tokens.shapes().small() : tokens.shapes().extraSmall();
        var shape = rounded(box, radius);
        if (!quiet) {
            canvas.fillRoundedRect(shape, Brush.solid(colors.surface()));
            float strokeW = active ? 2f : 1f;
            var edge = disabled ? withAlpha(colors.onSurface(), 0.12f)
                    : active ? colors.primary()
                    : hover ? colors.onSurface() : colors.outline();
            border(canvas, box, radius, strokeW, edge);
        }
        if (!disabled) {
            stateLayer(canvas, box, shape, colors.onSurface(), hover, focused, active, null);
        }

        String caption = c.displayLabel();
        var ink = disabled ? withAlpha(colors.onSurface(), 0.38f)
                : caption.isEmpty() ? colors.onSurfaceVariant() : colors.onSurface();
        @Nullable var title = label(c, caption.isEmpty() ? c.placeholder() : caption, c.size(), 400);
        if (quiet) {
            canvas.withClip(box, clip -> centered(clip, box, title, ink));
        } else {
            float span = length(c, box);
            var body = slot(c, box, 12f, Math.max(0f, span - 40f), thickness(c, box));
            if (!body.isEmpty()) {
                canvas.withClip(body, clip -> text(c, clip, body, 0f, title, ink));
            }
            var arrowBox = slot(c, box, span - 26f, 16f, 16f);
            canvas.withClip(box, clip -> {
                if (c.isOpen()) {
                    drawChevronUp(clip, arrowBox, ink, 1.8f);
                } else {
                    drawChevronDown(clip, arrowBox, ink, 1.8f);
                }
            });
        }
        focusRing(c, canvas, box, box, radius, null, tokens);
    }
}
