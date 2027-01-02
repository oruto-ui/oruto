package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.KeepAliveController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for a 2D adjacency-constrained {@link TileViewWidget}.
@NotNullByDefault
public final class TileView<K> extends AbstractWidgetSpec<TileView<K>> {
    /// Immutable tile definitions.
    private final @Unmodifiable List<TileSpec<K>> tiles;
    /// Initial active tile key for uncontrolled instances.
    private final @Nullable K initialKey;
    /// Controlled active tile key signal.
    private final @Nullable ReadableSignal<K> activeKeySignal;
    /// Change callback fired when the committed active tile changes.
    private final @Nullable Consumer<K> onActiveChange;
    /// Whether pointer/touch and nested-scroll dragging is enabled.
    private final boolean dragEnabled;
    /// Rubber-band resistance multiplier for missing/disallowed exits.
    private final float overscrollResistance;
    /// Fractional viewport distance required to commit a swipe without fling velocity.
    private final float snapThreshold;
    /// Retention strategy governing off-screen tiles.
    private final BranchRetentionPolicy retentionPolicy;
    /// Maximum number of retained mounted tiles under {@link BranchRetentionPolicy#KEEP_ALIVE}.
    private final int maxCached;
    /// Whether subtle directional edge indicators are painted.
    private final boolean showEdgeIndicators;
    /// Optional imperative keep-alive controller.
    private final @Nullable KeepAliveController<K> keepAliveController;

    /// Constructs a declarative tile view specification.
    private TileView(WidgetModifiers modifiers,
                     @Unmodifiable List<TileSpec<K>> tiles,
                     @Nullable K initialKey,
                     @Nullable ReadableSignal<K> activeKeySignal,
                     @Nullable Consumer<K> onActiveChange,
                     boolean dragEnabled,
                     float overscrollResistance,
                     float snapThreshold,
                     BranchRetentionPolicy retentionPolicy,
                     int maxCached,
                     boolean showEdgeIndicators,
                     @Nullable KeepAliveController<K> keepAliveController) {
        super(modifiers);
        this.tiles = tiles;
        this.initialKey = initialKey;
        this.activeKeySignal = activeKeySignal;
        this.onActiveChange = onActiveChange;
        this.dragEnabled = dragEnabled;
        this.overscrollResistance = overscrollResistance;
        this.snapThreshold = snapThreshold;
        this.retentionPolicy = retentionPolicy;
        this.maxCached = maxCached;
        this.showEdgeIndicators = showEdgeIndicators;
        this.keepAliveController = keepAliveController;
    }

    /// Creates an uncontrolled tile view starting at {@code initialKey}.
    public static <K> TileView<K> of(List<TileSpec<K>> tiles, K initialKey) {
        Objects.requireNonNull(tiles, "tiles");
        Objects.requireNonNull(initialKey, "initialKey");
        if (tiles.isEmpty()) throw new IllegalArgumentException("tiles must not be empty");
        return new TileView<>(WidgetModifiers.EMPTY, List.copyOf(tiles), initialKey, null, null,
                true, TileViewWidget.DEFAULT_OVERSCROLL_RESISTANCE, TileViewWidget.DEFAULT_SNAP_THRESHOLD,
                BranchRetentionPolicy.KEEP_ALIVE, Integer.MAX_VALUE, false, null);
    }

    /// Creates a controlled tile view bound to {@code activeKey}.
    public static <K> TileView<K> controlled(List<TileSpec<K>> tiles,
                                             ReadableSignal<K> activeKey,
                                             Consumer<K> onActiveChange) {
        Objects.requireNonNull(tiles, "tiles");
        Objects.requireNonNull(activeKey, "activeKey");
        Objects.requireNonNull(onActiveChange, "onActiveChange");
        if (tiles.isEmpty()) throw new IllegalArgumentException("tiles must not be empty");
        return new TileView<>(WidgetModifiers.EMPTY, List.copyOf(tiles), null, activeKey, onActiveChange,
                true, TileViewWidget.DEFAULT_OVERSCROLL_RESISTANCE, TileViewWidget.DEFAULT_SNAP_THRESHOLD,
                BranchRetentionPolicy.KEEP_ALIVE, Integer.MAX_VALUE, false, null);
    }

    @Override
    protected TileView<K> withModifiers(WidgetModifiers next) {
        return new TileView<>(next, tiles, initialKey, activeKeySignal, onActiveChange,
                dragEnabled, overscrollResistance, snapThreshold, retentionPolicy, maxCached,
                showEdgeIndicators, keepAliveController);
    }

    /// Returns a copy enabling or disabling drag gestures.
    public TileView<K> dragEnabled(boolean value) {
        return new TileView<>(modifiers, tiles, initialKey, activeKeySignal, onActiveChange,
                value, overscrollResistance, snapThreshold, retentionPolicy, maxCached,
                showEdgeIndicators, keepAliveController);
    }

    /// Returns a copy setting rubber-band resistance multiplier for missing/disallowed exits (`0..1`).
    public TileView<K> overscrollResistance(float value) {
        if (!Float.isFinite(value) || value < 0f || value > 1f) {
            throw new IllegalArgumentException("overscrollResistance must be in [0, 1]: " + value);
        }
        return new TileView<>(modifiers, tiles, initialKey, activeKeySignal, onActiveChange,
                dragEnabled, value, snapThreshold, retentionPolicy, maxCached,
                showEdgeIndicators, keepAliveController);
    }

    /// Returns a copy setting the swipe snap fraction threshold in `(0, 1)`.
    public TileView<K> snapThreshold(float fraction) {
        if (!Float.isFinite(fraction) || fraction <= 0f || fraction >= 1f) {
            throw new IllegalArgumentException("snapThreshold must be in (0, 1): " + fraction);
        }
        return new TileView<>(modifiers, tiles, initialKey, activeKeySignal, onActiveChange,
                dragEnabled, overscrollResistance, fraction, retentionPolicy, maxCached,
                showEdgeIndicators, keepAliveController);
    }

    /// Returns a copy setting the retention policy governing off-screen tiles.
    public TileView<K> retentionPolicy(BranchRetentionPolicy policy) {
        return new TileView<>(modifiers, tiles, initialKey, activeKeySignal, onActiveChange,
                dragEnabled, overscrollResistance, snapThreshold, Objects.requireNonNull(policy, "policy"),
                maxCached, showEdgeIndicators, keepAliveController);
    }

    /// Returns a copy setting the maximum number of retained mounted tiles.
    public TileView<K> maxCached(int limit) {
        if (limit < 1) throw new IllegalArgumentException("maxCached must be >= 1: " + limit);
        return new TileView<>(modifiers, tiles, initialKey, activeKeySignal, onActiveChange,
                dragEnabled, overscrollResistance, snapThreshold, retentionPolicy, limit,
                showEdgeIndicators, keepAliveController);
    }

    /// Returns a copy showing or hiding subtle directional edge indicators.
    public TileView<K> showEdgeIndicators(boolean show) {
        return new TileView<>(modifiers, tiles, initialKey, activeKeySignal, onActiveChange,
                dragEnabled, overscrollResistance, snapThreshold, retentionPolicy, maxCached,
                show, keepAliveController);
    }

    /// Returns a copy binding an imperative {@link KeepAliveController}.
    public TileView<K> keepAliveController(@Nullable KeepAliveController<K> controller) {
        return new TileView<>(modifiers, tiles, initialKey, activeKeySignal, onActiveChange,
                dragEnabled, overscrollResistance, snapThreshold, retentionPolicy, maxCached,
                showEdgeIndicators, controller);
    }

    @Override
    protected Widget createWidget() {
        TileViewWidget<K> widget = activeKeySignal != null
                ? TileViewWidget.controlled(tiles, activeKeySignal, Objects.requireNonNull(onActiveChange))
                : TileViewWidget.of(tiles, Objects.requireNonNull(initialKey));
        return widget
                .dragEnabled(dragEnabled)
                .overscrollResistance(overscrollResistance)
                .snapThreshold(snapThreshold)
                .retentionPolicy(retentionPolicy)
                .maxCached(maxCached)
                .showEdgeIndicators(showEdgeIndicators)
                .keepAliveController(keepAliveController);
    }
}
