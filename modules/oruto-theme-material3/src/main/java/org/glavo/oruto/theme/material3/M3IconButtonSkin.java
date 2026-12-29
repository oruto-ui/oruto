package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 icon button supporting Standard, Filled, Filled Tonal, and Outlined styles.
@NotNullByDefault
final class M3IconButtonSkin extends M3InteractiveSkin<IconButton> {
    /// Reserves a square interactive target sized to MD3 density rules.
    @Override
    public LayoutMetrics measure(IconButton c, LayoutContext cx, BoxConstraints limits) {
        float side = height(c.theme(), c.size());
        return measureBox(c, limits, side, side);
    }

    /// Paints the icon button container, Expressive morph, state layer, icon glyph, and optional badge.
    @Override
    public void paint(IconButton c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUSED);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean selected = c.isSelected();

        float side = Math.min(box.width(), box.height());
        var square = box.inset((box.width() - side) / 2f, (box.height() - side) / 2f);
        float baseRadius = c.shape() == IconButtonShape.CIRCLE ? side / 2f : tokens.shapes().medium();
        float radius = feedback.radius(c, baseRadius, pressed || selected);
        var shape = rounded(square, radius);

        ControlStyle style = c.controlStyle();
        ControlVariant variant = c.variant();

        Color container = Color.TRANSPARENT;
        Color ink;
        if (disabled) {
            if (style == ControlStyle.FILL) container = withAlpha(colors.onSurface(), 0.12f);
            ink = withAlpha(colors.onSurface(), 0.38f);
        } else if (style == ControlStyle.FILL) {
            if (variant == ControlVariant.ACCENT || selected) {
                container = colors.primary();
                ink = colors.onPrimary();
            } else if (variant == ControlVariant.NEGATIVE) {
                container = colors.error();
                ink = colors.onError();
            } else {
                container = colors.secondaryContainer();
                ink = colors.onSecondaryContainer();
            }
        } else if (style == ControlStyle.OUTLINE) {
            if (selected) {
                container = colors.inverseSurface();
                ink = colors.inverseOnSurface();
            } else {
                ink = variant == ControlVariant.NEGATIVE ? colors.error() : colors.onSurfaceVariant();
            }
        } else {
            ink = selected ? colors.primary()
                    : variant == ControlVariant.NEGATIVE ? colors.error() : colors.onSurfaceVariant();
        }

        float depth = feedback.spring("lift").animateTo(c, hovered && style == ControlStyle.FILL ? 1f : 0f,
                tokens.motion().fastEffects());
        Material3Elevation.drawElevation(canvas, shape, colors, 1, depth);
        if (container.alpha() > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(container));
        }
        if (style == ControlStyle.OUTLINE && !selected) {
            border(canvas, square, radius, 1f, disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.outline());
        }
        if (!disabled) {
            feedback.paint(c, canvas, box, shape, ink, hovered, focused, pressed, null);
        }

        float iconSize = Math.min(24f, Math.max(16f, side * 0.55f));
        float inset = Math.max(0f, (side - iconSize) / 2f);
        c.painter().paint(canvas, square.inset(inset, inset), ink, 1.8f);
        focusRing(c, canvas, box, square, radius, null, tokens);

        int count = c.badgeCount();
        if (count <= 0 && !c.hasBadgeDot()) return;
        @Nullable var text = count > 0 ? c.shapeText(count > 99 ? "99+" : Integer.toString(count),
                600, WritingMode.HORIZONTAL_TB, 10f) : null;
        float h = count > 0 ? 16f : 6f;
        float w = text == null ? h : Math.max(h, text.extent().width() + 8f);
        var pill = new Rect(c.isRtlHorizontal() ? square.x() : square.maxX() - w, square.y(), w, h);
        boolean isDark = c.theme().appearance() == ThemeAppearance.DARK;
        Color fill = disabled ? withAlpha(colors.onSurface(), 0.38f) : toneColor(c.badgeTone(), tokens, isDark);
        canvas.fillRoundedRect(rounded(pill, h / 2f), Brush.solid(fill));
        if (text != null) {
            centered(canvas, pill, text, onSolid(fill));
        }
    }
}
