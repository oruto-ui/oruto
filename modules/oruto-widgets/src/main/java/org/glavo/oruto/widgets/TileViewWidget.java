package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.saveable.SaveableStateHolder;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.NestedScrollConnection;
import org.glavo.oruto.core.scroll.NestedScrollDelta;
import org.glavo.oruto.core.scroll.NestedScrollSource;
import org.glavo.oruto.core.scroll.NestedScrollVelocity;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.KeepAliveController;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Two-dimensional `(col, row)` adjacency-constrained swipe viewport with axis-locked inertial drag,
/// damped rubber-band resistance for missing or disallowed exits, {@link NestedScrollConnection}
/// handoff for inner scrollable lists, keyboard/gamepad navigation, and automatic
/// {@link ActivityMode#HIDDEN} hibernation for off-screen tiles.
///
/// Registers a single {@link FrameTicker} strictly during active spring transitions and removes it
/// immediately upon settling or under {@link ThemeMotion#REDUCED} / disabled animations.
@NotNullByDefault
public final class TileViewWidget<K> extends ContainerWidget implements OverlayPainter {
    /// Touch slop threshold in dp before locking a drag gesture to horizontal or vertical axis.
    private static final float TOUCH_SLOP_DP = 6f;
    /// Default viewport fraction threshold required to commit a tile switch on release without fling.
    public static final float DEFAULT_SNAP_THRESHOLD = 0.33f;
    /// Default rubber-band resistance factor applied when dragging toward a missing or disallowed exit.
    public static final float DEFAULT_OVERSCROLL_RESISTANCE = 0.35f;
    /// Minimum release velocity in dp/second that commits a transition regardless of distance.
    private static final float FLING_VELOCITY_THRESHOLD = 420f;
    /// Critically damped spring tuned for viewport-pixel transitions (`damping = 2 * sqrt(stiffness)`).
    private static final SpringSpec TRANSITION_SPRING = new SpringSpec(
            380f, (float) (2.0 * Math.sqrt(380.0)), 1f, 0.5f);

    /// Ordered immutable map of tiles indexed by key.
    private final @Unmodifiable Map<K, TileSpec<K>> tilesByKey;
    /// Immutable map of tiles indexed by 2D grid coordinate.
    private final @Unmodifiable Map<TileCoord, TileSpec<K>> tilesByCoord;
    /// Local active key signal for uncontrolled instances.
    private final @Nullable Signal<K> localActiveKey;
    /// Authoritative active key signal.
    private final ReadableSignal<K> activeKeySignal;
    /// Listener invoked whenever the committed active tile changes.
    private final java.util.function.Consumer<K> onActiveChange;

    /// Whether pointer/touch and nested-scroll dragging is enabled.
    private boolean dragEnabled = true;
    /// Damped resistance multiplier for missing/disallowed exits (`0..1`).
    private float overscrollResistance = DEFAULT_OVERSCROLL_RESISTANCE;
    /// Fractional viewport distance required to commit a swipe (`0 < t < 1`).
    private float snapThreshold = DEFAULT_SNAP_THRESHOLD;
    /// Retention strategy governing off-screen tiles.
    private BranchRetentionPolicy retentionPolicy = BranchRetentionPolicy.KEEP_ALIVE;
    /// Maximum number of retained mounted tiles under {@link BranchRetentionPolicy#KEEP_ALIVE}.
    private int maxCached = Integer.MAX_VALUE;
    /// Whether subtle directional edge chevrons are painted for valid exits.
    private boolean showEdgeIndicators;
    /// Optional external keep-alive cache controller.
    private @Nullable KeepAliveController<K> keepAliveController;

    /// Saveable state holder used under {@link BranchRetentionPolicy#SAVEABLE} or evicted keep-alive tiles.
    private final SaveableStateHolder<K> saveableHolder = SaveableStateHolder.create();
    /// Access-ordered LRU cache of retained mounted tile wrappers.
    private final LinkedHashMap<K, ActivityWidget> retained = new LinkedHashMap<>(16, 0.75f, true);
    /// Authoritative committed active tile key.
    private K committedKey;
    /// Base tile anchored at `dragOffset` during a drag or transition (equals {@link #committedKey} when settled).
    private K fromKey;
    /// Adjacent tile sliding into view during a drag or transition, or {@code null} when settled.
    private @Nullable K toKey;
    /// Cardinal direction from {@link #fromKey} to {@link #toKey}, or {@code null} when settled.
    private @Nullable TileDirection transitionDir;
    /// Locked axis for the active gesture or transition, or {@code null} when unlocked/idle.
    private @Nullable ScrollAxis lockedAxis;
    /// Signed displacement of {@link #fromKey} along {@link #lockedAxis} in dp (`0` when settled).
    private float dragOffset;
    /// Active pointer identifier during direct drag, or `-1` when idle.
    private int activePointer = -1;
    /// Whether a nested-scroll handoff gesture is currently driving {@link #dragOffset}.
    private boolean nestedDragActive;
    /// Pointer coordinates recorded on {@link PointerAction#DOWN}.
    private float dragStartX;
    private float dragStartY;
    /// Latest pointer coordinates sampled during drag.
    private float lastDragX;
    private float lastDragY;
    /// Monotonic timestamp (ns) of the last pointer drag sample.
    private long lastDragNanos;
    /// Estimated velocity along the locked axis in dp/second (pointer sign: +right/+down).
    private float dragVelocity;
    /// Whether the active gesture accumulated travel exceeding {@link #TOUCH_SLOP_DP}.
    private boolean axisLocked;
    /// Cached viewport width from the last layout pass.
    private float lastWidth;
    /// Cached viewport height from the last layout pass.
    private float lastHeight;
    /// Lazily registered frame ticker running strictly while a spring transition settles.
    private @Nullable TileTicker ticker;
    /// Key pending commit when an interactive drag spring finishes toward {@link #toKey}.
    private @Nullable K pendingTransitionTarget;
    /// Whether {@link #retained} children changed and require container replacement.
    private boolean childrenDirty = true;

    /// Constructs a 2D topology tile view.
    private TileViewWidget(List<TileSpec<K>> tiles,
                           @Nullable Signal<K> localActiveKey,
                           ReadableSignal<K> activeKeySignal,
                           java.util.function.Consumer<K> onActiveChange) {
        Objects.requireNonNull(tiles, "tiles");
        if (tiles.isEmpty()) {
            throw new IllegalArgumentException("TileView requires at least one tile");
        }
        var byKey = new LinkedHashMap<K, TileSpec<K>>(tiles.size());
        var byCoord = new LinkedHashMap<TileCoord, TileSpec<K>>(tiles.size());
        for (TileSpec<K> spec : tiles) {
            Objects.requireNonNull(spec, "tile");
            if (byKey.putIfAbsent(spec.key(), spec) != null) {
                throw new IllegalArgumentException("Duplicate tile key: " + spec.key());
            }
            if (byCoord.putIfAbsent(spec.coord(), spec) != null) {
                throw new IllegalArgumentException("Duplicate tile coordinate: " + spec.coord());
            }
        }
        this.tilesByKey = Map.copyOf(byKey);
        this.tilesByCoord = Map.copyOf(byCoord);
        this.localActiveKey = localActiveKey;
        this.activeKeySignal = Objects.requireNonNull(activeKeySignal, "activeKeySignal");
        this.onActiveChange = Objects.requireNonNull(onActiveChange, "onActiveChange");

        K initial = Objects.requireNonNull(activeKeySignal.peek(), "activeKey");
        if (!this.tilesByKey.containsKey(initial)) {
            throw new IllegalArgumentException("Initial active tile key not found: " + initial);
        }
        this.committedKey = initial;
        this.fromKey = initial;
        // Materialize initial active tile before mount so initial attach never mutates children during reconciliation.
        ensureTile(initial, ActivityMode.VISIBLE);
        replaceChildren(List.copyOf(retained.values()));
        childrenDirty = false;

        focusable(true);
        hitTestPolicy(HitTestPolicy.OPAQUE);
        semanticRole(SemanticRole.REGION);
        semanticName("Tile view");
        nestedScrollConnection(new TileNestedScrollConnection());
        onKey(EventPhase.AT_TARGET, this::handleKey);
        onKey(EventPhase.BUBBLING, this::handleKey);
        onNavigation(EventPhase.AT_TARGET, this::handleNavigation);
        onNavigation(EventPhase.BUBBLING, this::handleNavigation);
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
        onPointer(EventPhase.BUBBLING, this::handlePointer);
    }

    /// Creates an uncontrolled tile view starting at {@code initialKey}.
    public static <K> TileViewWidget<K> of(List<TileSpec<K>> tiles, K initialKey) {
        Objects.requireNonNull(initialKey, "initialKey");
        Signal<K> local = Signal.of(initialKey);
        return new TileViewWidget<>(tiles, local, local, _ -> {});
    }

    /// Creates a controlled tile view bound to {@code activeKey}.
    public static <K> TileViewWidget<K> controlled(List<TileSpec<K>> tiles,
                                                   ReadableSignal<K> activeKey,
                                                   java.util.function.Consumer<K> onActiveChange) {
        return new TileViewWidget<>(tiles, null, activeKey, onActiveChange);
    }

    /// Enables or disables swipe and nested-scroll dragging.
    public TileViewWidget<K> dragEnabled(boolean enabled) {
        checkMutation();
        dragEnabled = enabled;
        return this;
    }

    /// Sets the rubber-band resistance multiplier for missing or disallowed exits (`0..1`).
    public TileViewWidget<K> overscrollResistance(float factor) {
        checkMutation();
        if (!Float.isFinite(factor) || factor < 0f || factor > 1f) {
            throw new IllegalArgumentException("overscrollResistance must be in [0, 1]: " + factor);
        }
        overscrollResistance = factor;
        return this;
    }

    /// Sets the viewport fraction threshold in `(0, 1)` required to commit a swipe without fling velocity.
    public TileViewWidget<K> snapThreshold(float fraction) {
        checkMutation();
        if (!Float.isFinite(fraction) || fraction <= 0f || fraction >= 1f) {
            throw new IllegalArgumentException("snapThreshold must be in (0, 1): " + fraction);
        }
        snapThreshold = fraction;
        return this;
    }

    /// Sets the retention strategy governing off-screen tiles.
    public TileViewWidget<K> retentionPolicy(BranchRetentionPolicy policy) {
        checkBeforeMount();
        retentionPolicy = Objects.requireNonNull(policy, "policy");
        if (policy == BranchRetentionPolicy.SAVEABLE) {
            retained.clear();
            ensureTile(committedKey, ActivityMode.VISIBLE);
            replaceChildren(List.copyOf(retained.values()));
            childrenDirty = false;
        }
        return this;
    }

    /// Sets the maximum number of retained mounted tiles under {@link BranchRetentionPolicy#KEEP_ALIVE}.
    public TileViewWidget<K> maxCached(int limit) {
        checkBeforeMount();
        if (limit < 1) {
            throw new IllegalArgumentException("maxCached must be >= 1: " + limit);
        }
        maxCached = limit;
        if (retentionPolicy == BranchRetentionPolicy.KEEP_ALIVE && limit < Integer.MAX_VALUE) {
            retained.clear();
            ensureTile(committedKey, ActivityMode.VISIBLE);
            replaceChildren(List.copyOf(retained.values()));
            childrenDirty = false;
        }
        return this;
    }

    /// Shows or hides subtle directional edge indicators pointing toward valid neighboring tiles.
    public TileViewWidget<K> showEdgeIndicators(boolean show) {
        checkMutation();
        if (showEdgeIndicators != show) {
            showEdgeIndicators = show;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Attaches an optional imperative {@link KeepAliveController} for evicting retained tiles.
    public TileViewWidget<K> keepAliveController(@Nullable KeepAliveController<K> controller) {
        checkBeforeMount();
        keepAliveController = controller;
        return this;
    }

    /// Returns the currently committed active tile key.
    public K activeKey() {
        return committedKey;
    }

    /// Returns the specification of the currently active tile.
    public TileSpec<K> activeTile() {
        return Objects.requireNonNull(tilesByKey.get(committedKey));
    }

    /// Returns the immutable topology map of all tiles keyed by {@code K}.
    public @Unmodifiable Map<K, TileSpec<K>> tiles() {
        return tilesByKey;
    }

    /// Returns the valid neighboring tile reachable from {@code key} in {@code direction},
    /// or {@code null} if {@code direction} is disallowed or unoccupied.
    public @Nullable TileSpec<K> neighbor(K key, TileDirection direction) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(direction, "direction");
        @Nullable TileSpec<K> spec = tilesByKey.get(key);
        if (spec == null || !spec.allowedExits().contains(direction)) {
            return null;
        }
        return tilesByCoord.get(spec.coord().adjacent(direction));
    }

    /// Returns the set of cardinal directions reachable from {@code key}.
    public @Unmodifiable Set<TileDirection> validExits(K key) {
        var result = EnumSet.noneOf(TileDirection.class);
        for (TileDirection dir : TileDirection.values()) {
            if (neighbor(key, dir) != null) result.add(dir);
        }
        return Set.copyOf(result);
    }

    /// Returns the current {@link ActivityMode} of the retained wrapper for {@code key},
    /// or {@code null} if {@code key} is not currently mounted/retained.
    public @Nullable ActivityMode tileActivityMode(K key) {
        @Nullable ActivityWidget wrapper = retained.get(key);
        return wrapper == null ? null : wrapper.mode();
    }

    /// Returns the number of currently retained mounted tile wrappers.
    public int retainedCount() {
        return retained.size();
    }

    /// Returns the current displacement along {@link #lockedAxis()} in logical dp.
    public float dragOffset() {
        return dragOffset;
    }

    /// Returns the currently locked gesture/transition axis, or {@code null} when idle.
    public @Nullable ScrollAxis lockedAxis() {
        return lockedAxis;
    }

    /// Reports whether an interactive drag or spring settling transition is currently active.
    public boolean isTransitioning() {
        return activePointer >= 0 || nestedDragActive || (ticker != null && ticker.isActive());
    }

    /// Reports whether drag interaction is enabled.
    public boolean dragEnabled() {
        return dragEnabled;
    }

    /// Returns the rubber-band resistance multiplier for invalid exits.
    public float overscrollResistance() {
        return overscrollResistance;
    }

    /// Returns the snap fraction threshold.
    public float snapThreshold() {
        return snapThreshold;
    }

    /// Returns the configured {@link BranchRetentionPolicy}.
    public BranchRetentionPolicy retentionPolicy() {
        return retentionPolicy;
    }

    /// Returns the maximum retained tile limit.
    public int maxCached() {
        return maxCached;
    }

    /// Reports whether directional edge indicators are painted.
    public boolean showEdgeIndicators() {
        return showEdgeIndicators;
    }

    /// Navigates one step in {@code direction} if a valid neighboring tile exists.
    /// Returns {@code true} when a transition was initiated.
    public boolean navigate(TileDirection direction) {
        Objects.requireNonNull(direction, "direction");
        @Nullable TileSpec<K> next = neighbor(committedKey, direction);
        if (next == null) return false;
        transitionToKey(next.key(), direction, 0f, true);
        return true;
    }

    /// Transitions to {@code targetKey}, animating smoothly when adjacent to the current tile.
    public boolean goTo(K targetKey) {
        Objects.requireNonNull(targetKey, "targetKey");
        if (!tilesByKey.containsKey(targetKey)) {
            throw new IllegalArgumentException("Unknown tile key: " + targetKey);
        }
        if (Objects.equals(targetKey, committedKey) && !isTransitioning()) {
            return false;
        }
        @Nullable TileDirection adjDir = findAdjacentDirection(committedKey, targetKey);
        transitionToKey(targetKey, adjDir, 0f, true);
        return true;
    }

    /// Returns the cardinal direction if {@code to} is immediately adjacent to {@code from}, else {@code null}.
    private @Nullable TileDirection findAdjacentDirection(K from, K to) {
        @Nullable TileSpec<K> a = tilesByKey.get(from);
        @Nullable TileSpec<K> b = tilesByKey.get(to);
        if (a == null || b == null) return null;
        int dCol = b.coord().col() - a.coord().col();
        int dRow = b.coord().row() - a.coord().row();
        if (dCol == -1 && dRow == 0) return TileDirection.LEFT;
        if (dCol == 1 && dRow == 0) return TileDirection.RIGHT;
        if (dCol == 0 && dRow == -1) return TileDirection.UP;
        if (dCol == 0 && dRow == 1) return TileDirection.DOWN;
        return null;
    }

    /// Ensures {@code key} has a mounted {@link ActivityWidget} wrapper and marks it {@link ActivityMode#VISIBLE}.
    private ActivityWidget ensureTile(K key, ActivityMode initialMode) {
        @Nullable ActivityWidget existing = retained.get(key);
        if (existing != null) {
            existing.mode(initialMode);
            return existing;
        }
        TileSpec<K> spec = Objects.requireNonNull(tilesByKey.get(key));
        Widget content = spec.contentBuilder().get().materialize();
        boolean useSaveable = retentionPolicy == BranchRetentionPolicy.SAVEABLE
                || (retentionPolicy == BranchRetentionPolicy.KEEP_ALIVE && maxCached < Integer.MAX_VALUE);
        if (useSaveable) {
            var registry = saveableHolder.openRegistry(key);
            content = new EnvironmentProvider(
                    Environment.empty().with(Environment.SAVEABLE_STATE_REGISTRY, registry), content);
            saveableHolder.commitOpen(key);
        }
        ActivityWidget wrapper = ActivityWidget.of(initialMode, content);
        retained.put(key, wrapper);
        childrenDirty = true;
        return wrapper;
    }

    /// Synchronizes child list and {@link ActivityMode} hibernation so only active (and single dragged neighbor) are visible.
    private void syncVisibilityAndRetention(boolean enforceEviction) {
        if (enforceEviction) {
            if (retentionPolicy == BranchRetentionPolicy.DISPOSE) {
                var it = retained.entrySet().iterator();
                while (it.hasNext()) {
                    var entry = it.next();
                    if (!Objects.equals(entry.getKey(), committedKey)) {
                        it.remove();
                        childrenDirty = true;
                    }
                }
            } else if (retentionPolicy == BranchRetentionPolicy.SAVEABLE) {
                var it = retained.entrySet().iterator();
                while (it.hasNext()) {
                    var entry = it.next();
                    if (!Objects.equals(entry.getKey(), committedKey)) {
                        saveableHolder.saveAndClose(entry.getKey());
                        it.remove();
                        childrenDirty = true;
                    }
                }
            } else if (retained.size() > maxCached) {
                var it = retained.entrySet().iterator();
                while (it.hasNext() && retained.size() > maxCached) {
                    var entry = it.next();
                    K k = entry.getKey();
                    if (!Objects.equals(k, fromKey) && !Objects.equals(k, toKey) && !Objects.equals(k, committedKey)) {
                        if (maxCached < Integer.MAX_VALUE) {
                            saveableHolder.saveAndClose(k);
                        }
                        it.remove();
                        childrenDirty = true;
                    }
                }
            }
        }

        // Ensure visible targets exist before assigning activity modes.
        ensureTile(fromKey, ActivityMode.VISIBLE);
        if (toKey != null) {
            ensureTile(toKey, ActivityMode.VISIBLE);
        }
        for (var entry : retained.entrySet()) {
            K k = entry.getKey();
            boolean visible = Objects.equals(k, fromKey) || Objects.equals(k, toKey);
            entry.getValue().mode(visible ? ActivityMode.VISIBLE : ActivityMode.HIDDEN);
        }
        if (childrenDirty) {
            replaceChildren(List.copyOf(retained.values()));
            childrenDirty = false;
        }
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Commits a new active key, optionally animating from the current state.
    private void transitionToKey(K targetKey, @Nullable TileDirection dir, float initialVel, boolean notify) {
        boolean changed = !Objects.equals(committedKey, targetKey);
        K previous = committedKey;
        if (changed) {
            committedKey = targetKey;
            if (localActiveKey != null) {
                localActiveKey.set(targetKey);
            }
            if (notify) {
                onActiveChange.accept(targetKey);
            }
        }

        if (dir == null || !canAnimate()) {
            stopTicker();
            fromKey = targetKey;
            toKey = null;
            transitionDir = null;
            lockedAxis = null;
            dragOffset = 0f;
            pendingTransitionTarget = null;
            syncVisibilityAndRetention(true);
            return;
        }

        float extent = axisExtent(dir.scrollAxis());
        float targetOffset = targetOffsetFor(dir, extent);
        // If we are starting fresh from settled state on previous, anchor fromKey=previous, toKey=targetKey.
        if (!Objects.equals(fromKey, previous) || !Objects.equals(toKey, targetKey) || transitionDir != dir) {
            fromKey = previous;
            toKey = targetKey;
            transitionDir = dir;
            lockedAxis = dir.scrollAxis();
            dragOffset = 0f;
        }
        pendingTransitionTarget = targetKey;
        syncVisibilityAndRetention(false);
        startSpring(dragOffset, initialVel, targetOffset);
    }

    /// Starts settling back to {@code fromKey} at zero displacement.
    private void settleBack(float initialVel) {
        if (!canAnimate() || Math.abs(dragOffset) <= 0.5f) {
            finishAt(fromKey);
            return;
        }
        pendingTransitionTarget = fromKey;
        startSpring(dragOffset, initialVel, 0f);
    }

    /// Finalizes a transition or snap-back, hibernating or evicting off-screen tiles immediately.
    private void finishAt(K finalKey) {
        stopTicker();
        boolean changed = !Objects.equals(committedKey, finalKey);
        committedKey = finalKey;
        fromKey = finalKey;
        toKey = null;
        transitionDir = null;
        lockedAxis = null;
        axisLocked = false;
        dragOffset = 0f;
        pendingTransitionTarget = null;
        if (changed) {
            if (localActiveKey != null) {
                localActiveKey.set(finalKey);
            }
            onActiveChange.accept(finalKey);
        }
        syncVisibilityAndRetention(true);
    }

    /// Returns the displacement target of {@link #fromKey} when {@code dir} neighbor slides to `(0, 0)`.
    private static float targetOffsetFor(TileDirection dir, float extent) {
        return switch (dir) {
            case RIGHT, DOWN -> -extent;
            case LEFT, UP -> extent;
        };
    }

    /// Maps an axis and signed drag displacement to the candidate exit direction.
    private static @Nullable TileDirection directionForOffset(ScrollAxis axis, float offset) {
        if (offset == 0f) return null;
        if (axis == ScrollAxis.HORIZONTAL) {
            return offset > 0f ? TileDirection.LEFT : TileDirection.RIGHT;
        }
        return offset > 0f ? TileDirection.UP : TileDirection.DOWN;
    }

    /// Returns the last measured viewport extent along {@code axis}.
    private float axisExtent(ScrollAxis axis) {
        float fallback = axis == ScrollAxis.HORIZONTAL ? 320f : 240f;
        float measured = axis == ScrollAxis.HORIZONTAL ? lastWidth : lastHeight;
        return measured > 1f ? measured : fallback;
    }

    /// Applies damping when dragging toward a direction with no valid neighboring tile.
    private float applyDragOffset(ScrollAxis axis, float rawOffset) {
        lockedAxis = axis;
        float extent = axisExtent(axis);
        @Nullable TileDirection dir = directionForOffset(axis, rawOffset);
        if (dir == null) {
            dragOffset = 0f;
            toKey = null;
            transitionDir = null;
            syncVisibilityAndRetention(false);
            return 0f;
        }
        @Nullable TileSpec<K> next = neighbor(fromKey, dir);
        if (next != null) {
            float clamped = Math.clamp(rawOffset, -extent, extent);
            dragOffset = clamped;
            if (!Objects.equals(toKey, next.key()) || transitionDir != dir) {
                toKey = next.key();
                transitionDir = dir;
                syncVisibilityAndRetention(false);
            } else {
                markDirty(DirtyDomain.LAYOUT);
                markDirty(DirtyDomain.PAINT);
            }
            return clamped;
        }
        // Damped rubber-band curve for missing or disallowed exits.
        float mag = Math.abs(rawOffset);
        float damped = extent * overscrollResistance * (1f - 1f / (1f + mag / Math.max(1f, extent)));
        dragOffset = Math.copySign(damped, rawOffset);
        if (toKey != null || transitionDir != null) {
            toKey = null;
            transitionDir = null;
            syncVisibilityAndRetention(false);
        } else {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return dragOffset;
    }

    /// Evaluates drag release distance and velocity, committing an adjacent transition or snapping back.
    private void resolveDragRelease(float velocityAlongAxis) {
        @Nullable ScrollAxis axis = lockedAxis;
        if (axis == null) {
            finishAt(fromKey);
            return;
        }
        float extent = axisExtent(axis);
        @Nullable TileDirection dir = transitionDir;
        @Nullable K candidate = toKey;
        if (dir == null || candidate == null) {
            settleBack(velocityAlongAxis);
            return;
        }
        float threshold = Math.max(16f, extent * snapThreshold);
        boolean towardNeighbor = (dir == TileDirection.LEFT || dir == TileDirection.UP)
                ? (dragOffset >= threshold || velocityAlongAxis >= FLING_VELOCITY_THRESHOLD)
                : (dragOffset <= -threshold || velocityAlongAxis <= -FLING_VELOCITY_THRESHOLD);
        if (towardNeighbor) {
            transitionToKey(candidate, dir, velocityAlongAxis, true);
        } else {
            settleBack(velocityAlongAxis);
        }
    }

    /// Reports whether both widget animations and active theme motion allow spring settling.
    private boolean canAnimate() {
        return isMounted() && animationsEnabled() && Theme.from(environment()).motion() != ThemeMotion.REDUCED;
    }

    /// Starts or retargets the single lazily registered {@link TileTicker}.
    private void startSpring(float from, float velocity, float target) {
        if (!canAnimate()) {
            finishAt(pendingTransitionTarget != null ? pendingTransitionTarget : committedKey);
            return;
        }
        if (ticker == null) {
            ticker = new TileTicker();
            var scope = mountScope();
            scope.onDispose(() -> {
                if (ticker != null) {
                    ticker.stop();
                    ticker = null;
                }
            });
            runtime().addTicker(scope, ticker);
        }
        ticker.start(from, velocity, target, runtime().frameTimeNanos());
        runtime().notifyTickerActive();
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Stops any active spring ticker.
    private void stopTicker() {
        if (ticker != null) {
            ticker.stop();
        }
    }

    @Override
    public boolean isViewportClipBoundary() {
        return true;
    }

    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        @Nullable ActivityWidget from = retained.get(fromKey);
        if (from == null) return List.of();
        if (toKey != null && !Objects.equals(toKey, fromKey)) {
            @Nullable ActivityWidget to = retained.get(toKey);
            if (to != null) {
                return List.of(from, to);
            }
        }
        return List.of(from);
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = limits.maxWidth() < Float.POSITIVE_INFINITY ? limits.maxWidth() : 320f;
        float h = limits.maxHeight() < Float.POSITIVE_INFINITY ? limits.maxHeight() : 240f;
        Size size = limits.constrain(new Size(w, h));
        lastWidth = size.width();
        lastHeight = size.height();
        BoxConstraints tileLimits = BoxConstraints.tight(size);

        @Nullable ActivityWidget from = retained.get(fromKey);
        if (from != null) {
            cx.layout(from, tileLimits, false);
            float fx = lockedAxis == ScrollAxis.HORIZONTAL ? dragOffset : 0f;
            float fy = lockedAxis == ScrollAxis.VERTICAL ? dragOffset : 0f;
            cx.place(from, fx, fy);
        }
        if (toKey != null && transitionDir != null && !Objects.equals(toKey, fromKey)) {
            @Nullable ActivityWidget to = retained.get(toKey);
            if (to != null) {
                cx.layout(to, tileLimits, false);
                float tx = switch (transitionDir) {
                    case LEFT -> dragOffset - size.width();
                    case RIGHT -> dragOffset + size.width();
                    case UP, DOWN -> 0f;
                };
                float ty = switch (transitionDir) {
                    case UP -> dragOffset - size.height();
                    case DOWN -> dragOffset + size.height();
                    case LEFT, RIGHT -> 0f;
                };
                cx.place(to, tx, ty);
            }
        }
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paintOverlay(Canvas canvas, Rect localBounds) {
        if (!showEdgeIndicators || localBounds.isEmpty()) return;
        var theme = Theme.from(environment());
        Color baseInk = theme.palette().textSecondary();
        Color ink = Color.of(baseInk.space(), baseInk.c0(), baseInk.c1(), baseInk.c2(), baseInk.alpha() * 0.65f);
        float iconSize = 14f;
        float margin = 4f;
        for (TileDirection dir : TileDirection.values()) {
            if (neighbor(committedKey, dir) == null) continue;
            StandardIcon icon = switch (dir) {
                case LEFT -> StandardIcon.CHEVRON_LEFT;
                case RIGHT -> StandardIcon.CHEVRON_RIGHT;
                case UP -> StandardIcon.CHEVRON_UP;
                case DOWN -> StandardIcon.CHEVRON_DOWN;
            };
            Rect rect = switch (dir) {
                case LEFT -> new Rect(localBounds.x() + margin, localBounds.centerY() - iconSize * 0.5f, iconSize, iconSize);
                case RIGHT -> new Rect(localBounds.maxX() - margin - iconSize, localBounds.centerY() - iconSize * 0.5f, iconSize, iconSize);
                case UP -> new Rect(localBounds.centerX() - iconSize * 0.5f, localBounds.y() + margin, iconSize, iconSize);
                case DOWN -> new Rect(localBounds.centerX() - iconSize * 0.5f, localBounds.maxY() - margin - iconSize, iconSize, iconSize);
            };
            VectorIcons.paint(canvas, icon, rect, ink, 1.6f);
        }
    }

    @Override
    protected void onMount() {
        super.onMount();
        if (keepAliveController != null) {
            keepAliveController.attach(this, new CacheTarget());
        }
        final boolean[] firstRun = {true};
        whenActive(scope -> scope.effect(() -> {
            K external = Objects.requireNonNull(activeKeySignal.get(), "activeKey");
            if (firstRun[0]) {
                firstRun[0] = false;
                if (Objects.equals(external, committedKey)) {
                    return;
                }
            }
            if (!tilesByKey.containsKey(external)) {
                throw new IllegalArgumentException("Active tile key not found: " + external);
            }
            if (!Objects.equals(external, committedKey)) {
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive() || Objects.equals(external, committedKey)) return;
                    @Nullable TileDirection adj = findAdjacentDirection(committedKey, external);
                    transitionToKey(external, adj, 0f, false);
                });
            }
        }));
    }

    @Override
    protected void onUnmount() {
        activePointer = -1;
        nestedDragActive = false;
        stopTicker();
        if (keepAliveController != null) {
            keepAliveController.detach(this, mountId());
        }
        if (retentionPolicy == BranchRetentionPolicy.SAVEABLE
                || (retentionPolicy == BranchRetentionPolicy.KEEP_ALIVE && maxCached < Integer.MAX_VALUE)) {
            for (K k : retained.keySet()) {
                saveableHolder.saveAndClose(k);
            }
        }
        super.onUnmount();
    }

    /// Handles keyboard directional and Alt+Arrow navigation.
    private void handleKey(RoutedEventContext<KeyEvent> cx) {
        if (cx.isDefaultPrevented()) return;
        var e = cx.event();
        if (e.action() != KeyAction.DOWN && e.action() != KeyAction.REPEAT) return;
        @Nullable TileDirection dir = switch (e.physicalKey()) {
            case LEFT -> TileDirection.LEFT;
            case RIGHT -> TileDirection.RIGHT;
            case UP -> TileDirection.UP;
            case DOWN -> TileDirection.DOWN;
            default -> null;
        };
        if (dir != null && navigate(dir)) {
            cx.preventDefault();
        }
    }

    /// Handles gamepad directional navigation actions.
    private void handleNavigation(RoutedEventContext<UINavigationEvent> cx) {
        if (cx.isDefaultPrevented()) return;
        var e = cx.event();
        if (!e.isPressedOrRepeat()) return;
        @Nullable TileDirection dir = switch (e.action()) {
            case LEFT -> TileDirection.LEFT;
            case RIGHT -> TileDirection.RIGHT;
            case UP -> TileDirection.UP;
            case DOWN -> TileDirection.DOWN;
            default -> null;
        };
        if (dir != null && navigate(dir)) {
            cx.preventDefault();
        }
    }

    /// Handles direct axis-locked pointer/touch drags across the 2D tile grid.
    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        if (!dragEnabled) return;
        var e = cx.event();
        if (e.button() > 1) return;
        var dispatcher = runtime().inputDispatcher();
        switch (e.action()) {
            case DOWN -> {
                if (activePointer >= 0) return;
                if (toKey != null || (ticker != null && ticker.isActive())) {
                    // Hibernate any outgoing neighbor immediately if a tap interrupts an in-flight transition.
                    finishAt(committedKey);
                } else {
                    stopTicker();
                }
                activePointer = e.pointerId();
                dragStartX = e.x();
                dragStartY = e.y();
                lastDragX = e.x();
                lastDragY = e.y();
                lastDragNanos = e.timestampNanos();
                dragVelocity = 0f;
                axisLocked = false;
                lockedAxis = null;
                fromKey = committedKey;
                toKey = null;
                transitionDir = null;
                dragOffset = 0f;
            }
            case MOVE -> {
                if (e.pointerId() != activePointer || nestedDragActive) return;
                float totalDx = e.x() - dragStartX;
                float totalDy = e.y() - dragStartY;
                if (!axisLocked) {
                    if (Math.abs(totalDx) < TOUCH_SLOP_DP && Math.abs(totalDy) < TOUCH_SLOP_DP) {
                        return;
                    }
                    axisLocked = true;
                    lockedAxis = Math.abs(totalDx) >= Math.abs(totalDy)
                            ? ScrollAxis.HORIZONTAL : ScrollAxis.VERTICAL;
                    dispatcher.setPointerCapture(activePointer, this, null);
                }
                ScrollAxis axis = Objects.requireNonNull(lockedAxis);
                long dt = e.timestampNanos() - lastDragNanos;
                float stepDelta = axis == ScrollAxis.HORIZONTAL ? (e.x() - lastDragX) : (e.y() - lastDragY);
                if (dt > 0L) {
                    float instVel = stepDelta / (dt * 1e-9f);
                    dragVelocity = dragVelocity * 0.35f + instVel * 0.65f;
                    lastDragNanos = e.timestampNanos();
                }
                lastDragX = e.x();
                lastDragY = e.y();
                float rawOffset = axis == ScrollAxis.HORIZONTAL ? totalDx : totalDy;
                applyDragOffset(axis, rawOffset);
                cx.preventDefault();
            }
            case UP -> {
                if (e.pointerId() != activePointer) return;
                boolean wasLocked = axisLocked;
                float vel = dragVelocity;
                if (wasLocked) {
                    dispatcher.releasePointerCapture(activePointer);
                }
                activePointer = -1;
                axisLocked = false;
                dragVelocity = 0f;
                if (wasLocked) {
                    resolveDragRelease(vel);
                    cx.preventDefault();
                }
            }
            case CANCEL -> {
                if (e.pointerId() != activePointer) return;
                if (axisLocked) {
                    dispatcher.releasePointerCapture(activePointer);
                }
                activePointer = -1;
                axisLocked = false;
                dragVelocity = 0f;
                settleBack(0f);
            }
            default -> {}
        }
    }

    /// Four-phase nested scroll participant handing boundary overscroll from inner scrollable views into tile transitions.
    @NotNullByDefault
    private final class TileNestedScrollConnection implements NestedScrollConnection {
        @Override
        public NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
            if (!dragEnabled || !nestedDragActive || lockedAxis == null || dragOffset == 0f) {
                return NestedScrollDelta.ZERO;
            }
            if (source != NestedScrollSource.DRAG && source != NestedScrollSource.TRACKPAD) {
                return NestedScrollDelta.ZERO;
            }
            // Pull back toward rest before letting the inner scroll view move in the opposite direction.
            double delta = available.component(lockedAxis);
            if (delta == 0d) return NestedScrollDelta.ZERO;
            // Sign conversion: pointer displacement = -scrollDelta.
            double pointerDelta = -delta;
            if (Math.signum(pointerDelta) == Math.signum(dragOffset)) {
                return NestedScrollDelta.ZERO;
            }
            double pullBack = Math.min(Math.abs(dragOffset), Math.abs(pointerDelta));
            float nextOffset = (float) (dragOffset + Math.copySign(pullBack, pointerDelta));
            applyDragOffset(lockedAxis, nextOffset);
            double consumedScroll = -Math.copySign(pullBack, pointerDelta);
            return NestedScrollDelta.forAxis(lockedAxis, consumedScroll);
        }

        @Override
        public NestedScrollDelta onPostScroll(NestedScrollDelta consumed, NestedScrollDelta available,
                                              NestedScrollSource source) {
            if (!dragEnabled || available.isZero()) {
                return NestedScrollDelta.ZERO;
            }
            if (source != NestedScrollSource.DRAG && source != NestedScrollSource.TRACKPAD) {
                return NestedScrollDelta.ZERO;
            }
            if (!nestedDragActive || lockedAxis == null) {
                // Only engage on an axis with meaningful residual scroll; lock to dominant axis.
                lockedAxis = Math.abs(available.dx()) >= Math.abs(available.dy())
                        ? ScrollAxis.HORIZONTAL : ScrollAxis.VERTICAL;
                fromKey = committedKey;
                nestedDragActive = true;
            }
            ScrollAxis axis = Objects.requireNonNull(lockedAxis);
            double residual = available.component(axis);
            if (residual == 0d) {
                return NestedScrollDelta.ZERO;
            }
            float desired = dragOffset - (float) residual;
            applyDragOffset(axis, desired);
            // Report full residual as consumed when hitting rubber-band or transitioning so inner view stays quiet.
            return NestedScrollDelta.forAxis(axis, residual);
        }

        @Override
        public NestedScrollVelocity onPreFling(NestedScrollVelocity available) {
            if (!nestedDragActive || lockedAxis == null) {
                return NestedScrollVelocity.ZERO;
            }
            ScrollAxis axis = lockedAxis;
            nestedDragActive = false;
            float pointerVel = -(float) (axis == ScrollAxis.HORIZONTAL ? available.vx() : available.vy());
            resolveDragRelease(pointerVel);
            return NestedScrollVelocity.forAxis(axis,
                    axis == ScrollAxis.HORIZONTAL ? available.vx() : available.vy());
        }

        @Override
        public NestedScrollVelocity onPostFling(NestedScrollVelocity consumed, NestedScrollVelocity available) {
            if (!nestedDragActive || lockedAxis == null) {
                return NestedScrollVelocity.ZERO;
            }
            ScrollAxis axis = lockedAxis;
            nestedDragActive = false;
            float pointerVel = -(float) (axis == ScrollAxis.HORIZONTAL ? available.vx() : available.vy());
            resolveDragRelease(pointerVel);
            return NestedScrollVelocity.forAxis(axis,
                    axis == ScrollAxis.HORIZONTAL ? available.vx() : available.vy());
        }
    }

    /// Lazily registered critically damped spring ticker active strictly during transitions.
    @NotNullByDefault
    private final class TileTicker implements FrameTicker {
        /// Active oscillator while running.
        private @Nullable SpringState spring;
        /// Previous monotonic frame timestamp in nanoseconds.
        private long lastNanos = Long.MIN_VALUE;

        void start(float from, float velocity, float target, long nowNanos) {
            spring = new SpringState(TRANSITION_SPRING, from, velocity, target);
            lastNanos = nowNanos;
        }

        void stop() {
            spring = null;
            lastNanos = Long.MIN_VALUE;
        }

        @Override
        public boolean isActive() {
            return spring != null && isMounted() && canAnimate();
        }

        @Override
        public void tick(long frameTimeNanos) {
            var active = spring;
            if (active == null) return;
            var guard = mountGuard();
            if (!canAnimate()) {
                K target = pendingTransitionTarget != null ? pendingTransitionTarget : committedKey;
                stop();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive() || isTransitioning()) return;
                    finishAt(target);
                });
                return;
            }
            float dt = lastNanos == Long.MIN_VALUE ? 1f / 60f
                    : Math.min(0.05f, Math.max(0L, frameTimeNanos - lastNanos) * 1e-9f);
            lastNanos = frameTimeNanos;
            dragOffset = active.advance(dt);
            if (active.isAtRest()) {
                K target = pendingTransitionTarget != null ? pendingTransitionTarget : committedKey;
                stop();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive() || isTransitioning()) return;
                    finishAt(target);
                });
            } else {
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    markDirty(DirtyDomain.LAYOUT);
                    markDirty(DirtyDomain.PAINT);
                });
            }
        }
    }

    /// Exposes retained tile eviction through {@link KeepAliveController}.
    @NotNullByDefault
    private final class CacheTarget implements KeepAliveController.Target<K> {
        @Override
        public boolean evict(K key, boolean clearSavedState) {
            checkMutation();
            boolean removed = retained.remove(key) != null;
            if (clearSavedState) {
                saveableHolder.removeState(key);
            } else if (removed) {
                saveableHolder.saveAndClose(key);
            }
            if (removed) {
                childrenDirty = true;
                syncVisibilityAndRetention(false);
            }
            return removed;
        }

        @Override
        public boolean evict(K key) {
            return evict(key, false);
        }

        @Override
        public boolean clearSavedState(K key) {
            if (!saveableHolder.hasSavedState(key)) return false;
            saveableHolder.removeState(key);
            return true;
        }

        @Override
        public int savedStateCount() {
            return saveableHolder.savedCount();
        }

        @Override
        public int evictInactive() {
            checkMutation();
            int removed = 0;
            var it = retained.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                if (!Objects.equals(entry.getKey(), fromKey) && !Objects.equals(entry.getKey(), toKey)) {
                    saveableHolder.saveAndClose(entry.getKey());
                    it.remove();
                    removed++;
                }
            }
            if (removed > 0) {
                childrenDirty = true;
                syncVisibilityAndRetention(false);
            }
            return removed;
        }

        @Override
        public int evictAll() {
            checkMutation();
            int count = retained.size();
            for (K k : retained.keySet()) {
                saveableHolder.saveAndClose(k);
            }
            retained.clear();
            childrenDirty = true;
            syncVisibilityAndRetention(false);
            return count;
        }

        @Override
        public int cachedCount() {
            return retained.size();
        }

        @Override
        public @Unmodifiable List<K> cachedKeys() {
            return List.copyOf(retained.keySet());
        }
    }
}
