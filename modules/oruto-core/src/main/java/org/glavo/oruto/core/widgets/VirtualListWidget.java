package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.scroll.VirtualPrefetchController;
import org.glavo.oruto.core.scroll.VirtualPrefetchPolicy;
import org.glavo.oruto.core.scroll.VirtualPrefetchStats;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.VirtualizationScope;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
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
import java.time.Duration;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDelta;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.BringIntoViewEvent;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.scroll.BringIntoViewParticipant;
import org.glavo.oruto.core.scroll.ScrollBehavior;
import org.glavo.oruto.core.scroll.ScrollDriver;
import org.glavo.oruto.core.scroll.ScrollMetrics;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.scroll.ScrollSnapPolicy;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.scroll.VariableExtentIndex;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A vertical list of variable-height, keyed rows. Each source value must be an immutable snapshot.
/// Only rows in the overscanned window own mounts. Measurement corrections preserve the reading anchor.
@NotNullByDefault
public final class VirtualListWidget<T> extends ContainerWidget implements ScrollableViewport, BringIntoViewParticipant, VirtualFocusHost, org.glavo.oruto.core.scene.OverlayPainter, org.glavo.oruto.core.input.HoverBoundary {
    /// Only the residual offset relative to the floating origin affects placed rows.
    @Override public double scrollTranslationY() { return localScrollOffset() + driver.overscrollY(); }

    /// This viewport scrolls vertically only.
    @Override public @Nullable ScrollPosition horizontalScrollPosition() { return null; }

    /// Logical vertical travel.
    private final AxisScrollPosition verticalPosition = new AxisScrollPosition(
            ScrollAxis.VERTICAL, () -> this.offset, () -> 0, () -> Math.max(0, contentExtent() - this.viewport),
            this::viewportHeight, this::contentExtent, this::scrollTo).bindOwner(this);

    /// Current vertical document position.
    @Override public ScrollPosition verticalScrollPosition() { return verticalPosition; }

    /// Binds an optional vertical controller for this viewport's lifetime.
    public VirtualListWidget<T> controller(@Nullable ScrollController controller) {
        checkMutation();
        verticalPosition.controller(controller);
        return this;
    }

    /// Live row bindings survive reordering but never outlive a slot.
    @NotNullByDefault
    private record Row<T>(RowBinding<T> binding, Widget widget) {}

    /// Document source.
    private final ReadableSignal<List<T>> items;
    /// Optional incremental delta source enabling O(k log N) tail appends and targeted row updates.
    private final @Nullable ListDeltaSource<T> deltaSource;
    /// Revision last applied from {@link #deltaSource}, or -1 before the first sync.
    private long lastAppliedRevision = -1L;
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
    private VariableExtentIndex extents = VariableExtentIndex.EMPTY;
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
    public static <T> VirtualListWidget<T> of(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                                         BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder,
                                         float estimatedItemExtent) {
        return new VirtualListWidget<>(items, keyExtractor, builder, estimatedItemExtent);
    }

    /// Creates a list backed by an incremental {@link ListDeltaSource}.
    public static <T> VirtualListWidget<T> of(ListDeltaSource<T> source, Function<? super T, ?> keyExtractor,
                                         BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder,
                                         float estimatedItemExtent) {
        Objects.requireNonNull(source, "source");
        return new VirtualListWidget<>(source.itemsSignal(), source, keyExtractor, builder,
                estimatedItemExtent, estimatedItemExtent, 32, AnchorGravity.START);
    }

    /// Creates a list backed by an incremental {@link ListDeltaSource} with explicit overscan,
    /// realization budget, and anchor gravity.
    public static <T> VirtualListWidget<T> of(ListDeltaSource<T> source, Function<? super T, ?> keyExtractor,
                                         BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder,
                                         float estimatedItemExtent, float overscanExtent,
                                         int maxRealizationsPerCommit, AnchorGravity anchorGravity) {
        Objects.requireNonNull(source, "source");
        return new VirtualListWidget<>(source.itemsSignal(), source, keyExtractor, builder,
                estimatedItemExtent, overscanExtent, maxRealizationsPerCommit, anchorGravity);
    }

    /// Creates a start-anchored list with one estimated row of overscan and a budget of 32.
    public VirtualListWidget(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                       float estimatedItemExtent) {
        this(items, null, keyExtractor, itemBuilder, estimatedItemExtent, estimatedItemExtent, 32, AnchorGravity.START);
    }

    /// Creates a list with a fixed realization budget and a logical overscan distance.
    public VirtualListWidget(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                       float estimatedItemExtent, float overscanExtent, int maxRealizationsPerCommit,
                       AnchorGravity anchorGravity) {
        this(items, null, keyExtractor, itemBuilder, estimatedItemExtent, overscanExtent,
                maxRealizationsPerCommit, anchorGravity);
    }

    /// Full constructor supporting an optional incremental {@link ListDeltaSource}.
    private VirtualListWidget(ReadableSignal<List<T>> items, @Nullable ListDeltaSource<T> deltaSource,
                              Function<? super T, ?> keyExtractor,
                              BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                              float estimatedItemExtent, float overscanExtent, int maxRealizationsPerCommit,
                              AnchorGravity anchorGravity) {
        if (!Float.isFinite(estimatedItemExtent) || estimatedItemExtent <= 0
                || !Float.isFinite(overscanExtent) || overscanExtent < 0 || maxRealizationsPerCommit <= 0) {
            throw new IllegalArgumentException("Invalid virtual list extent or budget");
        }
        transactionPolicy(TransactionPolicy.IGNORE_IMPLICIT);
        focusable(true);
        this.items = Objects.requireNonNull(items);
        this.deltaSource = deltaSource;
        key = Objects.requireNonNull(keyExtractor);
        builder = Objects.requireNonNull(itemBuilder);
        estimate = estimatedItemExtent;
        overscan = overscanExtent;
        budget = maxRealizationsPerCommit;
        gravity = Objects.requireNonNull(anchorGravity);
        pinned = gravity == AnchorGravity.END;
        driver = new ScrollDriver(this, DirtyDomain.LAYOUT, () -> 0, bars::isDragging,
                () -> ScrollSnapPolicy.NONE, this::verticalStops, this::scrollOne, (x, y) -> setOffset(y));
        verticalPosition.bindDriver(driver::overscrollY, this::animateTo);
        onPointer(EventPhase.CAPTURING, bars::pointer);
        onPointer(EventPhase.AT_TARGET, bars::pointer);
    }

    /// Vertical motion updates row realization only for logical travel.
    private final ScrollDriver driver;
    /// Alignment used by the item stop policy.
    private ScrollSnapAlign snapAlign = ScrollSnapAlign.NONE;
    /// Whether gestures may advance by at most one item.
    private boolean scrollOne;
    /// Stop lookup against the current height index.
    private final ScrollSnapPolicy itemStops = ScrollSnapPolicy.stops(this::itemStop);

    /// Selects explicit stops or the current row alignment.
    private ScrollSnapPolicy verticalStops() {
        if (snapPolicy != null) return snapPolicy;
        return snapAlign == ScrollSnapAlign.NONE ? ScrollSnapPolicy.NONE : itemStops;
    }

    /// Finds the two bracketing row stops in logarithmic time.
    private double itemStop(ScrollMetrics metrics, double reference, int direction) {
        double fraction = switch (snapAlign) {
            case CENTER -> 0.5;
            case END -> 1;
            default -> 0;
        };
        return extents.findSnapStop(reference, direction, fraction, metrics.viewportExtent(), metrics.maxScrollExtent());
    }

    /// Current row alignment.
    public ScrollSnapAlign snapAlign() { return snapAlign; }

    /// Selects row alignment for automatic stops.
    public VirtualListWidget<T> snapAlign(ScrollSnapAlign value) {
        checkMutation();
        snapAlign = Objects.requireNonNull(value);
        return this;
    }

    /// Whether each gesture moves at most one stop.
    public boolean scrollOne() { return scrollOne; }

    /// Limits snapping to adjacent stops.
    public VirtualListWidget<T> scrollOne(boolean value) {
        checkMutation();
        scrollOne = value;
        return this;
    }

    /// Animates the absolute logical offset.
    public VirtualListWidget<T> animateTo(double next, Duration duration) {
        checkMutation();
        driver.animateTo(ScrollAxis.VERTICAL, next, duration);
        return this;
    }

    /// Scrolls vertically to reveal a bubbling target and relays upward.
    @Override public void handleBringIntoView(BringIntoViewEvent event) {
        Rect rect = event.targetRect();
        BringIntoViewOptions options = event.options();
        double max = Math.max(0d, contentExtent() - viewport);
        double raw = BringIntoViewOptions.computeAxisDelta(rect.y(), rect.height(), viewport,
                options.verticalAlignmentRatio());
        double next = raw == 0d ? offset : Math.clamp(offset + raw, 0d, max);
        double applied = next - offset;
        if (applied != 0d) {
            if (options.animate() && animationsEnabled()) {
                animateTo(next, Duration.ofMillis(200));
            } else {
                scrollTo(next);
            }
            event.setTargetRect(new Rect(rect.x(), rect.y() - (float) applied, rect.width(), rect.height()));
            event.markRevealed();
        }
    }

    /// Shared input, chaining and physics configuration.
    public ScrollBehavior behavior() { return driver.behavior(); }

    /// Replaces the user input and physics configuration.
    public VirtualListWidget<T> behavior(ScrollBehavior value) {
        checkMutation();
        driver.behavior(value);
        return this;
    }

    /// Current boundary response and coasting model.
    public ScrollPhysics physics() { return behavior().physics(); }

    /// Changes boundary and coasting behavior independently of snap alignment.
    public VirtualListWidget<T> physics(ScrollPhysics value) { return behavior(behavior().withPhysics(value)); }

    /// Disabled viewports pass through chained travel without moving.
    @Override public boolean canAcceptChainedScroll(ScrollAxis axis, double delta) {
        return behavior().userScrollEnabled() && ScrollableViewport.super.canAcceptChainedScroll(axis, delta);
    }

    /// Applies descendant travel only while user scrolling is enabled.
    @Override public double consumeChainedScroll(ScrollAxis axis, double delta) {
        return behavior().userScrollEnabled() ? ScrollableViewport.super.consumeChainedScroll(axis, delta) : delta;
    }

    /// Whether unconsumed travel can reach enclosing viewports.
    @Override public boolean scrollChaining() { return behavior().scrollChaining(); }

    /// Sets whether unconsumed travel can reach enclosing viewports.
    public VirtualListWidget<T> scrollChaining(boolean value) {
        return behavior(behavior().withScrollChaining(value));
    }

    /// Whether touch drags can scroll the viewport.
    public boolean touchDragEnabled() { return behavior().touchDragEnabled(); }

    /// Sets whether touch drags can scroll the viewport.
    public VirtualListWidget<T> touchDragEnabled(boolean value) {
        return behavior(behavior().withTouchDragEnabled(value));
    }

    /// Whether mouse and pen drags can scroll the viewport.
    public boolean pointerDragEnabled() { return behavior().pointerDragEnabled(); }

    /// Sets whether mouse and pen drags can scroll the viewport.
    public VirtualListWidget<T> pointerDragEnabled(boolean value) {
        return behavior(behavior().withPointerDragEnabled(value));
    }

    /// Explicit stop policy, or null to use the alignment settings.
    private @Nullable ScrollSnapPolicy snapPolicy;

    /// Explicit stop policy, if set.
    public @Nullable ScrollSnapPolicy snapPolicy() { return snapPolicy; }

    /// Overrides automatic stop selection until cleared.
    public VirtualListWidget<T> snapPolicy(@Nullable ScrollSnapPolicy value) {
        checkMutation();
        snapPolicy = value;
        return this;
    }

    /// Signed visual stretch on the vertical axis.
    public double overscrollY() { return driver.overscrollY(); }

    /// Aligns the viewport to its nearest configured stops.
    public VirtualListWidget<T> snapToNearest() {
        checkMutation();
        driver.snapToNearest();
        return this;
    }

    /// Viewport intrinsic contribution is decoupled from whichever rows are realized.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return 0;
    }

    /// Only viewport realization can change this list's slots.
    @Override
    public VirtualListWidget<T> children(WidgetSource... sources) {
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
        return extents.totalExtent();
    }

    /// Last measured logical viewport height.
    public float viewportHeight() {
        return viewport;
    }

    /// Current first visible key and intra-item reading offset, absent for an empty viewport.
    public @Nullable ScrollAnchor anchor() {
        int index = extents.indexAt(offset);
        if (index == values.size() || viewport == 0) return null;
        return new ScrollAnchor(extents.keyAt(index), offset - extents.top(index), gravity);
    }

    /// Supersedes automatic anchoring and any pending key seek.
    private void setOffset(double next) {
        requested = true;
        pinned = false;
        seek = null;
        offset = Math.max(0, next);
    }

    /// Requests an absolute logical offset, bounded below by zero.
    public VirtualListWidget<T> scrollTo(double next) {
        checkMutation();
        if (!Double.isFinite(next)) throw new IllegalArgumentException("Nonfinite scroll offset");
        driver.cancelMotion();
        setOffset(next);
        verticalPosition.notifyMetricsChanged();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Moves by a logical distance.
    public VirtualListWidget<T> scrollBy(double delta) {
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
    public VirtualListWidget<T> scrollToKey(Object businessKey, double intraItemOffsetDp) {
        checkMutation();
        var destination = new ScrollAnchor(businessKey, intraItemOffsetDp, gravity);
        var snapshot = items.peek();
        if (snapshot == indexed) {
            @Nullable Integer index = extents.indexOf(businessKey);
            if (index == null) throw new IllegalArgumentException("Unknown business key");
            scrollTo(extents.top(index) + intraItemOffsetDp);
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

    /// Deferred deduplicated scroll-geometry observers attached on mount.
    private final java.util.List<Runnable> geometrySubscriptions = new java.util.ArrayList<>();

    /// Registers a deduplicated scroll-geometry observer bound to this list's mount lifetime.
    public <U> VirtualListWidget<T> onScrollGeometryChange(
            java.util.function.Function<ScrollMetrics, U> transform,
            java.util.function.BiConsumer<U, U> onChange) {
        Objects.requireNonNull(transform, "transform");
        Objects.requireNonNull(onChange, "onChange");
        Runnable attach = () -> verticalPosition.onGeometryChange(mountScope(), transform, onChange);
        if (isMounted()) attach.run();
        else geometrySubscriptions.add(attach);
        return this;
    }

    /// Subscribes for the lifetime of this mount.
    /// Optional key used to persist {@link ScrollAnchor} in {@link Environment#SAVEABLE_STATE_REGISTRY}.
    private @Nullable String saveableKey;
    /// Direction-aware velocity-weighted idle prefetch coordinator.
    private final VirtualPrefetchController prefetch = new VirtualPrefetchController();
    /// Whether a deferred prefetch turn was pending when this viewport hibernated.
    private boolean resumePrefetchOnActivate;

    /// Returns the active {@link VirtualPrefetchPolicy}.
    public VirtualPrefetchPolicy prefetchPolicy() {
        return prefetch.policy();
    }

    /// Configures direction-aware idle prefetching (defaults to {@link VirtualPrefetchPolicy#DISABLED}).
    public VirtualListWidget<T> prefetchPolicy(VirtualPrefetchPolicy policy) {
        checkMutation();
        prefetch.policy(Objects.requireNonNull(policy, "policy"));
        if (isMounted()) markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns read-only prefetch telemetry for this viewport.
    public VirtualPrefetchStats prefetchStats() {
        return prefetch.stats();
    }

    /// Configures an optional key for saving and restoring the leading {@link ScrollAnchor} across branch unmounts.
    public VirtualListWidget<T> saveableKey(@Nullable String key) {
        checkBeforeMount();
        if (key != null && key.isEmpty()) throw new IllegalArgumentException("saveableKey must not be empty");
        saveableKey = key;
        return this;
    }

    @Override
    protected void onMount() {
        verticalPosition.mount(runtime(), this::setOffset);
        if (saveableKey != null) {
            @Nullable var registry = environment().get(Environment.SAVEABLE_STATE_REGISTRY);
            if (registry != null) {
                var saver = org.glavo.oruto.core.saveable.StateSavers.scrollAnchor();
                @Nullable var restored = registry.consumeRestored(saveableKey, saver.snapshotType());
                if (restored != null && seek == null) {
                    seek = restored;
                    requested = false;
                    pinned = false;
                }
                registry.registerProvider(mountScope(), saveableKey, () -> {
                    @Nullable ScrollAnchor current = anchor();
                    return current == null ? null : saver.save(current);
                });
            }
        }
        for (var sub : geometrySubscriptions) sub.run();
        if (deltaSource != null) {
            var src = deltaSource;
            watchLayout(() -> src.deltaSignal().get());
        } else {
            watchLayout(items::get);
        }
    }

    /// Applies retained row updates in phase three before measuring any slot.
    @Override
    protected void onReconcile() {
        if (deltaSource != null) {
            var delta = deltaSource.deltaSignal().peek();
            if (delta.toRevision() == lastAppliedRevision && indexed != null) {
                return;
            }
            if (lastAppliedRevision >= 0 && delta.fromRevision() == lastAppliedRevision && !delta.isReset()
                    && tryApplyIncrementalDelta(delta)) {
                lastAppliedRevision = delta.toRevision();
                return;
            }
            lastAppliedRevision = delta.toRevision();
            applyFullSnapshot(delta.snapshot(), delta.snapshot());
            return;
        }
        var source = items.peek();
        applyFullSnapshot(source, List.copyOf(source));
    }

    /// Applies incremental tail appends, mid-list insertions/removals/moves, and in-place updates
    /// while preserving measured heights and bindings for untouched rows.
    private boolean tryApplyIncrementalDelta(ListDelta<T> delta) {
        var nextValues = delta.snapshot();
        boolean tailOnly = true;
        boolean updatesOnly = true;
        int simSize = extents.size();
        for (var change : delta.changes()) {
            switch (change) {
                case ListChange.Inserted<T> ins -> {
                    updatesOnly = false;
                    if (ins.index() != simSize) tailOnly = false;
                    if (ins.index() > simSize) return false;
                    simSize += ins.items().size();
                }
                case ListChange.Removed<T> rem -> {
                    updatesOnly = false;
                    tailOnly = false;
                    if (rem.index() + rem.count() > simSize) return false;
                    simSize -= rem.count();
                }
                case ListChange.Moved<T> mov -> {
                    updatesOnly = false;
                    tailOnly = false;
                    if (mov.fromIndex() + mov.count() > simSize || mov.toIndex() + mov.count() > simSize) return false;
                }
                case ListChange.Replaced<T> rep -> {
                    tailOnly = false;
                    if (rep.index() + rep.items().size() > simSize) return false;
                }
                case ListChange.Updated<T> upd -> {
                    tailOnly = false;
                    if (upd.index() + upd.count() > simSize) return false;
                }
                default -> {
                    return false;
                }
            }
        }
        if (simSize != nextValues.size()) return false;
        if (updatesOnly) {
            values = nextValues;
            indexed = nextValues;
            Signal.batch(() -> {
                for (var change : delta.changes()) {
                    if (change instanceof ListChange.Replaced<T> rep) {
                        for (int i = 0; i < rep.items().size(); i++) {
                            int idx = rep.index() + i;
                            Object k = key.apply(values.get(idx));
                            @Nullable Row<T> row = active.get(k);
                            if (row != null) updateRow(row.binding(), values.get(idx), idx);
                        }
                    } else if (change instanceof ListChange.Updated<T> upd) {
                        for (int i = 0; i < upd.count(); i++) {
                            int idx = upd.index() + i;
                            Object k = key.apply(values.get(idx));
                            @Nullable Row<T> row = active.get(k);
                            if (row != null) updateRow(row.binding(), values.get(idx), idx);
                        }
                    }
                }
            });
            return true;
        }
        if (tailOnly) {
            int oldSize = extents.size();
            VariableExtentIndex updated = extents;
            for (var change : delta.changes()) {
                if (change instanceof ListChange.Inserted<T> ins) {
                    for (T item : ins.items()) {
                        updated = updated.append(key.apply(item), estimate);
                    }
                }
            }
            extents = updated;
            values = nextValues;
            indexed = nextValues;
            // Existing active rows [0, oldSize) keep their exact bindings, widgets, and measured heights.
            if (oldSize == 0 && pinned) clamp();
            return true;
        }
        // Only patch incrementally when same-key replacements and non-colliding inserts hold;
        // otherwise fall back to full snapshot rebuild without partially mutating extents.
        if (delta.changes().size() == 1) {
            var single = delta.changes().getFirst();
            if (single instanceof ListChange.Inserted<T> ins) {
                for (T item : ins.items()) {
                    if (extents.indexOf(key.apply(item)) != null) return false;
                }
            }
        } else {
            // Validate multi-change deltas conservatively against key replacement and duplicate inserts.
            var seen = new HashMap<Object, Boolean>();
            for (var change : delta.changes()) {
                if (change instanceof ListChange.Replaced<T>) return false;
                if (change instanceof ListChange.Inserted<T> ins) {
                    for (T item : ins.items()) {
                        Object id = Objects.requireNonNull(key.apply(item));
                        if (extents.indexOf(id) != null || seen.put(id, Boolean.TRUE) != null) return false;
                    }
                }
            }
        }
        int oldSize = extents.size();
        @Nullable ScrollAnchor lock = requested || pinned ? null : anchor();
        VariableExtentIndex updated = extents;
        for (var change : delta.changes()) {
            switch (change) {
                case ListChange.Inserted<T> ins -> {
                    var newKeys = new ArrayList<Object>(ins.items().size());
                    var newExtents = new float[ins.items().size()];
                    for (int i = 0; i < ins.items().size(); i++) {
                        newKeys.add(Objects.requireNonNull(key.apply(ins.items().get(i))));
                        newExtents[i] = estimate;
                    }
                    updated = updated.insertAt(ins.index(), newKeys, newExtents);
                }
                case ListChange.Removed<T> rem -> updated = updated.removeRange(rem.index(), rem.count());
                case ListChange.Moved<T> mov -> updated = updated.moveRange(mov.fromIndex(), mov.toIndex(), mov.count());
                case ListChange.Replaced<T> _, ListChange.Updated<T> _ -> {}
                default -> {
                    return false;
                }
            }
        }
        extents = updated;
        values = nextValues;
        indexed = nextValues;
        if (lock != null) restore(lock);
        if (oldSize == 0 && pinned) clamp();
        Signal.batch(() -> {
            for (var entry : active.entrySet()) {
                @Nullable Integer index = extents.indexOf(entry.getKey());
                if (index == null) continue;
                var row = entry.getValue();
                updateRow(row.binding(), values.get(index), index);
            }
        });
        return true;
    }

    /// Rebuilds the extent index carrying measured heights by business key and syncs active bindings.
    private void applyFullSnapshot(List<T> source, @Unmodifiable List<T> next) {
        @Nullable ScrollAnchor lock = requested || pinned ? null : anchor();
        extents = VariableExtentIndex.rebuild(next, key, estimate, extents);
        indexed = source;
        values = next;
        if (lock != null) restore(lock);
        Signal.batch(() -> {
            for (var entry : active.entrySet()) {
                @Nullable Integer index = extents.indexOf(entry.getKey());
                if (index == null) continue;
                var row = entry.getValue();
                updateRow(row.binding(), values.get(index), index);
            }
        });
    }

    /// Cancels any pending deferred prefetch while hibernated in {@link ActivityMode#HIDDEN}.
    @Override
    protected void onDeactivate() {
        resumePrefetchOnActivate = prefetch.isDeferredPending();
        prefetch.cancel();
    }

    /// Resumes interrupted deferred prefetch after returning from hibernation.
    @Override
    protected void onActivate(org.glavo.oruto.base.reactive.EffectScope activeScope) {
        if (resumePrefetchOnActivate) {
            resumePrefetchOnActivate = false;
            prefetch.scheduleIdlePrefetch(this);
        }
    }

    /// Drops the old slot descriptions after their lifetimes have ended.
    @Override
    protected void onUnmount() {
        resumePrefetchOnActivate = false;
        prefetch.reset();
        driver.onUnmount();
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
        @Nullable Integer index = extents.indexOf(lock.businessKey());
        if (index != null) offset = extents.top(index) + lock.intraItemOffsetDp();
    }

    /// Pins or clamps against the latest measured height.
    private void clamp() {
        double limit = Math.max(0, contentExtent() - viewport);
        offset = pinned ? limit : Math.clamp(offset, 0, limit);
    }

    /// First row intersecting the overscanned viewport.
    private int first() {
        return extents.indexAt(Math.max(0, offset - overscan));
    }

    /// Exclusive upper bound of the overscanned viewport.
    private int end() {
        if (viewport == 0) return first();
        double bottom = offset + viewport + overscan;
        return bottom >= contentExtent() ? values.size() : extents.indexAt(Math.nextDown(bottom)) + 1;
    }

    /// Allocates only missing mounts, prioritizing visible rows over leading overscan.
    private void realize(VirtualizationScope scope, int start, int end) {
        var next = new LinkedHashMap<Object, Row<T>>();
        int remaining = budget;
        int pivot = Math.clamp(extents.indexAt(offset), start, end);
        int visible = end - pivot;
        var additions = new HashMap<Object, Row<T>>();
        for (int n = 0; n < end - start && remaining > 0; n++) {
            int i = n < visible ? pivot + n : pivot - 1 - (n - visible);
            Object id = extents.keyAt(i);
            if (active.containsKey(id)) continue;
            var binding = bindRow(values.get(i), i);
            var widget = builder.apply(binding.value(), binding.index());
            additions.put(id, new Row<>(binding, binding.realize(widget)));
            remaining--;
        }
        for (int i = start; i < end; i++) {
            Object id = extents.keyAt(i);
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

    /// Exclusive upper bound corresponding to a logical bottom coordinate.
    private int endFor(double bottom) {
        if (viewport == 0 || values.isEmpty()) return 0;
        return bottom >= contentExtent() ? values.size() : Math.min(values.size(), extents.indexAt(Math.nextDown(bottom)) + 1);
    }

    /// Checks whether any row index in {@code [start, end)} is not currently realized.
    private boolean hasMissingIn(int start, int end) {
        for (int i = start; i < end; i++) {
            if (!active.containsKey(extents.keyAt(i))) return true;
        }
        return false;
    }

    /// Realizes visible rows urgently and optionally spends {@code idleBudgetPerFrame} on directional prefetch.
    private void realizePrefetch(VirtualizationScope scope, int visStart, int visEnd,
                                 int keepStart, int keepEnd, int dir, boolean deferredPass, int[] outcome) {
        int remaining = budget;
        var additions = new HashMap<Object, Row<T>>();
        for (int i = visStart; i < visEnd && remaining > 0; i++) {
            Object id = extents.keyAt(i);
            if (active.containsKey(id)) continue;
            var binding = bindRow(values.get(i), i);
            var widget = builder.apply(binding.value(), binding.index());
            additions.put(id, new Row<>(binding, binding.realize(widget)));
            remaining--;
        }
        int prefetchedNow = 0;
        if (deferredPass) {
            int idleBudget = prefetch.policy().idleBudgetPerFrame();
            if (dir >= 0) {
                for (int i = visEnd; i < keepEnd && idleBudget > 0; i++) {
                    prefetchedNow += tryPrefetchRow(i, additions);
                    if (prefetchedNow > 0) idleBudget = prefetch.policy().idleBudgetPerFrame() - prefetchedNow;
                }
                for (int i = visStart - 1; i >= keepStart && idleBudget > 0; i--) {
                    int before = prefetchedNow;
                    prefetchedNow += tryPrefetchRow(i, additions);
                    if (prefetchedNow > before) idleBudget--;
                }
            } else {
                for (int i = visStart - 1; i >= keepStart && idleBudget > 0; i--) {
                    int before = prefetchedNow;
                    prefetchedNow += tryPrefetchRow(i, additions);
                    if (prefetchedNow > before) idleBudget--;
                }
                for (int i = visEnd; i < keepEnd && idleBudget > 0; i++) {
                    int before = prefetchedNow;
                    prefetchedNow += tryPrefetchRow(i, additions);
                    if (prefetchedNow > before) idleBudget--;
                }
            }
        }
        var next = new LinkedHashMap<Object, Row<T>>();
        for (int i = keepStart; i < keepEnd; i++) {
            Object id = extents.keyAt(i);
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
        prefetch.retainPrefetched(active::containsKey);
        var focusedRow = focusKey.value() == null ? null : active.get(focusKey.value());
        if (focusedRow != null) focusKey.realized(runtime(), focusedRow.widget());
        outcome[0] = prefetchedNow;
    }

    /// Realizes a single off-screen prefetch row when missing, returning {@code 1} if created.
    private int tryPrefetchRow(int index, Map<Object, Row<T>> additions) {
        Object id = extents.keyAt(index);
        if (active.containsKey(id) || additions.containsKey(id)) return 0;
        var binding = bindRow(values.get(index), index);
        var widget = builder.apply(binding.value(), binding.index());
        additions.put(id, new Row<>(binding, binding.realize(widget)));
        prefetch.markPrefetched(id);
        return 1;
    }

    /// Measures each row once. Any newly exposed rows are scheduled for the next commit.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var size = ScrollViewWidget.viewport(constraints);
        viewport = size.height();
        if (seek != null) restore(seek);
        seek = null;
        requested = false;
        clamp();
        @Nullable ScrollAnchor lock = pinned ? null : anchor();
        boolean prefetchEnabled = prefetch.policy().enabled();
        boolean deferredPass = prefetch.consumeDeferredPass();
        prefetch.observeScroll(offset, runtime().frameTimeNanos());
        if (!prefetchEnabled) {
            int start = first();
            int limit = end();
            runtime().withVirtualization(this, scope -> realize(scope, start, limit));
            var rowConstraints = new BoxConstraints(size.width(), size.width(), 0, Float.POSITIVE_INFINITY);
            for (var row : active.values()) {
                var metrics = cx.layout(row.widget(), rowConstraints, false);
                extents.setMeasuredExtent(row.binding().index().peek(), metrics.height());
            }
            if (lock != null) restore(lock);
            clamp();
            pinned = gravity == AnchorGravity.END && offset >= contentExtent() - viewport;
            origin = Math.floor(offset * cx.scaleFactor()) / cx.scaleFactor();
            for (var row : active.values()) {
                double top = extents.top(row.binding().index().peek());
                cx.place(row.widget(), 0, (float) (top - origin));
            }
            if (start != first() || limit != end() || active.size() < limit - start) cx.requestNextLayout();
            verticalPosition.notifyMetricsChanged();
            return size;
        }
        var window = prefetch.computeWindow(offset, viewport, overscan, contentExtent());
        int visStart = viewport == 0 || values.isEmpty() ? 0 : extents.indexAt(window.visibleStart());
        int visEnd = endFor(window.visibleEnd());
        int keepStart = viewport == 0 || values.isEmpty() ? 0 : extents.indexAt(window.leadingKeepStart());
        int keepEnd = endFor(window.trailingKeepEnd());
        for (int i = visStart; i < visEnd; i++) {
            Object id = extents.keyAt(i);
            if (active.containsKey(id)) prefetch.recordVisibleHit(id);
        }
        int[] outcome = new int[1];
        runtime().withVirtualization(this, scope ->
                realizePrefetch(scope, visStart, visEnd, keepStart, keepEnd, window.direction(), deferredPass, outcome));
        var rowConstraints = new BoxConstraints(size.width(), size.width(), 0, Float.POSITIVE_INFINITY);
        for (var row : active.values()) {
            var metrics = cx.layout(row.widget(), rowConstraints, false);
            extents.setMeasuredExtent(row.binding().index().peek(), metrics.height());
        }
        if (lock != null) restore(lock);
        clamp();
        pinned = gravity == AnchorGravity.END && offset >= contentExtent() - viewport;
        origin = Math.floor(offset * cx.scaleFactor()) / cx.scaleFactor();
        for (var row : active.values()) {
            double top = extents.top(row.binding().index().peek());
            cx.place(row.widget(), 0, (float) (top - origin));
        }
        var afterWindow = prefetch.computeWindow(offset, viewport, overscan, contentExtent());
        int newVisStart = viewport == 0 || values.isEmpty() ? 0 : extents.indexAt(afterWindow.visibleStart());
        int newVisEnd = endFor(afterWindow.visibleEnd());
        int newKeepStart = viewport == 0 || values.isEmpty() ? 0 : extents.indexAt(afterWindow.leadingKeepStart());
        int newKeepEnd = endFor(afterWindow.trailingKeepEnd());
        if (hasMissingIn(newVisStart, newVisEnd)) {
            cx.requestNextLayout();
        } else if (hasMissingIn(newKeepStart, newKeepEnd) && (!deferredPass || outcome[0] > 0)) {
            prefetch.scheduleIdlePrefetch(this);
        }
        verticalPosition.notifyMetricsChanged();
        return size;
    }

    /// A viewport is a recovery target, not an extra sequential stop.
    @Override public boolean isTabStop(@Nullable org.glavo.oruto.core.control.PartId part) { return false; }

    /// Resolves adjacent items even when no overscan is configured.
    @Override public boolean moveVirtualFocus(FocusDirection direction, FocusOrigin origin) {
        if (focusKey.value() == null || direction == FocusDirection.LEFT || direction == FocusDirection.RIGHT) return false;
        var index = extents.indexOf(focusKey.value());
        if (index == null) return false;
        int next = index + (direction == FocusDirection.DOWN ? 1 : -1);
        if (next < 0 || next >= values.size()) return false;
        Object id = extents.keyAt(next);
        var row = active.get(id);
        if (!focusKey.move(id, row == null ? null : row.widget(), origin)) return false;
        double top = extents.top(next);
        if (top < offset) scrollTo(top);
        else if (extents.top(next + 1) > offset + viewport) scrollTo(extents.top(next + 1) - viewport);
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
    public VirtualListWidget<T> scrollBarPolicy(ScrollBarPolicy policy) {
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
