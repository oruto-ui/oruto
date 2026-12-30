package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.*;
import org.jetbrains.annotations.NotNullByDefault;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.core.environment.Environment;

/// Flows children into aligned runs along a physical or logical axis.
@NotNullByDefault
public final class WrapWidget extends ContainerWidget {
    /// Preferred run direction.
    private FlexDirection direction = FlexDirection.INLINE;
    /// Item distribution within a run.
    private MainAxisAlignment main = MainAxisAlignment.START;
    /// Run distribution within the container.
    private MainAxisAlignment runs = MainAxisAlignment.START;
    /// Child alignment within a run.
    private CrossAxisAlignment cross = CrossAxisAlignment.START;
    /// Fixed item and run spacing.
    private float mainGap, crossGap;

    /// Creates an empty flow.
    private WrapWidget() {}

    /// Creates an empty flow.
    public static WrapWidget create() { return new WrapWidget(); }

    /// Flows children in source order.
    public static WrapWidget of(WidgetSource... items) { return create().children(items); }

    /// Replaces the ordered children.
    @Override public WrapWidget children(WidgetSource... items) { super.children(items); return this; }

    /// Takes a snapshot of the ordered children.
    @Override public WrapWidget children(List<? extends WidgetSource> items) { super.children(items); return this; }

    /// Chooses the main axis.
    public WrapWidget direction(FlexDirection value) {
        checkMutation();
        direction = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Aligns each run independently.
    public WrapWidget mainAxisAlignment(MainAxisAlignment value) {
        checkMutation();
        main = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Aligns items within each run.
    public WrapWidget crossAxisAlignment(CrossAxisAlignment value) {
        checkMutation();
        cross = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Distributes remaining cross space between runs.
    public WrapWidget runAlignment(MainAxisAlignment value) {
        checkMutation();
        runs = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets both gaps.
    public WrapWidget gap(float value) {
        checkMutation();
        mainGap = crossGap = AdaptiveLayout.extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets spacing between items.
    public WrapWidget mainAxisGap(float value) {
        checkMutation();
        mainGap = AdaptiveLayout.extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets spacing between runs.
    public WrapWidget crossAxisGap(float value) {
        checkMutation();
        crossGap = AdaptiveLayout.extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Whether the main axis runs from top to bottom.
    private boolean vertical(WritingMode mode) {
        return switch (direction) {
            case ROW -> false;
            case COLUMN -> true;
            case INLINE -> mode.isVertical();
            case BLOCK -> !mode.isVertical();
        };
    }

    /// Additional distributed spacing.
    private static float extra(MainAxisAlignment align, float free, int count) {
        return switch (align) {
            case SPACE_BETWEEN -> count > 1 ? free / (count - 1) : 0;
            case SPACE_AROUND -> free / count;
            case SPACE_EVENLY -> free / (count + 1);
            default -> 0;
        };
    }

    /// Leading space for a distribution.
    private static float lead(MainAxisAlignment align, float free, float extra) {
        return switch (align) {
            case CENTER -> free / 2;
            case END -> free;
            case SPACE_AROUND -> extra / 2;
            case SPACE_EVENLY -> extra;
            default -> 0;
        };
    }

    /// A run references a contiguous range of children.
    @NotNullByDefault
    private static final class Run {
        /// Exclusive end index.
        int end;
        /// Accumulated main and cross extents.
        float length, thickness;
        /// Baseline ascent and descent.
        float above, below;
    }

    /// Uses the trailing edge when a child has no matching baseline.
    private static float baseline(LayoutMetrics m, boolean vertical) {
        float value = vertical ? m.centralBaseline() : m.alphabeticBaseline();
        return Float.isNaN(value) ? (vertical ? m.width() : m.height()) : value;
    }

    /// Measures each item once. Stretch uses preferred extents to plan the final constraints.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var items = children();
        if (items.isEmpty()) return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        boolean v = vertical(cx.writingMode()), reverse = AdaptiveLayout.reverseX(this, cx.writingMode());
        boolean stretch = cross == CrossAxisAlignment.STRETCH;
        boolean alignBaseline = cross == CrossAxisAlignment.BASELINE && v == cx.writingMode().isVertical();
        float max = v ? limits.maxHeight() : limits.maxWidth();
        var loose = limits.loosen();
        var lines = new ArrayList<Run>();
        var line = new Run();
        lines.add(line);
        float longest = 0;
        for (int i = 0; i < items.size(); i++) {
            var child = items.get(i);
            float width, height, base = 0;
            if (stretch) {
                var hint = loose.constrain(cx.preferredSize(child));
                width = hint.width();
                height = hint.height();
            } else {
                var m = cx.layout(child, loose, alignBaseline);
                width = m.width();
                height = m.height();
                if (alignBaseline) base = baseline(m, v);
            }
            float length = v ? height : width, thickness = v ? width : height;
            if (i > 0 && line.length + mainGap + length > max) {
                line = new Run();
                lines.add(line);
            }
            line.length += (line.end == 0 ? 0 : mainGap) + length;
            line.end = i + 1;
            line.above = Math.max(line.above, base);
            line.below = Math.max(line.below, thickness - base);
            line.thickness = line.above + line.below;
            longest = Math.max(longest, line.length);
        }
        float total = crossGap * (lines.size() - 1);
        int start = 0;
        for (var run : lines) {
            if (stretch) {
                float h = run.thickness;
                var cell = h == 0 ? loose : v ? new BoxConstraints(h, h, 0, max) : new BoxConstraints(0, max, h, h);
                run.length = (run.end - start - 1) * mainGap;
                for (int i = start; i < run.end; i++) {
                    var m = cx.layout(items.get(i), cell);
                    run.length += v ? m.height() : m.width();
                    run.thickness = Math.max(run.thickness, v ? m.width() : m.height());
                }
                longest = Math.max(longest, run.length);
            }
            total += run.thickness;
            start = run.end;
        }
        var size = AdaptiveLayout.constrain(limits, v, longest, total);
        float space = Math.max(0, (v ? size.width() : size.height()) - total);
        float between = extra(runs, space, lines.size());
        float y = lead(runs, space, between);
        start = 0;
        for (var run : lines) {
            float free = Math.max(0, (v ? size.height() : size.width()) - run.length);
            float padding = extra(main, free, run.end - start);
            float x = lead(main, free, padding);
            for (int i = start; i < run.end; i++) {
                var child = items.get(i);
                var m = cx.metrics(child);
                float spare = run.thickness - (v ? m.width() : m.height());
                float offset = switch (cross) {
                    case END -> spare;
                    case CENTER -> spare / 2;
                    case BASELINE -> alignBaseline ? run.above - baseline(m, v) : 0;
                    default -> 0;
                };
                AdaptiveLayout.place(cx, child, size, v, reverse, x, y + offset);
                x += (v ? m.height() : m.width()) + mainGap + padding;
            }
            start = run.end;
            y += run.thickness + crossGap + between;
        }
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Run thickness depends on each item's orthogonal length.
    @Override public boolean needsIntrinsicLineBreaks(IntrinsicKind kind) {
        var mode = environment().get(Environment.WRITING_MODE);
        return AdaptiveLayout.inline(kind) != (vertical(mode) == mode.isVertical());
    }

    /// Computes unwrapped length, minimum item length or wrapped cross extent.
    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float limit) {
        boolean along = AdaptiveLayout.inline(kind) == (vertical(cx.writingMode()) == cx.writingMode().isVertical());
        boolean min = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MIN_BLOCK;
        float total = 0, length = 0, largest = 0;
        boolean first = true;
        for (var child : children()) {
            float value = cx.intrinsic(child);
            if (along) total += value + (first ? 0 : mainGap);
            else if (Float.isFinite(limit)) {
                float next = Math.min(limit, cx.lineExtent(child));
                if (!first && length + mainGap + next > limit) {
                    total += largest + crossGap;
                    largest = length = 0;
                    first = true;
                }
                length += next + (first ? 0 : mainGap);
            }
            largest = Math.max(largest, value);
            first = false;
        }
        return along ? min ? largest : total : total + largest;
    }
}
