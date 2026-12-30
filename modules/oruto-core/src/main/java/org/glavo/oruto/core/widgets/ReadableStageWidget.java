package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Centers horizontal reading content and preserves natural block flow in vertical text.
@NotNullByDefault
public final class ReadableStageWidget extends ContainerWidget {
    /// Horizontal reading limit excluding padding.
    private final float maxWidth;
    /// Compact width threshold.
    private float breakpoint = 600;
    /// Compact inline and block margins.
    private float compactInline = 16, compactBlock = 14;
    /// Wide inline and block margins.
    private float wideInline = 28, wideBlock = 22;
    /// Explicit margin selection.
    private @Nullable Boolean compact;

    /// Wraps reading content.
    private ReadableStageWidget(float maxWidth, Widget child) {
        this.maxWidth = AdaptiveLayout.positive(maxWidth);
        children(child);
    }

    /// Creates a stage with adaptive margins.
    public static ReadableStageWidget of(float maxWidth, Widget child) { return new ReadableStageWidget(maxWidth, child); }

    /// Changes the physical width threshold.
    public ReadableStageWidget compactBreakpoint(float width) {
        checkMutation();
        breakpoint = AdaptiveLayout.extent(width);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets compact logical padding.
    public ReadableStageWidget compactPadding(float inline, float block) {
        checkMutation();
        compactInline = AdaptiveLayout.extent(inline);
        compactBlock = AdaptiveLayout.extent(block);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets wide logical padding.
    public ReadableStageWidget widePadding(float inline, float block) {
        checkMutation();
        wideInline = AdaptiveLayout.extent(inline);
        wideBlock = AdaptiveLayout.extent(block);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Overrides automatic margin selection.
    public ReadableStageWidget compact(boolean enabled) {
        checkMutation();
        compact = enabled;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Selects margins using physical width.
    private boolean small(float width) { return compact != null ? compact : width < breakpoint; }

    /// Gives the child a bounded inline extent and natural block size.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var child = children().getFirst();
        var mode = cx.writingMode();
        boolean vertical = mode.isVertical(), small = small(limits.maxWidth());
        float a = small ? compactInline : wideInline, b = small ? compactBlock : wideBlock;
        float available = Math.max(0, limits.maxInline(mode) - 2 * a);
        float inline = vertical ? available : Math.min(maxWidth, available);
        var m = cx.layout(child, BoxConstraints.fromLogical(mode, Float.isFinite(inline) ? inline : 0,
                inline, 0, Math.max(0, limits.maxBlock(mode) - 2 * b)));
        var size = AdaptiveLayout.constrain(limits, vertical, m.inlineSize(mode) + 2 * a, m.blockSize(mode) + 2 * b);
        float start = vertical ? a : Math.max(0, (size.width() - m.width()) / 2);
        AdaptiveLayout.place(cx, child, size, vertical, AdaptiveLayout.reverseX(this, mode), start, b);
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Adds logical margins and limits the preferred reading width.
    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float cross) {
        boolean inline = AdaptiveLayout.inline(kind);
        float content = cx.intrinsic(children().getFirst());
        if (inline && !cx.writingMode().isVertical()) content = Math.min(content, maxWidth);
        boolean small = small(inline != cx.writingMode().isVertical() ? content + 2 * compactInline : cross);
        return content + 2 * (inline ? (small ? compactInline : wideInline) : (small ? compactBlock : wideBlock));
    }
}
