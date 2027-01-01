package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.DividerWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.label;
import static org.glavo.oruto.theme.material3.M3Drawing.tokens;

/// Material Design 3 skin for {@link DividerWidget} supporting asymmetric RTL-aware insets,
/// explicit thickness/color overrides, centered `labelSmall` captions, and `titleSmall` subheaders.
@NotNullByDefault
final class M3DividerSkin implements ControlSkin<DividerWidget> {
    /// Cached vertical orientation from the latest measure pass.
    private boolean vertical;
    /// Cached shaped centered label layout when the divider carries a caption.
    private @Nullable TextLayoutResult text;
    /// Cached shaped `titleSmall` subheader layout when present.
    private @Nullable TextLayoutResult subheaderLayout;
    /// Reserved gap around the centered label along the divider span.
    private float gap;

    /// Reports natural divider extent along inline or block axes.
    @Override
    public float intrinsic(DividerWidget c, IntrinsicKind kind, float crossExtent) {
        var tokens = tokens(c);
        @Nullable Boolean override = c.verticalOverride();
        boolean isVert = override == null
                ? c.environment().get(Environment.WRITING_MODE).isVertical() : override;
        @Nullable String subheader = c.subheader();
        boolean hasSubheader = subheader != null && !subheader.isEmpty();
        @Nullable String caption = c.label();
        boolean labeled = caption != null && !caption.isEmpty();
        boolean inlineKind = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        float thick = c.thickness();
        float span = c.startInset() + c.endInset() + 24f;
        float block;
        if (hasSubheader) {
            var subRole = tokens.typography().titleSmall();
            block = thick + 8f + subRole.lineHeight() + 4f;
            span = Math.max(span, 32f + subheader.length() * subRole.fontSize() * 0.6f);
        } else if (labeled) {
            var role = tokens.typography().labelSmall();
            @Nullable var shaped = label(c, caption, role);
            float textSpan = shaped == null ? caption.length() * 6f
                    : isVert ? shaped.extent().height() : shaped.extent().width();
            span += 16f + textSpan;
            block = role.lineHeight();
        } else {
            block = thick;
        }
        return inlineKind == isVert ? block : span;
    }

    /// Measures the divider honoring writing mode, asymmetric insets, thickness, and optional label/subheader.
    @Override
    public LayoutMetrics measure(DividerWidget c, LayoutContext cx, BoxConstraints limits) {
        var tokens = tokens(c);
        @Nullable Boolean override = c.verticalOverride();
        vertical = override == null ? cx.writingMode().isVertical() : override;
        var mode = vertical
                ? (cx.writingMode().isVertical() ? cx.writingMode() : WritingMode.VERTICAL_LR)
                : WritingMode.HORIZONTAL_TB;
        @Nullable String caption = c.label();
        boolean labeled = caption != null && !caption.isEmpty();
        @Nullable String subheader = c.subheader();
        boolean hasSubheader = subheader != null && !subheader.isEmpty();
        var labelRole = tokens.typography().labelSmall();
        text = labeled ? c.shapeText(caption, labelRole.fontWeight(), mode, labelRole.fontSize(),
                labelRole.lineHeight() / labelRole.fontSize(), labelRole.letterSpacing()) : null;
        float textSpan = !labeled ? 0f : text == null ? caption.length() * 6f
                : vertical ? text.extent().height() : text.extent().width();
        gap = labeled ? 16f + textSpan : 0f;
        float span = limits.maxInline(mode);
        float thick = c.thickness();
        if (!Float.isFinite(span)) {
            span = gap + c.startInset() + c.endInset() + 24f;
            if (hasSubheader) {
                var subRole = tokens.typography().titleSmall();
                span = Math.max(span, 32f + subheader.length() * subRole.fontSize() * 0.6f);
            }
        }
        float block;
        if (hasSubheader) {
            var subRole = tokens.typography().titleSmall();
            subheaderLayout = c.shapeText(subheader, subRole.fontWeight(), mode, subRole.fontSize(),
                    subRole.lineHeight() / subRole.fontSize(), subRole.letterSpacing());
            float subBlock = subheaderLayout == null ? subRole.lineHeight()
                    : vertical ? subheaderLayout.extent().width() : subheaderLayout.extent().height();
            block = thick + 8f + Math.max(subRole.lineHeight(), subBlock) + 4f;
        } else {
            subheaderLayout = null;
            block = labeled ? labelRole.lineHeight() : thick;
        }
        var size = limits.constrain(vertical ? new Size(block, span) : new Size(span, block));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Paints the rule in explicit color or `outlineVariant` (`outline` in high contrast), with optional label/subheader.
    @Override
    public void paint(DividerWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        Color ruleColor = c.color() != null ? c.color()
                : c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST
                ? colors.outline() : colors.outlineVariant();
        var rule = Brush.solid(ruleColor);
        boolean rtl = !vertical && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float lead = rtl ? c.endInset() : c.startInset();
        float trail = rtl ? c.startInset() : c.endInset();
        float span = vertical ? box.height() : box.width();
        float thick = c.thickness();

        @Nullable String subheader = c.subheader();
        if (subheader != null && !subheader.isEmpty()) {
            float len = Math.max(0f, span - lead - trail);
            if (len > 0f) {
                canvas.fillRect(vertical
                        ? new Rect(box.x(), box.y() + lead, thick, len)
                        : new Rect(box.x() + lead, box.y(), len, thick), rule);
            }
            @Nullable var shaped = subheaderLayout;
            if (shaped != null) {
                float textStart = 16f;
                float x = vertical ? box.x() + thick + 8f
                        : rtl ? box.maxX() - textStart - shaped.extent().width() : box.x() + textStart;
                float y = vertical ? box.y() + textStart : box.y() + thick + 8f;
                canvas.withClip(box, clip -> clip.drawGlyphRuns(
                        shaped.glyphRuns(), x, y, Brush.solid(colors.onSurfaceVariant())));
            }
            return;
        }

        if (text == null) {
            float len = Math.max(0f, span - lead - trail);
            if (len > 0f) {
                canvas.fillRect(vertical
                        ? new Rect(box.centerX() - thick * 0.5f, box.y() + lead, thick, len)
                        : new Rect(box.x() + lead, box.centerY() - thick * 0.5f, len, thick), rule);
            }
            return;
        }

        float halfLen = Math.max(0f, (span - lead - trail - gap) * 0.5f);
        if (halfLen > 0f) {
            for (int i = 0; i < 2; i++) {
                float offset = lead + i * (halfLen + gap);
                canvas.fillRect(vertical
                        ? new Rect(box.centerX() - thick * 0.5f, box.y() + offset, thick, halfLen)
                        : new Rect(box.x() + offset, box.centerY() - thick * 0.5f, halfLen, thick), rule);
            }
        }
        var shaped = text;
        float center = (lead + (span - trail)) * 0.5f;
        float tx = vertical ? box.centerX() - shaped.extent().width() * 0.5f
                : box.x() + center - shaped.extent().width() * 0.5f;
        float ty = vertical ? box.y() + center - shaped.extent().height() * 0.5f
                : box.centerY() - shaped.extent().height() * 0.5f;
        canvas.withClip(box, clip -> clip.drawGlyphRuns(
                shaped.glyphRuns(), tx, ty, Brush.solid(colors.onSurfaceVariant())));
    }
}
