package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.*;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.*;

/// A hairline separator along the inline axis or a fixed physical axis.
@NotNullByDefault
public final class DividerWidget extends ThemedControl<DividerWidget> {
    private final @Nullable Boolean vertical;
    private @Nullable String label;
    private float inset;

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

    /// Sets the start and end inset in logical pixels.
    public DividerWidget inset(float logicalPx) {
        checkMutation();
        inset = Math.max(0, logicalPx);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }
    /// Returns the explicit vertical orientation override, or {@code null} to follow writing mode.
    public @Nullable Boolean verticalOverride() { return vertical; }

    /// Returns the optional centered divider label.
    public @Nullable String label() { return label; }

    /// Returns the start and end inset in logical pixels.
    public float inset() { return inset; }

    @Override public SemanticRole semanticRole() { return SemanticRole.SEPARATOR; }
    @Override public @Nullable String semanticName() { return label; }

    @NotNullByDefault
    private static final class Skin implements ControlSkin<DividerWidget> {
        private boolean v;
        private @Nullable TextLayoutResult text;
        private float gap;

        @Override public LayoutMetrics measure(DividerWidget c, LayoutContext cx, BoxConstraints limits) {
            v = c.vertical == null ? cx.writingMode().isVertical() : c.vertical;
            var mode = v ? cx.writingMode().isVertical() ? cx.writingMode() : WritingMode.VERTICAL_LR
                    : WritingMode.HORIZONTAL_TB;
            boolean labeled = c.label != null && !c.label.isEmpty();
            text = labeled ? c.shape(c.label, 0, mode, c.theme().fontSize(ControlSize.S)) : null;
            gap = !labeled ? 0 : 16 + (text == null ? c.label.length() * 7f
                    : v ? text.extent().height() : text.extent().width());
            float span = limits.maxInline(mode);
            if (!Float.isFinite(span)) span = gap + c.inset * 2 + 24;
            float block = labeled ? c.theme().height(ControlSize.S) : 1;
            var size = limits.constrain(v ? new Size(block, span) : new Size(span, block));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public void paint(DividerWidget c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            var rule = Brush.solid(c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.borderSubtle());
            float len = Math.max(0, ((v ? box.height() : box.width()) - gap) / 2 - c.inset);
            float t = 1 / scale;
            if (len > 0) for (int i = 0; i < 2; i++) {
                float offset = c.inset + i * (len + gap);
                canvas.fillRect(v ? new Rect(box.centerX() - t / 2, box.y() + offset, t, len)
                        : new Rect(box.x() + offset, box.centerY() - t / 2, len, t), rule);
            }
            if (text != null) canvas.withClip(box, clip -> clip.drawGlyphRuns(text.glyphRuns(),
                    box.centerX() - text.extent().width() / 2, box.centerY() - text.extent().height() / 2,
                    Brush.solid(p.textSecondary())));
        }
    }
}
