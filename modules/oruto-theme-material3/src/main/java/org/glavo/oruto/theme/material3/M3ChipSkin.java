package org.glavo.oruto.theme.material3;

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
import org.glavo.oruto.widgets.Tag;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 chip skin (`32dp` height, `8dp` corners) supporting Assist, Filter, Input, and Suggestion states.
@NotNullByDefault
final class M3ChipSkin implements ControlSkin<Tag> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    /// Sizes the chip to `32dp` height with optional leading checkmark/icon and trailing remove slot.
    @Override
    public LayoutMetrics measure(Tag c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), tokens(c).typography().labelLarge());
        boolean leading = c.icon() != null || c.isSelected();
        float inline = advance(c, caption, c.label()) + (leading ? 24f : 0f) + (c.isRemovable() ? 36f : 24f);
        return measureBox(c, limits, inline, 32f);
    }

    /// Computes trailing remove-button bounds.
    private Rect closeRect(Tag c, Rect box) {
        float w = Math.min(length(c, box), 28f);
        return slot(c, box, length(c, box) - w, w, thickness(c, box));
    }

    /// Exposes the trailing remove icon as an accessible button sub-part.
    @Override
    public @Unmodifiable List<SubPart> subParts(Tag c, Rect box) {
        return c.isRemovable() ? List.of(new SubPart(c.removePart(), closeRect(c, box),
                true, false, SemanticRole.BUTTON, "Remove " + c.label(), null, null, null)) : List.of();
    }

    /// Paints MD3 chip container, selected checkmark, state layer, remove icon, and focus ring.
    @Override
    public void paint(Tag c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean selected = c.isSelected();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUSED);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        float radius = tokens.shapes().small();
        var shape = rounded(box, radius);

        var ink = disabled ? withAlpha(colors.onSurface(), 0.38f)
                : selected ? colors.onSecondaryContainer() : colors.onSurfaceVariant();
        if (selected) {
            canvas.fillRoundedRect(shape, Brush.solid(disabled
                    ? withAlpha(colors.onSurface(), 0.12f) : colors.secondaryContainer()));
        } else {
            canvas.fillRoundedRect(shape, Brush.solid(colors.surface()));
            border(canvas, box, radius, 1f, disabled
                    ? withAlpha(colors.onSurface(), 0.12f) : colors.outlineVariant());
        }
        if (!disabled && (c.isSelectable() || hovered || focused || pressed)) {
            stateLayer(canvas, box, shape, ink, hovered, focused, pressed, null);
        }

        var body = slot(c, box, 0f, Math.max(0f, length(c, box) - (c.isRemovable() ? 28f : 0f)), thickness(c, box));
        canvas.withClip(body, clip -> {
            float textStart = 12f;
            if (selected) {
                drawCheckmark(clip, slot(c, body, 8f, 16f, 16f), ink, 1.8f);
                textStart = 28f;
            } else if (c.icon() != null) {
                VectorIcons.paint(clip, c.icon(), slot(c, body, 8f, 16f, 16f), ink, 1.6f);
                textStart = 28f;
            }
            text(c, clip, body, textStart, caption, ink);
        });

        if (c.isRemovable()) {
            var area = closeRect(c, box);
            var iconBox = new Rect(area.centerX() - 7f, area.centerY() - 7f, 14f, 14f);
            if (!disabled && c.hasPartPseudoState(c.removePart(), PseudoState.HOVERED)) {
                canvas.fillCircle(area.centerX(), area.centerY(), 10f,
                        Brush.solid(M3StateLayer.overlayColor(ink, M3StateLayer.HOVER_ALPHA)));
            }
            drawClose(canvas, iconBox, ink, 1.6f);
            focusRing(c, canvas, area, iconBox, 7f, c.removePart(), tokens);
        }
        focusRing(c, canvas, box, box, radius, null, tokens);
    }
}
