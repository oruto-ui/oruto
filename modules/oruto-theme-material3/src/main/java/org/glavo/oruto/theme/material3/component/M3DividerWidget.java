package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 divider supporting full-bleed, asymmetric inset, middle-inset, vertical rules, and subheaders.
@NotNullByDefault
public final class M3DividerWidget extends Widget implements OverlayPainter {
    /// Explicit vertical orientation flag.
    private final boolean vertical;
    /// Logical leading inset in dp (mirrored automatically in RTL).
    private float startInset;
    /// Logical trailing inset in dp (mirrored automatically in RTL).
    private float endInset;
    /// Rule stroke thickness in dp (default `1dp`).
    private float thickness = 1f;
    /// Optional explicit color override (`null` reads `outlineVariant` / `outline`).
    private @Nullable Color color;
    /// Optional subheader text rendered below (horizontal) or beside (vertical) the rule.
    private @Nullable String subheader;
    /// Cached subheader layout engine.
    private final TextLayoutEngine textEngine = new TextLayoutEngine();
    /// Cached shaped subheader layout from the latest measure pass.
    private @Nullable TextLayoutResult subheaderLayout;
    /// Last measured rule offset relative to this widget's bounds.
    private float ruleOffset;

    /// Creates a divider oriented along the requested physical axis.
    public M3DividerWidget(boolean vertical) {
        this.vertical = vertical;
        focusable(false);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Creates a horizontal full-bleed MD3 divider.
    public static M3DividerWidget horizontal() {
        return new M3DividerWidget(false);
    }

    /// Creates a vertical full-bleed MD3 divider.
    public static M3DividerWidget vertical() {
        return new M3DividerWidget(true);
    }

    /// Sets asymmetric logical leading and trailing insets in dp.
    public M3DividerWidget insets(float startDp, float endDp) {
        checkMutation();
        startInset = Math.max(0f, startDp);
        endInset = Math.max(0f, endDp);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the rule thickness in dp.
    public M3DividerWidget thickness(float dp) {
        checkMutation();
        if (!(dp > 0f) || !Float.isFinite(dp)) throw new IllegalArgumentException("Invalid divider thickness");
        thickness = dp;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an optional explicit rule color override.
    public M3DividerWidget color(@Nullable Color override) {
        checkMutation();
        if (!Objects.equals(color, override)) {
            color = override;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Sets an optional MD3 `titleSmall` subheader caption rendered below/beside the rule.
    public M3DividerWidget subheader(@Nullable String label) {
        checkMutation();
        if (!Objects.equals(subheader, label)) {
            subheader = label;
            semanticName(label);
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.SEMANTICS);
        }
        return this;
    }

    /// Returns whether this divider is vertical.
    public boolean isVertical() { return vertical; }

    /// Returns the logical start inset in dp.
    public float startInset() { return startInset; }

    /// Returns the logical end inset in dp.
    public float endInset() { return endInset; }

    /// Returns the rule thickness in dp.
    public float thickness() { return thickness; }

    /// Returns the optional subheader caption.
    public @Nullable String subheader() { return subheader; }

    /// Exposes separator semantics.
    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.SEPARATOR;
    }

    /// Shapes the subheader using `titleSmall` from the active MD3 typography scale.
    private @Nullable TextLayoutResult shapeSubheader(WritingMode mode, float maxSpan) {
        if (subheader == null || subheader.isEmpty()) return null;
        var env = environment();
        if (!env.containsLocal(org.glavo.oruto.core.widgets.TextWidget.FONTS)) return null;
        var fonts = env.get(org.glavo.oruto.core.widgets.TextWidget.FONTS);
        var role = Material3Tokens.from(env).typography().titleSmall();
        var style = TextStyle.builder(fonts, role.fontSize())
                .variations(java.util.List.of(org.glavo.oruto.font.VariationSetting.weight(role.fontWeight())))
                .letterSpacing(role.letterSpacing())
                .lineHeightMultiplier(role.lineHeight() / role.fontSize())
                .build();
        var limits = new TextLayoutConstraints(
                Math.max(1f, maxSpan),
                vertical ? (mode.isVertical() ? mode : WritingMode.VERTICAL_LR) : WritingMode.HORIZONTAL_TB,
                env.get(Environment.TEXT_DIRECTION),
                TextAlign.START, 0, 1);
        return textEngine.layout(TextParagraph.of(subheader, style), limits);
    }

    /// Reports natural divider extent including any optional subheader.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inlineKind = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        boolean hasSubheader = subheader != null && !subheader.isEmpty();
        var role = Material3Tokens.from(environment()).typography().titleSmall();
        float block = hasSubheader ? thickness + 8f + role.lineHeight() + 4f : thickness;
        float span = startInset + endInset + 24f;
        if (hasSubheader) {
            span = Math.max(span, 16f + subheader.length() * role.fontSize() * 0.6f + 16f);
        }
        return inlineKind == vertical ? block : span;
    }

    /// Measures the rule and optional subheader across horizontal or vertical axes.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        boolean hasSubheader = subheader != null && !subheader.isEmpty();
        var role = Material3Tokens.from(environment()).typography().titleSmall();
        float maxSpan = vertical ? limits.maxHeight() : limits.maxWidth();
        if (!Float.isFinite(maxSpan)) maxSpan = startInset + endInset + 24f;
        subheaderLayout = hasSubheader ? shapeSubheader(cx.writingMode(), Math.max(1f, maxSpan - 32f)) : null;
        float subheaderBlock = hasSubheader
                ? (subheaderLayout == null ? role.lineHeight()
                : vertical ? subheaderLayout.extent().width() : subheaderLayout.extent().height())
                : 0f;
        float block = hasSubheader ? thickness + 8f + Math.max(role.lineHeight(), subheaderBlock) + 4f : thickness;
        ruleOffset = 0f;
        var size = limits.constrain(vertical ? new Size(block, maxSpan) : new Size(maxSpan, block));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Paints the rule with RTL-aware asymmetric insets and optional `titleSmall` subheader caption.
    @Override
    public void paintOverlay(Canvas canvas, Rect box) {
        if (box.isEmpty()) return;
        var env = environment();
        var tokens = Material3Tokens.from(env);
        var colors = tokens.colors();
        Color ruleColor = color != null ? color
                : Theme.from(env).appearance() == ThemeAppearance.HIGH_CONTRAST
                ? colors.outline() : colors.outlineVariant();
        boolean rtl = !vertical && env.get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float lead = rtl ? endInset : startInset;
        float trail = rtl ? startInset : endInset;
        float span = vertical ? box.height() : box.width();
        float len = Math.max(0f, span - lead - trail);
        if (len > 0f) {
            Rect ruleRect = vertical
                    ? new Rect(box.x() + ruleOffset, box.y() + lead, thickness, len)
                    : new Rect(box.x() + lead, box.y() + ruleOffset, len, thickness);
            canvas.fillRect(ruleRect, Brush.solid(ruleColor));
        }
        @Nullable var shaped = subheaderLayout;
        if (shaped != null) {
            float textStart = 16f;
            float x;
            float y;
            if (vertical) {
                x = box.x() + thickness + 8f;
                y = box.y() + textStart;
            } else {
                x = rtl ? box.maxX() - textStart - shaped.extent().width() : box.x() + textStart;
                y = box.y() + thickness + 8f;
            }
            canvas.withClip(box, clip -> clip.drawGlyphRuns(
                    shaped.glyphRuns(), x, y, Brush.solid(colors.onSurfaceVariant())));
        }
    }
}
