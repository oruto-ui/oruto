package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.TagWidget;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Material Design 3 chip skin (`32dp` height, `8dp` corners) supporting Assist, Filter, Input, and Suggestion states.
@NotNullByDefault
final class M3ChipSkin extends M3InteractiveSkin<TagWidget> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    /// Sizes the chip to `32dp` height using MD3 asymmetric icon/close padding so glyphs never clip.
    @Override
    public LayoutMetrics measure(TagWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), tokens(c).typography().labelLarge());
        boolean hasLeading = c.icon() != null || c.isSelected();
        boolean inputNoLead = c.isRemovable() && !hasLeading;
        float leadingPad = hasLeading ? 8f : (inputNoLead ? 12f : 16f);
        float leadingSpan = hasLeading ? 26f : 0f;
        float trailingSpan = c.isRemovable() ? 34f : 16f;
        float inline = advance(c, caption, c.label()) + leadingPad + leadingSpan + trailingSpan;
        return measureBox(c, limits, inline, 32f);
    }

    /// Computes trailing remove-button bounds (`18dp` icon with `8dp` outer padding).
    private Rect closeRect(TagWidget c, Rect box) {
        float w = Math.min(length(c, box), 34f);
        return slot(c, box, length(c, box) - w, w, thickness(c, box));
    }

    /// Exposes the trailing remove icon as an accessible button sub-part focusable while enabled.
    @Override
    public @Unmodifiable List<SubPart> subParts(TagWidget c, Rect box) {
        return c.isRemovable() ? List.of(new SubPart(c.removePart(), closeRect(c, box),
                !c.isEffectivelyDisabled(), false, SemanticRole.BUTTON, "Remove " + c.label(),
                null, null, null)) : List.of();
    }

    /// Paints MD3 chip container, selected checkmark, hover lift, state layer, remove icon, and focus ring.
    @Override
    public void paint(TagWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean selected = c.isSelected();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean assist = !c.isSelectable() && !c.isRemovable();
        float radius = tokens.shapes().small();
        var shape = rounded(box, radius);

        float elevation = !disabled && selected && hovered ? 1f : 0f;
        float depth = feedback.spring("lift").animateTo(c, elevation, tokens.motion().fastEffects());
        Material3Elevation.drawElevation(canvas, shape, colors, 1, depth);

        var ink = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : selected ? colors.onSecondaryContainer()
                : assist ? colors.onSurface() : colors.onSurfaceVariant();
        var pressInk = c.isSelectable()
                ? (selected ? colors.onSurfaceVariant() : colors.onSecondaryContainer())
                : ink;

        if (selected) {
            canvas.fillRoundedRect(shape, Brush.solid(disabled
                    ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                    : colors.secondaryContainer()));
        } else {
            var edgeColor = disabled
                    ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                    : focused
                        ? (assist ? colors.onSurface() : colors.onSurfaceVariant())
                        : colors.outlineVariant();
            border(canvas, box, radius, 1f, edgeColor);
        }
        if (!disabled) {
            feedback.paint(c, canvas, box, shape, ink, pressInk, hovered, focused, pressed, false, null);
        }

        boolean hasLeading = c.icon() != null || selected;
        boolean inputNoLead = c.isRemovable() && !hasLeading;
        float leadingPad = hasLeading ? 8f : (inputNoLead ? 12f : 16f);
        float leadingSpan = hasLeading ? 26f : 0f;
        float bodySpan = Math.max(0f, length(c, box) - (c.isRemovable() ? 34f : 0f));
        var body = slot(c, box, 0f, bodySpan, thickness(c, box));
        canvas.withClip(body, clip -> {
            if (selected) {
                drawCheckmark(clip, slot(c, body, leadingPad, 18f, 18f), ink, 1.8f);
            } else if (c.icon() != null) {
                VectorIcons.paint(clip, c.icon(), slot(c, body, leadingPad, 18f, 18f),
                        disabled ? ink : colors.primary(), 1.8f);
            }
            text(c, clip, body, leadingPad + leadingSpan, caption, ink);
        });

        if (c.isRemovable()) {
            var remove = c.removePart();
            var iconBox = slot(c, box, length(c, box) - 26f, 18f, 18f);
            boolean rHover = !disabled && c.hasPartPseudoState(remove, PseudoState.HOVERED);
            boolean rFocus = !disabled && c.hasPartPseudoState(remove, PseudoState.FOCUS_VISIBLE);
            boolean rPress = !disabled && c.hasPartPseudoState(remove, PseudoState.PRESSED);
            if (!disabled) {
                var halo = new Rect(iconBox.centerX() - 12f, iconBox.centerY() - 12f, 24f, 24f);
                feedback.halo(c, canvas, halo, ink, rHover, rFocus, rPress, remove);
            }
            drawClose(canvas, iconBox, ink, 1.8f);
            outerFocusRing(c, canvas, box, iconBox, 9f, remove, tokens);
        }
        outerFocusRing(c, canvas, box, box, radius, null, tokens);
    }
}
