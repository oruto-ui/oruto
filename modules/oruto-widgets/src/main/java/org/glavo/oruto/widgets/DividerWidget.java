package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A hairline or thick separator supporting asymmetric RTL-aware insets, explicit color,
/// centered split-rule labels, and section subheaders along the inline or a fixed physical axis.
@NotNullByDefault
public final class DividerWidget extends ThemedControl<DividerWidget> {
    private final @Nullable Boolean vertical;
    private @Nullable String label;
    private @Nullable String subheader;
    private float startInset;
    private float endInset;
    private float thickness = Float.NaN;
    private @Nullable Color color;

    private DividerWidget(@Nullable Boolean vertical) {
        super(new ControlBehavior<>() {}, new Skin());
        this.vertical = vertical;
        focusable(false);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    public static DividerWidget auto() { return new DividerWidget(null); }
    public static DividerWidget horizontal() { return new DividerWidget(false); }
    public static DividerWidget vertical() { return new DividerWidget(true); }

    /// Sets an optional centered label on the divider.
    public DividerWidget label(@Nullable String text) {
        checkMutation();
        label = text;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Sets an optional section subheader rendered below (horizontal) or beside (vertical) the rule.
    public DividerWidget subheader(@Nullable String text) {
        checkMutation();
        if (!Objects.equals(subheader, text)) {
            subheader = text;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.SEMANTICS);
        }
        return this;
    }

    /// Sets symmetric start and end insets in logical pixels.
    public DividerWidget inset(float logicalPx) {
        return insets(logicalPx, logicalPx);
    }

    /// Sets asymmetric logical leading and trailing insets (mirrored automatically in RTL horizontal layout).
    public DividerWidget insets(float startDp, float endDp) {
        checkMutation();
        startInset = Math.max(0f, startDp);
        endInset = Math.max(0f, endDp);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an explicit rule stroke thickness in logical units.
    public DividerWidget thickness(float dp) {
        checkMutation();
        if (!(dp > 0f) || !Float.isFinite(dp)) throw new IllegalArgumentException("Invalid divider thickness");
        thickness = dp;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an explicit rule color override, or {@code null} to use the active theme's divider color.
    public DividerWidget color(@Nullable Color override) {
        checkMutation();
        if (!Objects.equals(color, override)) {
            color = override;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the explicit vertical orientation override, or {@code null} to follow writing mode.
    public @Nullable Boolean verticalOverride() { return vertical; }

    /// Returns the optional centered divider label.
    public @Nullable String label() { return label; }

    /// Returns the optional section subheader caption.
    public @Nullable String subheader() { return subheader; }

    /// Returns the leading logical inset in dp.
    public float startInset() { return startInset; }

    /// Returns the trailing logical inset in dp.
    public float endInset() { return endInset; }

    /// Returns the leading inset in logical pixels (matches symmetric {@link #inset(float)} usage).
    public float inset() { return startInset; }

    /// Returns the resolved rule thickness in dp (defaults to {@code 1dp}).
    public float thickness() { return Float.isNaN(thickness) ? 1f : thickness; }

    /// Returns the explicit rule thickness in dp, or {@code Float.NaN} if using the skin default.
    public float explicitThickness() { return thickness; }

    /// Returns the optional explicit rule color override.
    public @Nullable Color color() { return color; }

    @Override public SemanticRole semanticRole() { return SemanticRole.SEPARATOR; }
    @Override public @Nullable String semanticName() { return label != null ? label : subheader; }

    @NotNullByDefault
    private static final class Skin implements ControlSkin<DividerWidget> {
        private boolean v;
        private @Nullable TextLayoutResult text;
        private @Nullable TextLayoutResult subheaderLayout;
        private float gap;

        @Override public LayoutMetrics measure(DividerWidget c, LayoutContext cx, BoxConstraints limits) {
            v = c.vertical == null ? cx.writingMode().isVertical() : c.vertical;
            var mode = v ? (cx.writingMode().isVertical() ? cx.writingMode() : WritingMode.VERTICAL_LR)
                    : WritingMode.HORIZONTAL_TB;
            boolean labeled = c.label != null && !c.label.isEmpty();
            boolean hasSubheader = c.subheader != null && !c.subheader.isEmpty();
            float fontSize = c.theme().fontSize(ControlSize.S);
            text = labeled ? c.shape(c.label, 0, mode, fontSize) : null;
            gap = !labeled ? 0f : 16f + (text == null ? c.label.length() * 7f
                    : v ? text.extent().height() : text.extent().width());
            float ruleThick = c.thickness();
            float span = limits.maxInline(mode);
            if (!Float.isFinite(span)) {
                span = gap + c.startInset + c.endInset + 24f;
                if (hasSubheader) span = Math.max(span, 32f + c.subheader.length() * fontSize * 0.6f);
            }
            subheaderLayout = hasSubheader
                    ? c.shapeText(c.subheader, 600, mode, fontSize, 1.35f, 0f)
                    : null;
            float block;
            if (hasSubheader) {
                float subBlock = subheaderLayout == null ? fontSize * 1.4f
                        : v ? subheaderLayout.extent().width() : subheaderLayout.extent().height();
                block = ruleThick + 8f + subBlock + 4f;
            } else if (labeled) {
                block = c.theme().height(ControlSize.S);
            } else {
                block = ruleThick;
            }
            var size = limits.constrain(v ? new Size(block, span) : new Size(span, block));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public void paint(DividerWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            var ruleColor = c.color != null ? c.color
                    : c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.borderSubtle();
            var rule = Brush.solid(ruleColor);
            boolean rtl = !v && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float lead = rtl ? c.endInset : c.startInset;
            float trail = rtl ? c.startInset : c.endInset;
            float span = v ? box.height() : box.width();
            float t = Float.isNaN(c.thickness) ? 1f / scale : c.thickness;

            if (c.subheader != null && !c.subheader.isEmpty()) {
                float len = Math.max(0f, span - lead - trail);
                if (len > 0f) {
                    canvas.fillRect(v
                            ? new Rect(box.x(), box.y() + lead, t, len)
                            : new Rect(box.x() + lead, box.y(), len, t), rule);
                }
                if (subheaderLayout != null) {
                    float textStart = 16f;
                    float x = v ? box.x() + t + 8f
                            : rtl ? box.maxX() - textStart - subheaderLayout.extent().width() : box.x() + textStart;
                    float y = v ? box.y() + textStart : box.y() + t + 8f;
                    canvas.withClip(box, clip -> clip.drawGlyphRuns(
                            subheaderLayout.glyphRuns(), x, y, Brush.solid(p.textSecondary())));
                }
                return;
            }

            if (text == null) {
                float len = Math.max(0f, span - lead - trail);
                if (len > 0f) {
                    canvas.fillRect(v
                            ? new Rect(box.centerX() - t * 0.5f, box.y() + lead, t, len)
                            : new Rect(box.x() + lead, box.centerY() - t * 0.5f, len, t), rule);
                }
                return;
            }

            float len = Math.max(0f, (span - lead - trail - gap) * 0.5f);
            if (len > 0f) {
                for (int i = 0; i < 2; i++) {
                    float offset = lead + i * (len + gap);
                    canvas.fillRect(v
                            ? new Rect(box.centerX() - t * 0.5f, box.y() + offset, t, len)
                            : new Rect(box.x() + offset, box.centerY() - t * 0.5f, len, t), rule);
                }
            }
            float center = (lead + (span - trail)) * 0.5f;
            float tx = v ? box.centerX() - text.extent().width() * 0.5f
                    : box.x() + center - text.extent().width() * 0.5f;
            float ty = v ? box.y() + center - text.extent().height() * 0.5f
                    : box.centerY() - text.extent().height() * 0.5f;
            canvas.withClip(box, clip -> clip.drawGlyphRuns(
                    text.glyphRuns(), tx, ty, Brush.solid(p.textSecondary())));
        }
    }
}
