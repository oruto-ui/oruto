package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.VirtualizationScope;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A vertical list of variable-height, keyed rows. Each source value must be an immutable snapshot.
/// Only rows in the overscanned window own mounts. Measurement corrections preserve the reading anchor.
@SuppressWarnings("exports")
@NotNullByDefault
public final class VirtualList<T> extends ContainerWidget implements ScrollableViewport, VirtualFocusHost, org.glavo.oruto.core.scene.OverlayPainter, org.glavo.oruto.core.input.HoverBoundary {
    /// Only the residual offset relative to the floating origin affects placed rows.
    @Override public double scrollTranslationY() { return localScrollOffset(); }

    /// This viewport scrolls vertically only.
    @Override public @Nullable ScrollPosition horizontalScrollPosition() { return null; }

    /// Logical vertical travel.
    private final AxisScrollPosition verticalPosition = new AxisScrollPosition(
            ScrollAxis.VERTICAL, () -> this.offset, () -> 0, () -> Math.max(0, contentExtent() - this.viewport),
            this::viewportHeight, this::contentExtent, this::scrollTo);

    /// Current vertical document position.
    @Override public ScrollPosition verticalScrollPosition() { return verticalPosition; }

    /// Binds an optional vertical controller for this viewport's lifetime.
    public VirtualList<T> controller(@Nullable ScrollController controller) {
        checkMutation();
        verticalPosition.controller(controller);
        return this;
    }

    /// Live row bindings survive reordering but never outlive a slot.
    @NotNullByDefault
    private record Row<T>(RowBinding<T> binding, Widget widget) {}

    /// Fenwick sums support logarithmic scroll seeks and incremental height corrections.
    @NotNullByDefault
    private static final class Heights {
        /// Source order including off-screen business keys.
        private final @Unmodifiable List<Object> keys;
        /// Stable key to current document index.
        private final @Unmodifiable Map<Object, Integer> positions;
        /// Estimated or measured height of each row.
        private final float[] extents;
        /// One-based tree of partial sums in logical units.
        private final double[] sums;

        /// Rebuilds in linear time on a new source snapshot, retaining measurements by key.
        <T> Heights(List<T> values, Function<? super T, ?> key, float estimate, @Nullable Heights old) {
            var order = new ArrayList<Object>(values.size());
            var byKey = HashMap.<Object, Integer>newHashMap(values.size());
            extents = new float[values.size()];
            sums = new double[values.size() + 1];
            for (int i = 0; i < values.size(); i++) {
                Object id = Objects.requireNonNull(key.apply(values.get(i)));
                if (byKey.put(id, i) != null) throw new IllegalArgumentException("Duplicate business key");
                order.add(id);
                @Nullable Integer prior = old == null ? null : old.positions.get(id);
                extents[i] = old == null || prior == null ? estimate : old.extents[prior];
                int slot = i + 1;
                sums[slot] += extents[i];
                int parent = slot + Integer.lowestOneBit(slot);
                if (parent < sums.length) sums[parent] += sums[slot];
            }
            keys = List.copyOf(order);
            positions = Map.copyOf(byKey);
        }

        /// Returns the logical top of a row or the end of the document for the trailing sentinel.
        double top(int index) {
            double sum = 0;
            for (int i = index; i > 0; i &= i - 1) sum += sums[i];
            return sum;
        }

        /// Finds the first row whose bottom is strictly beyond the supplied coordinate.
        int at(double coordinate) {
            int index = 0;
            for (int step = Integer.highestOneBit(extents.length); step != 0; step >>>= 1) {
                int next = index + step;
                if (next < sums.length && sums[next] <= coordinate) {
                    index = next;
                    coordinate -= sums[next];
                }
            }
            return index;
        }

        /// Updates one measured extent without walking the suffix.
        void measured(int index, float extent) {
            double delta = (double) extent - extents[index];
            if (delta == 0) return;
            extents[index] = extent;
            for (int i = index + 1; i < sums.length; i += Integer.lowestOneBit(i)) sums[i] += delta;
        }
    }

    /// Document source.
    private final ReadableSignal<List<T>> items;
    /// Keys must be unique in a document.
    private final Function<? super T, ?> key;
    /// Invoked once for each new visible slot.
    private final BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder;
    /// Initial logical height of unmeasured items.
    private final float estimate;
    /// Extra realization distance on each side of the viewport.
    private final float overscan;
    /// Upper bound on new mounts per commit.
    private final int budget;
    /// Preferred edge when the list changes.
    private final AnchorGravity gravity;
    /// Current document in list order.
    private @Unmodifiable List<T> values = List.of();
    /// Source identity corresponding to the current index.
    private @Nullable @Unmodifiable List<T> indexed;
    /// Height index, retained across scrolls.
    private Heights heights;
    /// Mounted rows in document order.
    private Map<Object, Row<T>> active = new LinkedHashMap<>();
    /// Absolute top of the viewport.
    private double offset;
    /// Floating origin shared by the current slots and scene projection.
    private double origin;
    /// Last measured viewport height.
    private float viewport;
    /// A user request supersedes automatic anchoring until layout.
    private boolean requested;
    /// An explicit key seek can precede the first mount.
    private @Nullable ScrollAnchor seek;
    /// Follow the tail while the reader remains there.
    private boolean pinned;

    /// Creates a list with the standard realization policy.
    public static <T> VirtualList<T> of(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                                         BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder,
                                         float estimatedItemExtent) {
        return new VirtualList<>(items, keyExtractor, builder, estimatedItemExtent);
    }

    /// Creates a start-anchored list with one estimated row of overscan and a budget of 32.
    public VirtualList(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                       float estimatedItemExtent) {
        this(items, keyExtractor, itemBuilder, estimatedItemExtent, estimatedItemExtent, 32, AnchorGravity.START);
    }

    /// Creates a list with a fixed realization budget and a logical overscan distance.
    public VirtualList(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                       float estimatedItemExtent, float overscanExtent, int maxRealizationsPerCommit,
                       AnchorGravity anchorGravity) {
        if (!Float.isFinite(estimatedItemExtent) || estimatedItemExtent <= 0
                || !Float.isFinite(overscanExtent) || overscanExtent < 0 || maxRealizationsPerCommit <= 0) {
            throw new IllegalArgumentException("Invalid virtual list extent or budget");
        }
        focusable(true);
        this.items = Objects.requireNonNull(items);
        key = Objects.requireNonNull(keyExtractor);
        builder = Objects.requireNonNull(itemBuilder);
        estimate = estimatedItemExtent;
        overscan = overscanExtent;
        budget = maxRealizationsPerCommit;
        gravity = Objects.requireNonNull(anchorGravity);
        pinned = gravity == AnchorGravity.END;
        heights = new Heights(values, key, estimate, null);
        onPointer(EventPhase.CAPTURING, bars::pointer);
        onPointer(EventPhase.AT_TARGET, bars::pointer);
        onPointer(EventPhase.AT_TARGET, this::onScroll);
        onPointer(EventPhase.BUBBLING, this::onScroll);
    }

    /// Consumes wheel and trackpad scrolling clamped to the virtualized content extent.
    private void onScroll(RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        if (event.action() != PointerAction.SCROLL || cx.isDefaultPrevented()) return;
        double maxScroll = Math.max(0d, contentExtent() - viewport);
        double next = Math.clamp(offset + event.scrollDeltaY(), 0d, maxScroll);
        if (next == offset) return;
        scrollTo(next);
        cx.preventDefault();
        cx.stopPropagation();
    }

    /// Viewport intrinsic contribution is decoupled from whichever rows are realized.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return 0;
    }

    /// Only viewport realization can change this list's slots.
    @Override
    public VirtualList<T> children(Widget... widgets) {
        checkMutation();
        throw new UnsupportedOperationException("Use the list's item source to change rows");
    }

    /// Current absolute logical scroll position, clamped to the document during layout.
    public double scrollOffset() {
        return offset;
    }

    /// Scene translation relative to the slot origin, preserving fractional scroll at large offsets.
    public double localScrollOffset() {
        return offset - origin;
    }

    /// Total height using estimates for rows not yet measured.
    public double contentExtent() {
        return heights.top(values.size());
    }

    /// Last measured logical viewport height.
    public float viewportHeight() {
        return viewport;
    }

    /// Current first visible key and intra-item reading offset, absent for an empty viewport.
    public @Nullable ScrollAnchor anchor() {
        int index = heights.at(offset);
        if (index == values.size() || viewport == 0) return null;
        return new ScrollAnchor(heights.keys.get(index), offset - heights.top(index), gravity);
    }

    /// Requests an absolute logical offset, bounded below by zero.
    public VirtualList<T> scrollTo(double next) {
        checkMutation();
        if (!Double.isFinite(next)) throw new IllegalArgumentException("Nonfinite scroll offset");
        requested = true;
        pinned = false;
        seek = null;
        offset = Math.max(0, next);
        verticalPosition.notifyMetricsChanged();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Moves by a logical distance.
    public VirtualList<T> scrollBy(double delta) {
        return scrollTo(offset + delta);
    }

    /// Mounted root of a row, if its index has already been realized.
    public @Nullable Widget realizedItem(int index) {
        for (var row : active.values()) {
            if (row.binding().index().peek() == index) return row.widget();
        }
        return null;
    }

    /// Requests the indexed row of the current source snapshot for the next realization pass.
    public boolean realizeItem(int index) {
        checkMutation();
        var snapshot = items.peek();
        if (index < 0 || index >= snapshot.size()) return false;
        scrollToKey(key.apply(snapshot.get(index)), 0);
        return true;
    }

    /// Seeks from the top of a stable item, including in a pending document replacement.
    public VirtualList<T> scrollToKey(Object businessKey, double intraItemOffsetDp) {
        checkMutation();
        var destination = new ScrollAnchor(businessKey, intraItemOffsetDp, gravity);
        var snapshot = items.peek();
        if (snapshot == indexed) {
            @Nullable Integer index = heights.positions.get(businessKey);
            if (index == null) throw new IllegalArgumentException("Unknown business key");
            scrollTo(heights.top(index) + intraItemOffsetDp);
        } else {
            boolean found = false;
            for (T value : snapshot) {
                if (businessKey.equals(key.apply(value))) {
                    found = true;
                    break;
                }
            }
            if (!found) throw new IllegalArgumentException("Unknown business key");
            scrollTo(0);
        }
        seek = destination;
        return this;
    }

    /// Subscribes for the lifetime of this mount.
    @Override
    protected void onMount() {
        verticalPosition.mount(runtime(), v -> {
            requested = true;
            pinned = false;
            seek = null;
            offset = Math.max(0, v);
        });
        watchLayout(items::get);
    }

    /// Applies retained row updates in phase three before measuring any slot.
    @Override
    protected void onReconcile() {
        var source = items.peek();
        var next = List.copyOf(source);
        @Nullable ScrollAnchor lock = requested || pinned ? null : anchor();
        heights = new Heights(next, key, estimate, heights);
        indexed = source;
        values = next;
        if (lock != null) restore(lock);
        Signal.batch(() -> {
            for (var entry : active.entrySet()) {
                @Nullable Integer index = heights.positions.get(entry.getKey());
                if (index == null) continue;
                var row = entry.getValue();
                updateRow(row.binding(), values.get(index), index);
            }
        });
    }

    /// Drops the old slot descriptions after their lifetimes have ended.
    @Override
    protected void onUnmount() {
        verticalPosition.unmount();
        bars.reset();
        active.clear();
        clearGenerated();
    }

    /// The viewport remains independent of changes to its estimated document height.
    @Override
    public boolean isViewportClipBoundary() {
        return true;
    }

    /// Row baselines are local to the scrolling content.
    @Override
    public boolean exportsDynamicBaseline() {
        return false;
    }

    /// Preserves a surviving business key. A deleted anchor leaves the offset unchanged.
    private void restore(ScrollAnchor lock) {
        @Nullable Integer index = heights.positions.get(lock.businessKey());
        if (index != null) offset = heights.top(index) + lock.intraItemOffsetDp();
    }

    /// Pins or clamps against the latest measured height.
    private void clamp() {
        double limit = Math.max(0, contentExtent() - viewport);
        offset = pinned ? limit : Math.clamp(offset, 0, limit);
    }

    /// First row intersecting the overscanned viewport.
    private int first() {
        return heights.at(Math.max(0, offset - overscan));
    }

    /// Exclusive upper bound of the overscanned viewport.
    private int end() {
        if (viewport == 0) return first();
        double bottom = offset + viewport + overscan;
        return bottom >= contentExtent() ? values.size() : heights.at(Math.nextDown(bottom)) + 1;
    }

    /// Allocates only missing mounts, prioritizing visible rows over leading overscan.
    private void realize(VirtualizationScope scope, int start, int end) {
        var next = new LinkedHashMap<Object, Row<T>>();
        int remaining = budget;
        int pivot = Math.clamp(heights.at(offset), start, end);
        int visible = end - pivot;
        var additions = new HashMap<Object, Row<T>>();
        for (int n = 0; n < end - start && remaining > 0; n++) {
            int i = n < visible ? pivot + n : pivot - 1 - (n - visible);
            Object id = heights.keys.get(i);
            if (active.containsKey(id)) continue;
            var binding = bindRow(values.get(i), i);
            additions.put(id, new Row<>(binding, builder.apply(binding.value(), binding.index())));
            remaining--;
        }
        for (int i = start; i < end; i++) {
            Object id = heights.keys.get(i);
            @Nullable Row<T> row = active.get(id);
            if (row == null) row = additions.get(id);
            if (row != null) next.put(id, row);
        }
        var slots = new Widget[next.size()];
        int n = 0;
        boolean changed = slots.length != children().size();
        for (var row : next.values()) {
            slots[n] = row.widget();
            changed |= n >= children().size() || children().get(n) != row.widget();
            n++;
        }
        if (changed) scope.slots(slots);
        active = next;
        var focusedRow = focusKey.value() == null ? null : active.get(focusKey.value());
        if (focusedRow != null) focusKey.realized(runtime(), focusedRow.widget());
    }

    /// Measures each row once. Any newly exposed rows are scheduled for the next commit.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var size = ScrollView.viewport(constraints);
        viewport = size.height();
        if (seek != null) restore(seek);
        seek = null;
        requested = false;
        clamp();
        @Nullable ScrollAnchor lock = pinned ? null : anchor();
        int start = first();
        int limit = end();
        runtime().withVirtualization(this, scope -> realize(scope, start, limit));
        var rowConstraints = new BoxConstraints(size.width(), size.width(), 0, Float.POSITIVE_INFINITY);
        for (var row : active.values()) {
            var metrics = cx.layout(row.widget(), rowConstraints, false);
            heights.measured(row.binding().index().peek(), metrics.height());
        }
        if (lock != null) restore(lock);
        clamp();
        pinned = gravity == AnchorGravity.END && offset >= contentExtent() - viewport;
        origin = Math.floor(offset * cx.scaleFactor()) / cx.scaleFactor();
        for (var row : active.values()) {
            double top = heights.top(row.binding().index().peek());
            cx.place(row.widget(), 0, (float) (top - origin));
        }
        if (start != first() || limit != end() || active.size() < limit - start) cx.requestNextLayout();
        verticalPosition.notifyMetricsChanged();
        return size;
    }

    /// A viewport is a recovery target, not an extra sequential stop.
    @Override public boolean isTabStop(@Nullable org.glavo.oruto.core.control.PartId part) { return false; }

    /// Resolves adjacent items even when no overscan is configured.
    @Override public boolean moveVirtualFocus(FocusDirection direction, FocusOrigin origin) {
        if (focusKey.value() == null || direction == FocusDirection.LEFT || direction == FocusDirection.RIGHT) return false;
        var index = heights.positions.get(focusKey.value());
        if (index == null) return false;
        int next = index + (direction == FocusDirection.DOWN ? 1 : -1);
        if (next < 0 || next >= values.size()) return false;
        Object id = heights.keys.get(next);
        var row = active.get(id);
        if (!focusKey.move(id, row == null ? null : row.widget(), origin)) return false;
        double top = heights.top(next);
        if (top < offset) scrollTo(top);
        else if (heights.top(next + 1) > offset + viewport) scrollTo(heights.top(next + 1) - viewport);
        return true;
    }

    /// Business identity of the focused slot.
    private final FocusKey focusKey = new FocusKey(this, child -> {
        for (var entry : active.entrySet()) {
            if (entry.getValue().widget() == child) return entry.getKey();
        }
        return null;
    });

    /// Scroll chrome stays in viewport coordinates.
    private final OverlayBars bars = new OverlayBars(this, this::runtime);

    /// Changes visual and pointer availability without affecting wheel scrolling.
    public VirtualList<T> scrollBarPolicy(ScrollBarPolicy policy) {
        checkMutation();
        bars.policy(policy);
        return this;
    }

    /// Current scrollbar visibility rule.
    public ScrollBarPolicy scrollBarPolicy() { return bars.policy; }

    /// Clears the highlight when the pointer leaves the entire viewport.
    @Override public void onHoverWithin(boolean inside) {
        if (!inside) bars.leave();
    }

    /// Paints above the translated children.
    @Override public void paintOverlay(org.glavo.oruto.scene.Canvas canvas, org.glavo.oruto.base.geometry.Rect bounds) {
        bars.paint(canvas, bounds);
    }
}
