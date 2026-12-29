package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.widgets.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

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
        return inline != vertical ? Math.max(72f, text.width() + 48f) : Math.max(40f, text.height() + 16f);
    }

    /// Reserves MD3 pill dimensions and exposes centered baseline metrics.
    @Override
    public LayoutMetrics measure(Button c, LayoutContext cx, BoxConstraints limits) {
        layout = shapeLabel(c);
        var text = layout == null ? Size.ZERO : layout.extent();
        var size = limits.constrain(new Size(Math.max(72f, text.width() + 48f), Math.max(40f, text.height() + 16f)));
        float baseline = layout == null ? Float.NaN : layout.firstBaseline() + (size.height() - text.height()) / 2f;
        return new LayoutMetrics(size.width(), size.height(), baseline, Float.NaN);
    }

    /// Paints MD3 Filled Tonal pill chrome while honoring explicit inline style overrides.
    @Override
    public void paint(Button c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        int mask = c.pseudoStateMask();
        boolean disabled = c.isDisabled();
        boolean hovered = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
        boolean focused = !disabled && (mask & PseudoState.FOCUSED.mask()) != 0;
        boolean pressed = !disabled && (mask & PseudoState.PRESSED.mask()) != 0;

        CornerRadii explicitRadii = c.presented(StyleKey.CORNER_RADII);
        float radius = explicitRadii.isZero()
                ? feedback.radius(c, box.height() / 2f, pressed)
                : explicitRadii.topLeft();
        var shape = rounded(box, radius);

        Brush bg = c.presented(StyleKey.BACKGROUND);
        boolean hasExplicitBg = !(bg instanceof SolidBrush sb && sb.color().alpha() == 0f);
        Brush fill = hasExplicitBg ? bg
                : Brush.solid(disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.secondaryContainer());
        float depth = feedback.spring("lift").animateTo(c, hovered && !pressed ? 1f : 0f, tokens.motion().fastEffects());
        Material3Elevation.drawElevation(canvas, shape, colors, 1, depth);
        canvas.fillRoundedRect(shape, fill);

        Color borderColor = c.presented(StyleKey.BORDER_COLOR);
        if (borderColor.alpha() > 0f) {
            float borderWidth = Math.max(1f, c.presented(StyleKey.BORDER_WIDTH));
            border(canvas, box, radius, borderWidth, borderColor);
        }

        Color themeDefaultInk = Theme.from(c.environment()).palette().textPrimary();
        Color presentedFg = c.presented(StyleKey.FOREGROUND);
        boolean hasExplicitFg = presentedFg.alpha() > 0f && !presentedFg.equals(themeDefaultInk);
        Color ink = disabled ? withAlpha(colors.onSurface(), 0.38f)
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
        focusRing(c, canvas, box, box, radius, null, tokens);
    }

    /// Shapes the button label using the inherited font fallback chain when available.
    private static @Nullable TextLayoutResult shapeLabel(Button c) {
        String text = c.label();
        if (text.isEmpty()) return null;
        if (!c.environment().containsLocal(TextWidget.FONTS)) {
            return null;
        }
        FontFallbackChain fonts = c.environment().get(TextWidget.FONTS);
        float fontSize = c.presented(StyleKey.FONT_SIZE);
        var role = tokens(c).typography().labelLarge();
        float weight = c.presented(StyleKey.FONT_WEIGHT);
        var style = TextStyle.builder(fonts, fontSize == StyleKey.FONT_SIZE.defaultValue() ? role.fontSize() : fontSize)
                .build().withWeight(weight == StyleKey.FONT_WEIGHT.defaultValue() ? role.fontWeight() : weight);
        var mode = c.environment().get(Environment.WRITING_MODE);
        var constraints = new TextLayoutConstraints(Float.POSITIVE_INFINITY, mode, TextDirection.AUTO,
                org.glavo.oruto.text.TextAlign.START, 0L, 1);
        return c.runtime().textLayoutEngine().layout(TextParagraph.of(text, style), constraints);
    }
}
