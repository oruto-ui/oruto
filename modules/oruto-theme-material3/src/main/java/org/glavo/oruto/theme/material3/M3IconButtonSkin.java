package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Material Design 3 icon button supporting Standard, Filled, Filled Tonal, and Outlined styles.
@NotNullByDefault
final class M3IconButtonSkin extends M3InteractiveSkin<IconButtonWidget> {
    /// Aligns the icon button hit mask with its active width tier without mutating during commit reconciliation.
    @Override
    public void install(IconButtonWidget c) {
        M3IconButtonWidth width = M3Styles.iconButtonWidth(c);
        if (width == M3IconButtonWidth.DEFAULT) return;
        c.runtime().scheduleAfterCommit(() -> {
            if (c.isMounted() && M3Styles.iconButtonWidth(c) != M3IconButtonWidth.DEFAULT) {
                M3Styles.syncIconButtonHitShape(c, M3Styles.iconButtonWidth(c));
            }
        });
    }

    /// Reserves an interactive target sized to MD3 density and Expressive width rules.
    @Override
    public LayoutMetrics measure(IconButtonWidget c, LayoutContext cx, BoxConstraints limits) {
        float h = height(c, c.size());
        float w = iconButtonWidth(M3Styles.iconButtonWidth(c), h);
        return measureBox(c, limits, w, h);
    }

    /// Paints the icon button container, Expressive morph, state layer, icon glyph, and optional badge.
    @Override
    public void paint(IconButtonWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean expressive = tokens.motion().expressive();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean selected = c.isSelected();
        boolean toggleable = c.isToggleable();

        M3IconButtonWidth widthTier = M3Styles.iconButtonWidth(c);
        Rect target;
        if (widthTier == M3IconButtonWidth.DEFAULT) {
            float sqSide = Math.min(box.width(), box.height());
            target = box.inset((box.width() - sqSide) / 2f, (box.height() - sqSide) / 2f);
        } else {
            // Non-square targets paint a pill or rounded rectangle spanning the full box.
            target = box;
        }
        float side = Math.min(target.width(), target.height());
        float restRadius = c.shape() == IconButtonShape.CIRCLE
                ? side / 2f
                : Math.min(side / 2f, tokens.shapes().medium());
        float selectedRadius = c.shape() == IconButtonShape.CIRCLE
                ? Math.min(side / 2f, squareRestRadius(tokens, side))
                : side / 2f;
        float pressedRadius = Math.min(side / 2f, tokens.shapes().small());
        float radiusTarget = expressive
                ? (pressed ? pressedRadius : selected ? selectedRadius : restRadius)
                : restRadius;
        float radius = feedback.spring("radius").animateTo(c, radiusTarget, tokens.motion().fastSpatial());
        var shape = rounded(target, radius);

        ControlStyle style = c.controlStyle();
        ControlVariant variant = c.variant();
        float disabledContainerAlpha = expressive
                ? M3StateLayer.EXPRESSIVE_DISABLED_CONTAINER_ALPHA
                : M3StateLayer.DISABLED_CONTAINER_ALPHA;

        Color container = Color.TRANSPARENT;
        Color ink;
        if (disabled) {
            if (style == ControlStyle.FILL || (style == ControlStyle.OUTLINE && selected)) {
                container = withAlpha(colors.onSurface(), disabledContainerAlpha);
            }
            ink = withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        } else if (style == ControlStyle.FILL) {
            if (variant == ControlVariant.NEGATIVE) {
                container = colors.error();
                ink = colors.onError();
            } else if (variant == ControlVariant.ACCENT) {
                if (toggleable && !selected) {
                    container = expressive ? colors.surfaceContainer() : colors.surfaceContainerHighest();
                    ink = expressive ? colors.onSurfaceVariant() : colors.primary();
                } else {
                    container = colors.primary();
                    ink = colors.onPrimary();
                }
            } else if (toggleable && selected) {
                container = expressive ? colors.secondary() : colors.secondaryContainer();
                ink = expressive ? colors.onSecondary() : colors.onSecondaryContainer();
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

        // Respect explicit foreground overrides (e.g. snackbar dismiss button).
        Color themeDefaultInk = c.theme().palette().textPrimary();
        Color presentedFg = c.presented(StyleKey.FOREGROUND);
        if (!disabled && presentedFg.alpha() > 0f && !presentedFg.equals(themeDefaultInk)) {
            ink = presentedFg;
        }

        if (container.alpha() > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(container));
        }
        if (style == ControlStyle.OUTLINE && !selected) {
            Color edge = disabled ? withAlpha(colors.onSurface(), disabledContainerAlpha)
                    : expressive ? colors.outlineVariant() : colors.outline();
            border(canvas, target, radius, 1f, edge);
        }
        if (!disabled) {
            feedback.paint(c, canvas, box, shape, ink, hovered, focused, pressed, null);
        }

        float iconSize = side <= 32f ? 20f : 24f;
        float insetX = Math.max(0f, (target.width() - iconSize) / 2f);
        float insetY = Math.max(0f, (target.height() - iconSize) / 2f);
        var iconBox = target.inset(insetX, insetY);
        c.painter().paint(canvas, iconBox, ink, selected ? 2.2f : 1.8f);
        outerFocusRing(c, canvas, box, target, radius, null, tokens);

        int count = c.badgeCount();
        if (count <= 0 && !c.hasBadgeDot()) return;
        var badgeRole = tokens.typography().labelSmall();
        @Nullable var text = count > 0 ? c.shapeText(count > 999 ? "999+" : Integer.toString(count),
                badgeRole.fontWeight(), WritingMode.HORIZONTAL_TB, badgeRole.fontSize(),
                badgeRole.lineHeight() / badgeRole.fontSize(), badgeRole.letterSpacing()) : null;
        float h = count > 0 ? 16f : 6f;
        float w = text == null ? h : Math.max(h, text.extent().width() + 8f);
        float px = c.isRtlHorizontal() ? iconBox.x() - 4f : iconBox.maxX() - w + 6f;
        float py = Math.max(box.y(), iconBox.y() - (count > 0 ? 4f : 1f));
        var pill = new Rect(Math.clamp(px, box.x(), Math.max(box.x(), box.maxX() - w)), py, w, h);
        boolean isDark = c.theme().appearance() == ThemeAppearance.DARK;
        Color fill = toneColor(c.badgeTone(), tokens, isDark);
        canvas.fillRoundedRect(rounded(pill, h / 2f), Brush.solid(fill));
        if (text != null) {
            centered(canvas, pill, text, onToneColor(c.badgeTone(), tokens, isDark));
        }
    }
}
