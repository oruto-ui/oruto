package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.ToggleButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.measureContentSlot;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.span;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Material Design 3 toggle button morphing between outlined/tonal unchecked pill and filled primary/secondaryContainer.
@NotNullByDefault
final class M3ToggleButtonSkin extends M3InteractiveSkin<ToggleButtonWidget>
        implements ToggleButtonWidget.ContentSkin {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public Color contentInk(ToggleButtonWidget c) {
        var colors = tokens(c).colors();
        if (c.isEffectivelyDisabled()) {
            return withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        }
        boolean engaged = c.checkState() != CheckState.UNCHECKED;
        if (engaged) {
            return switch (c.variant()) {
                case ACCENT -> colors.onPrimary();
                case NEGATIVE -> colors.onError();
                case PRIMARY, SECONDARY -> colors.onSecondaryContainer();
            };
        }
        return c.variant() == ControlVariant.NEGATIVE ? colors.error() : colors.onSurfaceVariant();
    }

    @Override
    public LayoutMetrics measure(ToggleButtonWidget c, LayoutContext cx, BoxConstraints limits) {
        var tokens = tokens(c);
        float h = height(c, c.size());
        float pad = h >= 48f ? 20f : 16f;
        if (c.contentSlot() != null) {
            caption = null;
            return measureContentSlot(c, cx, limits, pad, 0f, 48f, h);
        }
        caption = label(c, c.label(), tokens.typography().labelLarge());
        float iconEdge = tokens.motion().expressive() && h >= 56f ? 24f : 18f;
        @Nullable StandardIcon leading = c.checkState() == CheckState.INDETERMINATE && c.leadingIcon() == null
                ? StandardIcon.MINUS : c.leadingIcon();
        float contentW = span(advance(c, caption, c.label()), leading, c.trailingIcon(), iconEdge, ICON_GAP);
        return measureBox(c, limits, Math.max(48f, Math.max(h, contentW + pad * 2f)), h);
    }

    @Override
    public void paint(ToggleButtonWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean expressive = tokens.motion().expressive();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean engaged = c.checkState() != CheckState.UNCHECKED;

        float block = thickness(c, box);
        float pillRadius = block * 0.5f;
        M3ButtonShape shapeMode = M3Styles.buttonShape(c);
        float squareRadius = Math.min(pillRadius, squareRestRadius(tokens, block));
        float restingRadius = shapeMode == M3ButtonShape.SQUARE ? squareRadius : pillRadius;
        float selectedRadius = shapeMode == M3ButtonShape.SQUARE ? pillRadius : squareRadius;
        float pressedRadius = Math.min(pillRadius, tokens.shapes().small());
        float targetRadius = expressive
                ? (pressed ? pressedRadius : engaged ? selectedRadius : restingRadius)
                : (pressed ? Math.min(restingRadius, tokens.shapes().small()) : restingRadius);
        float radius = feedback.spring("radius").animateTo(c, targetRadius, tokens.motion().fastSpatial());
        var shape = rounded(box, radius);

        float disabledContainerAlpha = expressive
                ? M3StateLayer.EXPRESSIVE_DISABLED_CONTAINER_ALPHA
                : M3StateLayer.DISABLED_CONTAINER_ALPHA;
        Color container = Color.TRANSPARENT;
        if (disabled) {
            if (engaged || c.controlStyle() == ControlStyle.FILL) {
                container = withAlpha(colors.onSurface(), disabledContainerAlpha);
            }
        } else if (engaged) {
            container = switch (c.variant()) {
                case ACCENT -> colors.primary();
                case NEGATIVE -> colors.error();
                case PRIMARY, SECONDARY -> colors.secondaryContainer();
            };
        } else if (c.controlStyle() == ControlStyle.FILL) {
            container = colors.surfaceContainerHighest();
        }

        if (container.alpha() > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(container));
        }
        if (!engaged && c.controlStyle() == ControlStyle.OUTLINE) {
            Color edge = disabled ? withAlpha(colors.onSurface(), disabledContainerAlpha)
                    : c.variant() == ControlVariant.NEGATIVE ? colors.error()
                    : expressive ? colors.outlineVariant() : colors.outline();
            border(canvas, box, radius, 1f, edge);
        }

        Color ink = contentInk(c);
        if (!disabled) {
            feedback.paint(c, canvas, box, shape, ink, hovered, focused, pressed, null);
        }
        if (c.contentSlot() == null) {
            float iconEdge = expressive && block >= 56f ? 24f : 18f;
            @Nullable StandardIcon leading = c.checkState() == CheckState.INDETERMINATE && c.leadingIcon() == null
                    ? StandardIcon.MINUS : c.leadingIcon();
            content(c, canvas, box, caption, leading, c.trailingIcon(), iconEdge, ICON_GAP, ICON_STROKE, ink);
        }
        outerFocusRing(c, canvas, box, box, radius, null, tokens);
    }
}
