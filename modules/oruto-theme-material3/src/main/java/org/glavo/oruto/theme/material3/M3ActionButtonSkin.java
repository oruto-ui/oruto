package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 button skin supporting Filled, Filled Tonal, Elevated, Outlined, Text, and Error emphases.
@NotNullByDefault
final class M3ActionButtonSkin extends M3InteractiveSkin<ActionButton> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    /// Reserves MD3 pill horizontal padding around label and icons.
    @Override
    public LayoutMetrics measure(ActionButton c, LayoutContext cx, BoxConstraints limits) {
        caption = c.size() == ControlSize.M ? label(c, c.label(), tokens(c).typography().labelLarge())
                : label(c, c.label(), c.size(), 500);
        float h = height(c.theme(), c.size());
        float pad = c.controlStyle() == ControlStyle.QUIET ? 12f : 24f;
        float iconEdge = Math.min(18f, c.theme().fontSize(c.size()) + 4f);
        float contentSpan = span(advance(c, caption, c.label()), c.leadingIcon(), c.trailingIcon(), iconEdge);
        return measureBox(c, limits, Math.max(h, contentSpan + 2f * pad), h);
    }

    /// Paints container elevation, Expressive press corner morphing, state layer, content, and focus ring.
    @Override
    public void paint(ActionButton c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUSED);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);

        float pillRadius = thickness(c, box) / 2f;
        float radius = feedback.radius(c, pillRadius, pressed);
        var shape = rounded(box, radius);

        ControlStyle style = c.controlStyle();
        ControlVariant variant = c.variant();

        Color container = Color.TRANSPARENT;
        Color ink = colors.primary();
        int elevation = Material3Elevation.LEVEL_0;

        if (disabled) {
            if (style == ControlStyle.FILL) {
                container = withAlpha(colors.onSurface(), 0.12f);
            }
            ink = withAlpha(colors.onSurface(), 0.38f);
        } else if (style == ControlStyle.FILL) {
            switch (variant) {
                case ACCENT -> {
                    container = colors.primary();
                    ink = colors.onPrimary();
                    elevation = hovered ? Material3Elevation.LEVEL_1 : Material3Elevation.LEVEL_0;
                }
                case PRIMARY -> {
                    container = colors.secondaryContainer();
                    ink = colors.onSecondaryContainer();
                }
                case SECONDARY -> {
                    container = colors.surfaceContainerLow();
                    ink = colors.primary();
                    elevation = hovered ? Material3Elevation.LEVEL_2 : Material3Elevation.LEVEL_1;
                }
                case NEGATIVE -> {
                    container = colors.error();
                    ink = colors.onError();
                }
            }
        } else if (variant == ControlVariant.NEGATIVE) {
            ink = colors.error();
        }

        float depth = feedback.spring("lift").animateTo(c, elevation, tokens.motion().fastEffects());
        Material3Elevation.drawElevation(canvas, shape, colors, 2, depth / 2f);
        if (container.alpha() > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(container));
        }
        if (style == ControlStyle.OUTLINE) {
            Color edge = disabled ? withAlpha(colors.onSurface(), 0.12f)
                    : variant == ControlVariant.NEGATIVE ? colors.error() : colors.outline();
            border(canvas, box, radius, 1f, edge);
        }
        if (!disabled) {
            feedback.paint(c, canvas, box, shape, ink, hovered, focused, pressed, null);
        }

        @Nullable StandardIcon leading = (c.semanticFlags(null) & SemanticFlag.EXPANDED.mask()) != 0
                ? StandardIcon.CHEVRON_DOWN : c.leadingIcon();
        float iconEdge = Math.min(18f, c.theme().fontSize(c.size()) + 4f);
        content(c, canvas, box, caption, leading, c.trailingIcon(), iconEdge, ink);
        focusRing(c, canvas, box, box, radius, null, tokens);
    }
}
