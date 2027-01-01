package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.measureContentButton;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.span;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Material Design 3 button skin supporting Filled, Filled Tonal, Elevated, Outlined, Text, and Error emphases.
@NotNullByDefault
final class M3ActionButtonSkin extends M3InteractiveSkin<ActionButtonWidget>
        implements ActionButtonWidget.ContentSkin {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    /// Resolves MD3 contrasting foreground ink for hybrid content slots.
    @Override
    public Color contentInk(ActionButtonWidget c) {
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        if (disabled) {
            return withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        }
        ControlStyle style = c.controlStyle();
        ControlVariant variant = c.variant();
        Color ink = colors.primary();
        if (style == ControlStyle.FILL) {
            ink = switch (variant) {
                case ACCENT -> colors.onPrimary();
                case PRIMARY -> colors.onSecondaryContainer();
                case SECONDARY -> colors.primary();
                case NEGATIVE -> colors.onError();
            };
        } else if (variant == ControlVariant.NEGATIVE) {
            ink = colors.error();
        }
        if (c.overridesStyle(StyleKey.FOREGROUND)) {
            Color presentedFg = c.presented(StyleKey.FOREGROUND);
            if (presentedFg.alpha() > 0f) return presentedFg;
        }
        return ink;
    }

    /// Computes the corner radius clipping hybrid custom content to match the active button shape.
    @Override
    public float contentCornerRadius(ActionButtonWidget button, Rect box) {
        var tokens = tokens(button);
        float block = Math.min(box.width(), box.height());
        float resting = M3Styles.buttonShape(button) == M3ButtonShape.SQUARE
                ? Math.min(block * 0.5f, squareRestRadius(tokens, block))
                : block * 0.5f;
        boolean pressed = !button.isEffectivelyDisabled() && button.hasPseudoState(PseudoState.PRESSED);
        if (tokens.motion().expressive() && pressed) {
            float pressedTarget = M3Styles.buttonShape(button) == M3ButtonShape.SQUARE
                    ? Math.min(resting, tokens.shapes().small())
                    : Math.min(resting, block >= 56f ? tokens.shapes().medium() : tokens.shapes().small());
            return pressedTarget;
        }
        return resting;
    }

    /// Reserves MD3 pill horizontal padding around label and icons or measures a hybrid content slot.
    @Override
    public LayoutMetrics measure(ActionButtonWidget c, LayoutContext cx, BoxConstraints limits) {
        var tokens = tokens(c);
        boolean expressive = tokens.motion().expressive();
        float h = height(c, c.size());
        float[] pads = paddings(c.controlStyle(), expressive, h,
                c.leadingIcon() != null, c.trailingIcon() != null);
        if (c.contentSlot() != null) {
            caption = null;
            float pad = Math.min(pads[0], pads[1]);
            return measureContentButton(c, cx, limits, pad, 0f, 48f, h);
        }
        caption = label(c, c.label(), tokens.typography().labelLarge());
        float iconEdge = iconEdge(expressive, h);
        float contentSpan = span(advance(c, caption, c.label()), c.leadingIcon(), c.trailingIcon(), iconEdge, ICON_GAP);
        return measureBox(c, limits, Math.max(48f, Math.max(h, contentSpan + pads[0] + pads[1])), h);
    }

    /// Computes `[startPad, endPad]` according to style, motion expressiveness, height, and icon placement.
    private static float[] paddings(ControlStyle style, boolean expressive, float h,
                                    boolean hasLeading, boolean hasTrailing) {
        if (style == ControlStyle.QUIET) {
            return new float[]{!hasLeading && hasTrailing ? 16f : 12f,
                    hasLeading && !hasTrailing ? 16f : 12f};
        }
        if (expressive) {
            float p = h >= 56f ? 24f : h >= 40f ? 16f : 12f;
            return new float[]{p, p};
        }
        return new float[]{hasLeading ? 16f : 24f, hasTrailing ? 16f : 24f};
    }

    /// Computes MD3 button icon edge size for standard vs expressive heights.
    private static float iconEdge(boolean expressive, float h) {
        return expressive ? (h >= 56f ? 24f : 20f) : 18f;
    }

    /// Paints container elevation, Expressive press corner morphing, state layer, content, and focus ring.
    @Override
    public void paint(ActionButtonWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean expressive = tokens.motion().expressive();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);

        float block = thickness(c, box);
        float pillRadius = block / 2f;
        M3ButtonShape shapeMode = M3Styles.buttonShape(c);
        float restingRadius = shapeMode == M3ButtonShape.SQUARE
                ? Math.min(pillRadius, squareRestRadius(tokens, block))
                : pillRadius;
        float pressedTarget = shapeMode == M3ButtonShape.SQUARE
                ? Math.min(restingRadius, tokens.shapes().small())
                : Math.min(pillRadius, block >= 56f ? tokens.shapes().medium() : tokens.shapes().small());
        float radius = feedback.radius(c, restingRadius, pressedTarget, pressed);
        var shape = rounded(box, radius);

        ControlStyle style = c.controlStyle();
        ControlVariant variant = c.variant();
        float disabledContainerAlpha = expressive
                ? M3StateLayer.EXPRESSIVE_DISABLED_CONTAINER_ALPHA
                : M3StateLayer.DISABLED_CONTAINER_ALPHA;

        Color container = Color.TRANSPARENT;
        Color ink = colors.primary();
        int elevation = Material3Elevation.LEVEL_0;

        if (disabled) {
            if (style == ControlStyle.FILL || (expressive && style == ControlStyle.QUIET)) {
                container = withAlpha(colors.onSurface(), disabledContainerAlpha);
            }
            ink = withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        } else if (style == ControlStyle.FILL) {
            switch (variant) {
                case ACCENT -> {
                    container = colors.primary();
                    ink = colors.onPrimary();
                }
                case PRIMARY -> {
                    container = colors.secondaryContainer();
                    ink = colors.onSecondaryContainer();
                }
                case SECONDARY -> {
                    container = colors.surfaceContainerLow();
                    ink = colors.primary();
                    elevation = Material3Elevation.LEVEL_1;
                }
                case NEGATIVE -> {
                    container = colors.error();
                    ink = colors.onError();
                }
            }
            if (!expressive && hovered && !pressed) elevation++;
        } else if (variant == ControlVariant.NEGATIVE) {
            ink = colors.error();
        }

        // Respect explicit foreground overrides (e.g. snackbar action buttons).
        Color themeDefaultInk = c.theme().palette().textPrimary();
        Color presentedFg = c.presented(StyleKey.FOREGROUND);
        if (!disabled && presentedFg.alpha() > 0f && !presentedFg.equals(themeDefaultInk)) {
            ink = presentedFg;
        }

        float depth = feedback.spring("lift").animateTo(c, elevation, tokens.motion().fastEffects());
        Material3Elevation.drawElevation(canvas, shape, colors, 2, depth / 2f);
        if (container.alpha() > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(container));
        }
        if (style == ControlStyle.OUTLINE) {
            Color edge;
            if (disabled) {
                edge = withAlpha(colors.onSurface(), disabledContainerAlpha);
            } else if (variant == ControlVariant.NEGATIVE) {
                edge = colors.error();
            } else if (expressive) {
                edge = focused ? colors.onSurfaceVariant() : colors.outlineVariant();
            } else {
                edge = focused ? colors.primary() : colors.outline();
            }
            border(canvas, box, radius, 1f, edge);
        }
        if (!disabled) {
            feedback.paint(c, canvas, box, shape, ink, hovered, focused, pressed, null);
        }

        if (c.contentSlot() == null) {
            @Nullable StandardIcon leading = (c.semanticFlags(null) & SemanticFlag.EXPANDED.mask()) != 0
                    ? StandardIcon.CHEVRON_DOWN : c.leadingIcon();
            float[] pads = paddings(style, expressive, block, leading != null, c.trailingIcon() != null);
            float iconEdge = iconEdge(expressive, block);
            var inner = slot(c, box, pads[0], Math.max(0f, length(c, box) - pads[0] - pads[1]), block);
            content(c, canvas, inner, caption, leading, c.trailingIcon(), iconEdge, ICON_GAP, ICON_STROKE, ink);
        }
        outerFocusRing(c, canvas, box, box, radius, null, tokens);
    }
}
