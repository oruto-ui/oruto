package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.DividerWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.label;
import static org.glavo.oruto.theme.material3.M3Drawing.tokens;

/// Material Design 3 skin for {@link DividerWidget} using `1dp` `outlineVariant` (or `outline` in high contrast).
@NotNullByDefault
final class M3DividerSkin implements ControlSkin<DividerWidget> {
    /// Cached vertical orientation from the latest measure pass.
    private boolean vertical;
    /// Cached shaped label layout when the divider carries a caption.
    private @Nullable TextLayoutResult text;
    /// Reserved gap around the centered label along the divider span.
    private float gap;

    /// Reports natural divider extent along inline or block axes.
    @Override
    public float intrinsic(DividerWidget c, IntrinsicKind kind, float crossExtent) {
        var tokens = tokens(c);
        var role = tokens.typography().labelSmall();
        @Nullable Boolean override = c.verticalOverride();
        boolean isVert = override == null ? c.environment().get(org.glavo.oruto.core.environment.Environment.WRITING_MODE).isVertical() : override;
        @Nullable String caption = c.label();
        boolean labeled = caption != null && !caption.isEmpty();
        boolean inlineKind = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        float block = labeled ? role.lineHeight() : 1f;
        float span = c.inset() * 2f + 24f;
        if (labeled) {
            @Nullable var shaped = label(c, caption, role);
            float textSpan = shaped == null ? caption.length() * 6f
                    : isVert ? shaped.extent().height() : shaped.extent().width();
            span += 16f + textSpan;
        }
        return inlineKind == isVert ? block : span;
    }

    /// Measures the divider honoring writing mode, inset, and optional `labelSmall` caption.
    @Override
    public LayoutMetrics measure(DividerWidget c, LayoutContext cx, BoxConstraints limits) {
        var tokens = tokens(c);
        var role = tokens.typography().labelSmall();
        @Nullable Boolean override = c.verticalOverride();
        vertical = override == null ? cx.writingMode().isVertical() : override;
        var mode = vertical
                ? (cx.writingMode().isVertical() ? cx.writingMode() : WritingMode.VERTICAL_LR)
                : WritingMode.HORIZONTAL_TB;
        @Nullable String caption = c.label();
        boolean labeled = caption != null && !caption.isEmpty();
        text = labeled ? c.shapeText(caption, role.fontWeight(), mode, role.fontSize(),
                role.lineHeight() / role.fontSize(), role.letterSpacing()) : null;
        float textSpan = !labeled ? 0f : text == null ? caption.length() * 6f
                : vertical ? text.extent().height() : text.extent().width();
        gap = labeled ? 16f + textSpan : 0f;
        float span = limits.maxInline(mode);
        if (!Float.isFinite(span)) span = gap + c.inset() * 2f + 24f;
        float block = labeled ? role.lineHeight() : 1f;
        var size = limits.constrain(vertical ? new Size(block, span) : new Size(span, block));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Paints a crisp `1dp` rule in `outlineVariant` (or `outline` in high contrast) with optional centered caption.
    @Override
    public void paint(DividerWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        Color ruleColor = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST
                ? colors.outline() : colors.outlineVariant();
        var rule = Brush.solid(ruleColor);
        float inset = c.inset();
        float span = vertical ? box.height() : box.width();
        float thickness = 1f;
        if (text == null) {
            float len = Math.max(0f, span - inset * 2f);
            if (len > 0f) {
                canvas.fillRect(vertical
                        ? new Rect(box.centerX() - thickness * 0.5f, box.y() + inset, thickness, len)
                        : new Rect(box.x() + inset, box.centerY() - thickness * 0.5f, len, thickness), rule);
            }
            return;
        }
        float halfLen = Math.max(0f, (span - gap) * 0.5f - inset);
        if (halfLen > 0f) {
            for (int i = 0; i < 2; i++) {
                float offset = inset + i * (halfLen + gap);
                canvas.fillRect(vertical
                        ? new Rect(box.centerX() - thickness * 0.5f, box.y() + offset, thickness, halfLen)
                        : new Rect(box.x() + offset, box.centerY() - thickness * 0.5f, halfLen, thickness), rule);
            }
        }
        var shaped = text;
        canvas.withClip(box, clip -> clip.drawGlyphRuns(shaped.glyphRuns(),
                box.centerX() - shaped.extent().width() * 0.5f,
                box.centerY() - shaped.extent().height() * 0.5f,
                Brush.solid(colors.onSurfaceVariant())));
    }
}
