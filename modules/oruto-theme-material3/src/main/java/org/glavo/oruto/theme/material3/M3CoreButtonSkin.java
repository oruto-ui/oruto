package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;

/// Material Design 3 Filled Tonal skin for bare `oruto-core` `Button` controls.
@NotNullByDefault
final class M3CoreButtonSkin extends M3InteractiveSkin<Button> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult layout;

    /// Reports natural pill dimensions for shrinkable layouts.
    @Override
    public float intrinsic(Button c, IntrinsicKind kind, float crossExtent) {
        @Nullable var shaped = shapeLabel(c);
        var text = shaped == null ? Size.ZERO : shaped.extent();
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
        float inlineLen = Math.max(48f, (vertical ? text.height() : text.width()) + 48f);
        float blockLen = Math.max(40f, (vertical ? text.width() : text.height()) + 16f);
        return inline ? inlineLen : blockLen;
    }

    /// Reserves MD3 pill dimensions and exposes centered baseline metrics.
    @Override
    public LayoutMetrics measure(Button c, LayoutContext cx, BoxConstraints limits) {
        layout = shapeLabel(c);
        var text = layout == null ? Size.ZERO : layout.extent();
        boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
        float inlineLen = Math.max(48f, (vertical ? text.height() : text.width()) + 48f);
        float blockLen = Math.max(40f, (vertical ? text.width() : text.height()) + 16f);
        var size = limits.constrain(vertical ? new Size(blockLen, inlineLen) : new Size(inlineLen, blockLen));
        float baseline = layout == null || vertical ? Float.NaN
                : layout.firstBaseline() + (size.height() - text.height()) / 2f;
        return new LayoutMetrics(size.width(), size.height(), baseline, Float.NaN);
    }

    /// Paints MD3 Filled Tonal pill chrome while honoring explicit inline style overrides.
    @Override
    public void paint(Button c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean expressive = tokens.motion().expressive();
        int mask = c.pseudoStateMask();
        boolean disabled = SkinDrawing.isEffectivelyDisabled(c);
        boolean hovered = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
        boolean focused = !disabled && (mask & PseudoState.FOCUS_VISIBLE.mask()) != 0;
        boolean pressed = !disabled && (mask & PseudoState.PRESSED.mask()) != 0;

        float pillRadius = Math.min(box.width(), box.height()) / 2f;
        CornerRadii explicitRadii = c.presented(StyleKey.CORNER_RADII);
        CornerRadii radii;
        if (explicitRadii.isZero()) {
            float r = feedback.radius(c, pillRadius, Math.min(pillRadius, tokens.shapes().small()), pressed);
            radii = CornerRadii.all(r);
        } else {
            radii = explicitRadii;
        }
        var shape = RoundedRect.of(box, radii);

        Brush bg = c.presented(StyleKey.BACKGROUND);
        boolean hasExplicitBg = !(bg instanceof SolidBrush sb && sb.color().alpha() == 0f);
        float disabledAlpha = expressive
                ? M3StateLayer.EXPRESSIVE_DISABLED_CONTAINER_ALPHA
                : M3StateLayer.DISABLED_CONTAINER_ALPHA;
        Brush fill = disabled ? Brush.solid(withAlpha(colors.onSurface(), disabledAlpha))
                : hasExplicitBg ? bg : Brush.solid(colors.secondaryContainer());
        float depth = feedback.spring("lift").animateTo(c,
                !expressive && hovered && !pressed ? 1f : 0f, tokens.motion().fastEffects());
        Material3Elevation.drawElevation(canvas, shape, colors, 1, depth);
        canvas.fillRoundedRect(shape, fill);

        Color borderColor = c.presented(StyleKey.BORDER_COLOR);
        if (borderColor.alpha() > 0f) {
            float borderWidth = Math.max(1f, c.presented(StyleKey.BORDER_WIDTH));
            border(canvas, box, radii, borderWidth, borderColor);
        }

        Color themeDefaultInk = Theme.from(c.environment()).palette().textPrimary();
        Color presentedFg = c.presented(StyleKey.FOREGROUND);
        boolean hasExplicitFg = presentedFg.alpha() > 0f && !presentedFg.equals(themeDefaultInk);
        Color ink = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : hasExplicitFg ? presentedFg : colors.onSecondaryContainer();

        if (!disabled) {
            feedback.paint(c, canvas, box, shape, ink, hovered, focused, pressed, null);
        }
        if (layout != null) {
            var shaped = layout;
            canvas.withClip(shape, clip -> clip.drawGlyphRuns(shaped.glyphRuns(),
                    box.centerX() - shaped.extent().width() / 2f,
                    box.centerY() - shaped.extent().height() / 2f, Brush.solid(ink)));
        }
        outerFocusRing(c, canvas, box, box, radii, null, tokens);
    }

    /// Shapes the button label using MD3 `labelLarge` metrics when a font chain is installed.
    private static @Nullable TextLayoutResult shapeLabel(Button c) {
        String text = c.label();
        if (text.isEmpty()) return null;
        var role = tokens(c).typography().labelLarge();
        float presentedSize = c.presented(StyleKey.FONT_SIZE);
        float presentedWeight = c.presented(StyleKey.FONT_WEIGHT);
        float fontSize = presentedSize == StyleKey.FONT_SIZE.defaultValue() ? role.fontSize() : presentedSize;
        float weight = presentedWeight == StyleKey.FONT_WEIGHT.defaultValue() ? role.fontWeight() : presentedWeight;
        return c.shapeControlText(text, fontSize, weight, role.lineHeight() / role.fontSize(), role.letterSpacing());
    }
}
