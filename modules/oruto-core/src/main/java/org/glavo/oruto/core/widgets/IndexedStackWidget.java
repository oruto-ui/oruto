package org.glavo.oruto.core.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Measures all children to maintain a stable maximum bounding box across index switches, while
/// painting, hit-testing, focusing, and exposing only the active index. Inactive children are
/// hibernated via {@link ActivityWidget} by default to preserve {@code StateOwner} with zero idle cost.
@NotNullByDefault
public final class IndexedStackWidget extends ContainerWidget {
    /// Reactive zero-based active child index.
    private final ReadableIntSignal indexSignal;
    /// Latest applied active index.
    private int activeIndex;
    /// Placement of children inside the shared stack bounds (horizontally mirrored in RTL).
    private Alignment alignment = Alignment.TOP_LEFT;
    /// Whether inactive children are wrapped in hibernating {@link ActivityWidget} boundaries.
    private boolean hibernateInactive = true;
    /// Logical child sources kept so {@link #hibernateInactive(boolean)} can re-wrap before mount.
    private @Unmodifiable List<Widget> logicalChildren = List.of();
    /// Cached active singleton list (or empty when out of range).
    private @Unmodifiable List<Widget> active = List.of();

    /// Creates an indexed stack controlled by {@code indexSignal}.
    private IndexedStackWidget(ReadableIntSignal indexSignal, List<? extends WidgetSource> children) {
        this.indexSignal = Objects.requireNonNull(indexSignal, "indexSignal");
        this.activeIndex = indexSignal.peek();
        if (!children.isEmpty()) {
            setChildrenInternal(children);
        }
    }

    /// Creates an indexed stack fixed at {@code index}.
    public static IndexedStackWidget of(int index, WidgetSource... children) {
        return new IndexedStackWidget(Signal.ofInt(index), List.of(children));
    }

    /// Creates a reactive indexed stack driven by {@code index}.
    public static IndexedStackWidget of(ReadableIntSignal index, List<? extends WidgetSource> children) {
        return new IndexedStackWidget(index, children);
    }

    /// Sets alignment of children inside the shared bounding box.
    public IndexedStackWidget alignment(Alignment value) {
        checkMutation();
        alignment = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Configures whether inactive children hibernate via {@link ActivityWidget} (default {@code true}).
    public IndexedStackWidget hibernateInactive(boolean enabled) {
        checkBeforeMount();
        if (hibernateInactive != enabled) {
            hibernateInactive = enabled;
            if (!logicalChildren.isEmpty()) {
                wrapAndStore(logicalChildren);
            }
        }
        return this;
    }

    /// Returns whether inactive children are hibernated.
    public boolean hibernatesInactive() {
        return hibernateInactive;
    }

    /// Returns the configured child alignment.
    public Alignment alignment() {
        return alignment;
    }

    /// Returns the current active index.
    public int activeIndex() {
        return activeIndex;
    }

    /// Replaces the ordered stack children.
    @Override
    public IndexedStackWidget children(WidgetSource... items) {
        return children(List.of(items));
    }

    /// Replaces the ordered stack children from a list snapshot.
    @Override
    public IndexedStackWidget children(List<? extends WidgetSource> items) {
        checkMutation();
        setChildrenInternal(items);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    private void setChildrenInternal(List<? extends WidgetSource> items) {
        var materialized = new ArrayList<Widget>(items.size());
        for (var item : items) materialized.add(item.materialize());
        logicalChildren = List.copyOf(materialized);
        wrapAndStore(logicalChildren);
    }

    private void wrapAndStore(List<Widget> raw) {
        var stored = new ArrayList<Widget>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            Widget child = raw.get(i);
            if (hibernateInactive) {
                var mode = (i == activeIndex) ? ActivityMode.VISIBLE : ActivityMode.HIDDEN;
                var slot = ActivityWidget.of(mode, child).measureWhenHidden(true);
                stored.add(slot);
            } else {
                stored.add(child);
            }
        }
        super.children(stored.toArray(Widget[]::new));
        syncActiveList();
    }

    private void syncModes() {
        if (hibernateInactive) {
            var all = children();
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i) instanceof ActivityWidget activity) {
                    activity.setModeInternal(i == activeIndex ? ActivityMode.VISIBLE : ActivityMode.HIDDEN);
                }
            }
        }
        syncActiveList();
    }

    private void syncActiveList() {
        var all = children();
        active = (activeIndex >= 0 && activeIndex < all.size())
                ? List.of(all.get(activeIndex))
                : List.of();
    }

    @Override
    protected void onMount() {
        super.onMount();
        activeIndex = indexSignal.peek();
        syncModes();
        watchLayoutChange(() -> {
            int next = indexSignal.get();
            if (next == activeIndex) return false;
            activeIndex = next;
            syncModes();
            return true;
        });
    }

    /// Exposes only the active child to paint, hit testing, focus traversal, and semantics.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return active;
    }

    /// Measures every child once (including hidden {@link ActivityWidget} slots) to hold the max footprint.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var all = children();
        if (all.isEmpty()) {
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }
        var loose = limits.loosen();
        var metrics = new LayoutMetrics[all.size()];
        float maxW = 0f;
        float maxH = 0f;
        for (int i = 0; i < all.size(); i++) {
            var m = cx.layout(all.get(i), loose, false);
            metrics[i] = m;
            maxW = Math.max(maxW, m.width());
            maxH = Math.max(maxH, m.height());
        }
        Size resolved = limits.constrain(new Size(maxW, maxH));
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float fx = rtl ? 1f - alignment.x : alignment.x;
        for (int i = 0; i < all.size(); i++) {
            var m = metrics[i];
            float dx = (resolved.width() - m.width()) * fx;
            float dy = (resolved.height() - m.height()) * alignment.y;
            cx.place(all.get(i), dx, dy);
        }
        return LayoutMetrics.of(resolved.width(), resolved.height());
    }

    /// Returns the maximum natural extent across all children so container bounds stay stable.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        float max = 0f;
        for (var child : children()) {
            max = Math.max(max, cx.intrinsic(child));
        }
        return max;
    }
}
