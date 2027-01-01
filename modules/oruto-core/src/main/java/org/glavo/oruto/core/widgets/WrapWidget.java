package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.layout.*;
import org.jetbrains.annotations.NotNullByDefault;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.IntFunction;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.core.environment.Environment;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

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
    /// Maximum run count ({@link Integer#MAX_VALUE} when unlimited).
    private int maxLines = Integer.MAX_VALUE;
    /// Optional persistent overflow widget builder receiving the reactive hidden item count.
    private @Nullable Function<ReadableIntSignal, ? extends WidgetSpec> overflowBuilder;
    /// Reactive hidden item count exposed to {@link #overflowChild}.
    private final IntSignal hiddenCount = Signal.ofInt(0);
    /// Persistent mounted overflow widget, or {@code null} when no overflow builder is attached.
    private @Nullable Widget overflowChild;
    /// Ordered logical item children excluding {@link #overflowChild}.
    private @Unmodifiable List<Widget> logicalItems = List.of();
    /// Cached active children list updated during layout or child replacement.
    private @Unmodifiable List<Widget> activeCache = List.of();
    /// Number of logical items currently visible (not clipped by {@link #maxLines}).
    private int visibleItemCount;
    /// Whether {@link #overflowChild} is currently shown.
    private boolean overflowVisible;

    /// Creates an empty flow.
    private WrapWidget() {}

    /// Creates an empty flow.
    public static WrapWidget create() { return new WrapWidget(); }

    /// Flows children in source order.
    public static WrapWidget of(WidgetSource... items) { return create().children(items); }

    /// Replaces the ordered children.
    @Override public WrapWidget children(WidgetSource... items) { return children(List.of(items)); }

    /// Takes a snapshot of the ordered children.
    @Override public WrapWidget children(List<? extends WidgetSource> items) {
        checkMutation();
        var materialized = new ArrayList<Widget>(items.size());
        for (var item : items) materialized.add(item.materialize());
        logicalItems = List.copyOf(materialized);
        syncStoredChildren();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Limits wrapped runs to {@code lines} (`<= 0` or {@link Integer#MAX_VALUE} means unlimited).
    public WrapWidget maxLines(int lines) {
        checkMutation();
        maxLines = lines <= 0 ? Integer.MAX_VALUE : lines;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the configured maximum run count ({@link Integer#MAX_VALUE} when unlimited).
    public int maxLines() {
        return maxLines;
    }

    /// Attaches a persistent overflow widget builder receiving the reactive hidden item count.
    public WrapWidget overflow(@Nullable Function<ReadableIntSignal, ? extends WidgetSpec> builder) {
        checkBeforeMount();
        overflowBuilder = builder;
        overflowChild = builder == null
                ? null
                : Objects.requireNonNull(builder.apply(hiddenCount), "overflowWidget").materialize();
        syncStoredChildren();
        return this;
    }

    /// Convenience helper attaching a text overflow label formatted from the hidden item count.
    public WrapWidget overflowLabel(IntFunction<String> formatter) {
        Objects.requireNonNull(formatter, "formatter");
        return overflow(count -> Text.of(Signal.computed(() -> formatter.apply(count.get()))));
    }

    /// Reactive count of logical items currently clipped beyond {@link #maxLines()}.
    public ReadableIntSignal hiddenCount() {
        return hiddenCount;
    }

    /// Number of logical items visible after the most recent layout pass.
    public int visibleItemCount() {
        return visibleItemCount;
    }

    private void syncStoredChildren() {
        if (overflowChild == null) {
            super.children(logicalItems.toArray(Widget[]::new));
        } else {
            var stored = new Widget[logicalItems.size() + 1];
            for (int i = 0; i < logicalItems.size(); i++) stored[i] = logicalItems.get(i);
            stored[logicalItems.size()] = overflowChild;
            super.children(stored);
        }
        visibleItemCount = logicalItems.size();
        overflowVisible = false;
        activeCache = logicalItems;
    }

    private void updateActiveState(int nextVisible, boolean nextOverflowVisible) {
        int nextHidden = Math.max(0, logicalItems.size() - nextVisible);
        if (nextVisible != visibleItemCount || nextOverflowVisible != overflowVisible) {
            visibleItemCount = nextVisible;
            overflowVisible = nextOverflowVisible;
            if (nextVisible == logicalItems.size() && !nextOverflowVisible) {
                activeCache = logicalItems;
            } else {
                var list = new ArrayList<Widget>(nextVisible + (nextOverflowVisible ? 1 : 0));
                for (int i = 0; i < nextVisible; i++) list.add(logicalItems.get(i));
                if (nextOverflowVisible && overflowChild != null) list.add(overflowChild);
                activeCache = List.copyOf(list);
            }
        }
        if (hiddenCount.peek() != nextHidden && isMounted()) {
            final int committed = nextHidden;
            runtime().scheduleAfterCommit(() -> {
                if (isMounted()) hiddenCount.set(committed);
            });
        }
    }

    /// Excludes items clipped by {@link #maxLines()} and hides the overflow widget when nothing overflows.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return activeCache;
    }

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

    /// A run references a contiguous range of logical children and optionally the overflow widget.
    @NotNullByDefault
    private static final class Run {
        /// Inclusive start and exclusive end indices into {@link #logicalItems}.
        final int start;
        int end;
        /// Whether this run includes {@link #overflowChild} after the logical items.
        boolean hasOverflow;
        /// Accumulated main and cross extents.
        float length, thickness;
        /// Baseline ascent and descent.
        float above, below;

        Run(int start) {
            this.start = start;
            this.end = start;
        }
    }

    /// Uses the trailing edge when a child has no matching baseline.
    private static float baseline(LayoutMetrics m, boolean vertical) {
        float value = vertical ? m.centralBaseline() : m.alphabeticBaseline();
        return Float.isNaN(value) ? (vertical ? m.width() : m.height()) : value;
    }

    /// Measures each visible item at most once. Stretch and final-run overflow planning use preferred extents.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var items = logicalItems;
        if (items.isEmpty()) {
            updateActiveState(0, false);
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }
        boolean v = vertical(cx.writingMode()), reverse = AdaptiveLayout.reverseX(this, cx.writingMode());
        boolean stretch = cross == CrossAxisAlignment.STRETCH;
        boolean alignBaseline = cross == CrossAxisAlignment.BASELINE && v == cx.writingMode().isVertical();
        float max = v ? limits.maxHeight() : limits.maxWidth();
        var loose = limits.loosen();
        var lines = new ArrayList<Run>();
        var line = new Run(0);
        lines.add(line);
        float longest = 0;
        int visibleEnd = items.size();
        boolean showOverflow = false;
        int i = 0;
        while (i < items.size()) {
            boolean onFinalRun = maxLines < Integer.MAX_VALUE && lines.size() == maxLines;
            if (onFinalRun && overflowChild != null && line.end == line.start) {
                // Plan the final run from preferred extents before laying out any item on it once.
                float probeLen = 0f;
                boolean allFit = true;
                for (int j = i; j < items.size(); j++) {
                    var hint = loose.constrain(cx.preferredSize(items.get(j)));
                    float itemLen = v ? hint.height() : hint.width();
                    float nextLen = probeLen + (j == i ? 0f : mainGap) + itemLen;
                    if (j > i && nextLen > max) {
                        allFit = false;
                        break;
                    }
                    if (j == i && itemLen > max && items.size() - i > 1) {
                        allFit = false;
                        break;
                    }
                    probeLen = nextLen;
                }
                if (!allFit) {
                    var ovHint = loose.constrain(cx.preferredSize(overflowChild));
                    float ovLen = v ? ovHint.height() : ovHint.width();
                    float curLen = 0f;
                    int fitEnd = i;
                    while (fitEnd < items.size() - 1) {
                        var hint = loose.constrain(cx.preferredSize(items.get(fitEnd)));
                        float itemLen = v ? hint.height() : hint.width();
                        float needed = curLen + (fitEnd == i ? 0f : mainGap) + itemLen + mainGap + ovLen;
                        if (needed > max) break;
                        curLen += (fitEnd == i ? 0f : mainGap) + itemLen;
                        fitEnd++;
                    }
                    for (int j = i; j < fitEnd; j++) {
                        var child = items.get(j);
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
                        line.length += (line.end == line.start ? 0 : mainGap) + length;
                        line.end = j + 1;
                        line.above = Math.max(line.above, base);
                        line.below = Math.max(line.below, thickness - base);
                        line.thickness = line.above + line.below;
                    }
                    float ovW, ovH, ovBase = 0;
                    if (stretch) {
                        ovW = ovHint.width();
                        ovH = ovHint.height();
                    } else {
                        var om = cx.layout(overflowChild, loose, alignBaseline);
                        ovW = om.width();
                        ovH = om.height();
                        if (alignBaseline) ovBase = baseline(om, v);
                    }
                    float ovActualLen = v ? ovH : ovW;
                    float ovThickness = v ? ovW : ovH;
                    line.length += (line.end == line.start ? 0 : mainGap) + ovActualLen;
                    line.hasOverflow = true;
                    line.above = Math.max(line.above, ovBase);
                    line.below = Math.max(line.below, ovThickness - ovBase);
                    line.thickness = line.above + line.below;
                    longest = Math.max(longest, line.length);
                    visibleEnd = fitEnd;
                    showOverflow = true;
                    break;
                }
            }

            var child = items.get(i);
            float width, height, base = 0;
            if (overflowChild != null && maxLines < Integer.MAX_VALUE
                    && lines.size() == maxLines - 1 && line.end > line.start) {
                var hint = loose.constrain(cx.preferredSize(child));
                float hintLen = v ? hint.height() : hint.width();
                if (line.length + mainGap + hintLen > max) {
                    line = new Run(i);
                    lines.add(line);
                    continue;
                }
            }
            if (onFinalRun && overflowChild == null && line.end > line.start) {
                var hint = loose.constrain(cx.preferredSize(child));
                float hintLen = v ? hint.height() : hint.width();
                if (line.length + mainGap + hintLen > max) {
                    visibleEnd = i;
                    break;
                }
            }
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
            if (line.end > line.start && line.length + mainGap + length > max) {
                if (lines.size() >= maxLines) {
                    visibleEnd = i;
                    break;
                }
                line = new Run(i);
                lines.add(line);
            }
            line.length += (line.end == line.start ? 0 : mainGap) + length;
            line.end = i + 1;
            line.above = Math.max(line.above, base);
            line.below = Math.max(line.below, thickness - base);
            line.thickness = line.above + line.below;
            longest = Math.max(longest, line.length);
            i++;
        }
        float total = crossGap * (lines.size() - 1);
        for (var run : lines) {
            if (stretch) {
                float h = run.thickness;
                var cell = h == 0 ? loose : v ? new BoxConstraints(h, h, 0, max) : new BoxConstraints(0, max, h, h);
                int count = (run.end - run.start) + (run.hasOverflow ? 1 : 0);
                run.length = count > 1 ? (count - 1) * mainGap : 0;
                for (int j = run.start; j < run.end; j++) {
                    var m = cx.layout(items.get(j), cell);
                    run.length += v ? m.height() : m.width();
                    run.thickness = Math.max(run.thickness, v ? m.width() : m.height());
                }
                if (run.hasOverflow && overflowChild != null) {
                    var om = cx.layout(overflowChild, cell);
                    run.length += v ? om.height() : om.width();
                    run.thickness = Math.max(run.thickness, v ? om.width() : om.height());
                }
                longest = Math.max(longest, run.length);
            }
            total += run.thickness;
        }
        var size = AdaptiveLayout.constrain(limits, v, longest, total);
        float space = Math.max(0, (v ? size.width() : size.height()) - total);
        float between = extra(runs, space, lines.size());
        float y = lead(runs, space, between);
        for (var run : lines) {
            int count = (run.end - run.start) + (run.hasOverflow ? 1 : 0);
            float free = Math.max(0, (v ? size.height() : size.width()) - run.length);
            float padding = extra(main, free, count);
            float x = lead(main, free, padding);
            for (int j = run.start; j < run.end; j++) {
                var child = items.get(j);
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
            if (run.hasOverflow && overflowChild != null) {
                var om = cx.metrics(overflowChild);
                float spare = run.thickness - (v ? om.width() : om.height());
                float offset = switch (cross) {
                    case END -> spare;
                    case CENTER -> spare / 2;
                    case BASELINE -> alignBaseline ? run.above - baseline(om, v) : 0;
                    default -> 0;
                };
                AdaptiveLayout.place(cx, overflowChild, size, v, reverse, x, y + offset);
            }
            y += run.thickness + crossGap + between;
        }
        updateActiveState(visibleEnd, showOverflow);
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
        int runCount = 1;
        for (var child : logicalItems) {
            float value = cx.intrinsic(child);
            if (along) total += value + (first ? 0 : mainGap);
            else if (Float.isFinite(limit)) {
                float next = Math.min(limit, cx.lineExtent(child));
                if (!first && length + mainGap + next > limit) {
                    if (runCount >= maxLines) break;
                    total += largest + crossGap;
                    largest = length = 0;
                    first = true;
                    runCount++;
                }
                length += next + (first ? 0 : mainGap);
            }
            largest = Math.max(largest, value);
            first = false;
        }
        return along ? min ? largest : total : total + largest;
    }
}
