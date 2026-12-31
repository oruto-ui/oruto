package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.KeepAliveController;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Single-selection pages with a roving tab stop and lazy page content.
@NotNullByDefault
public final class TabsWidget<K> extends Component implements FocusEditable {
    @Override public boolean supportsEditMode(@Nullable PartId part) {
        if (part != null || isDisabled()) return false;
        int enabled = 0;
        for (var item : items) {
            if (!item.disabled() && ++enabled > 1) return true;
        }
        return false;
    }

    @Override public EditModeTrigger editModeTrigger(@Nullable PartId part) {
        return EditModeTrigger.ROTARY_ONLY;
    }

    @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part)) return false;
        if (delta == 0) return true;
        var enabledIndices = new ArrayList<Integer>(items.size());
        int currentPos = 0;
        var active = selected.peek();
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            if (item.disabled()) continue;
            if (item.key().equals(active)) currentPos = enabledIndices.size();
            enabledIndices.add(i);
        }
        if (enabledIndices.isEmpty()) return false;
        int targetPos = Math.clamp(currentPos + delta, 0, enabledIndices.size() - 1);
        K nextKey = items.get(enabledIndices.get(targetPos)).key();
        if (!nextKey.equals(active)) {
            selectKey(nextKey);
        }
        return true;
    }

    /// Current ordered snapshot.
    @Unmodifiable List<TabItem<K>> items;
    /// Shared source for static and dynamic models.
    final ReadableSignal<List<TabItem<K>>> itemsSource;
    /// Optional close requests.
    @Nullable Consumer<K> close;
    /// Optional new-page action.
    private @Nullable Runnable add;
    /// Receives original and final indices.
    @Nullable BiConsumer<Integer, Integer> reorder;
    /// Enables natural-width scrolling independently of workspace actions.
    private boolean scrollable;
    /// Whether visited tab panels remain mounted and hibernated via {@link ActivityWidget}.
    private boolean keepAlive;
    /// Maximum number of cached tab panels retained simultaneously (always {@code >= 1}).
    private int maxCached = Integer.MAX_VALUE;
    /// Predicate deciding whether a tab key may occupy a keep-alive cache slot.
    private Predicate<? super K> cacheIf = _ -> true;
    /// Optional imperative controller attached to the keep-alive deck while mounted.
    private @Nullable KeepAliveController<K> cacheController;
    /// Local value for uncontrolled selection.
    private final Signal<K> local;
    /// External authority, when supplied.
    final ReadableSignal<K> selected;
    /// Selection intent.
    private Consumer<K> listener;
    /// Keyboard activation policy.
    TabActivationMode mode = TabActivationMode.AUTOMATIC;
    /// Stable header retained across page replacements.
    final Bar<K> bar;
    /// Retains a stable parent across remounts.
    private @Nullable FlexWidget body;

    /// Rejects ambiguous keys and unavailable static selections.
    private TabsWidget(List<TabItem<K>> items, K initial, @Nullable ReadableSignal<K> external, Consumer<K> listener) {
        this(Signal.of(List.copyOf(items)), initial, external, listener);
        if (index(initial) < 0) throw new IllegalArgumentException("Unknown or disabled tab key");
    }

    /// Creates a stable bar independent of the current item snapshot.
    private TabsWidget(ReadableSignal<List<TabItem<K>>> source, K initial,
                       @Nullable ReadableSignal<K> external, Consumer<K> listener) {
        itemsSource = source;
        items = List.copyOf(source.peek());
        local = Signal.of(initial);
        selected = external == null ? local : external;
        this.listener = listener;
        bar = new Bar<>(this);
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, List.of(
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.UINavigationAction.PAGE_PREV, "Prev Tab"),
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.UINavigationAction.PAGE_NEXT, "Next Tab")));
    }

    /// Writes local selection (when uncontrolled) and emits the change listener.
    void selectKey(K key) {
        if (selected == local) local.set(key);
        listener.accept(key);
    }

    /// Binds the selected panel by descriptor so reordering preserves its content.
    private FlexWidget createBody() {
        var current = Signal.computed(() -> {
            var list = itemsSource.get();
            var key = selected.get();
            @Nullable TabItem<K> fallback = null;
            for (var item : list) {
                if (item.disabled()) continue;
                if (item.key().equals(key)) return Optional.of(item);
                if (fallback == null) fallback = item;
            }
            return Optional.ofNullable(fallback);
        });
        Widget panel = keepAlive
                ? new KeepAliveDeck<>(this, current)
                : SwitchWidget.of(current, page -> {
                    if (page.isEmpty()) return new TabsStrip.Panel<>(null, this);
                    var item = page.get();
                    return new TabsStrip.Panel<>(item.key(), this)
                            .children(item.content().get().materialize())
                            .semanticName(item.label());
                });
        var body = FlexWidget.create(FlexDirection.BLOCK)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(workspace() ? new TabsStrip.Strip<>(this, add) : bar,
                        FlexLayoutData.grow(1).applyTo(panel));
        body.onNavigation(cx -> {
            if (cx.isDefaultPrevented()) return;
            int step = switch (cx.event().action()) {
                case PAGE_PREV -> -1;
                case PAGE_NEXT -> 1;
                default -> 0;
            };
            if (step == 0) return;
            int from = index(selectedKey());
            for (int i = 1; i <= this.items.size(); i++) {
                int next = Math.floorMod(from + step * i, this.items.size());
                if (!this.items.get(next).disabled()) {
                    bar.move(next, true, true);
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
            }
        });
        return body;
    }

    /// Binds an ordered workspace, including temporarily empty lists.
    public static <K> TabsWidget<K> dynamic(ReadableSignal<List<TabItem<K>>> items,
                                            ReadableSignal<K> selected, Consumer<K> onSelect) {
        return new TabsWidget<>(items, selected.peek(), selected, onSelect);
    }

    /// Enables per-item close buttons and middle-click.
    public TabsWidget<K> onClose(@Nullable Consumer<K> handler) { close = handler; return this; }
    /// Adds a trailing new-tab command.
    public TabsWidget<K> onAdd(@Nullable Runnable handler) { add = handler; return this; }
    /// Enables physical wheel scrolling of naturally sized tabs.
    public TabsWidget<K> scrollable(boolean value) { scrollable = value; return this; }
    /// Keeps visited tab panels mounted and hibernated inside {@link ActivityWidget}s when inactive.
    public TabsWidget<K> keepAlive(boolean enabled) {
        checkBeforeMount();
        keepAlive = enabled;
        return this;
    }
    /// Limits cached tab panels to {@code maxCached} using LRU eviction and implicitly enables keep-alive.
    public TabsWidget<K> maxCached(int maxCached) {
        checkBeforeMount();
        if (maxCached < 1) {
            throw new IllegalArgumentException("maxCached must be >= 1, got " + maxCached);
        }
        this.maxCached = maxCached;
        this.keepAlive = true;
        return this;
    }
    /// Filters which tab keys may occupy the keep-alive cache and implicitly enables keep-alive.
    public TabsWidget<K> cacheIf(Predicate<? super K> predicate) {
        checkBeforeMount();
        this.cacheIf = Objects.requireNonNull(predicate, "predicate");
        this.keepAlive = true;
        return this;
    }
    /// Binds an optional {@link KeepAliveController} for imperative eviction and inspection.
    public TabsWidget<K> cacheController(@Nullable KeepAliveController<K> controller) {
        checkBeforeMount();
        this.cacheController = controller;
        return this;
    }
    /// Reports drag requests using final insertion indices.
    public TabsWidget<K> onReorder(@Nullable BiConsumer<Integer, Integer> handler) {
        reorder = handler;
        return this;
    }

    /// Workspace actions require room for natural label widths.
    boolean workspace() { return scrollable || close != null || add != null || reorder != null; }

    /// Creates locally managed tabs.
    public static <K> TabsWidget<K> of(List<TabItem<K>> items, K initial) {
        return new TabsWidget<>(items, initial, null, key -> {});
    }

    /// Emits requests without writing to the supplied selection.
    public static <K> TabsWidget<K> controlled(List<TabItem<K>> items, ReadableSignal<K> selected, Consumer<K> onChange) {
        return new TabsWidget<>(items, selected.peek(), selected, onChange);
    }

    /// Configures arrow-key activation.
    public TabsWidget<K> activationMode(TabActivationMode mode) {
        checkMutation();
        this.mode = Objects.requireNonNull(mode);
        return this;
    }

    /// Replaces the selection callback.
    public TabsWidget<K> onChange(Consumer<K> listener) {
        checkMutation();
        this.listener = Objects.requireNonNull(listener);
        return this;
    }

    /// Access to the replaceable header skin.
    public Bar<K> bar() {
        return bar;
    }

    /// Current page identity.
    public K selectedKey() {
        return selected.peek();
    }

    /// Finds an available tab for a selection.
    int index(K key) {
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            if (item.key().equals(key) && !item.disabled()) return i;
        }
        return -1;
    }

    /// Lazily caches visited tab panels inside hibernating {@link ActivityWidget}s with bounded LRU eviction.
    @NotNullByDefault
    private static final class KeepAliveDeck<K> extends ContainerWidget {
        /// Owning tab group.
        private final TabsWidget<K> owner;
        /// Reactive active tab descriptor.
        private final ReadableSignal<Optional<TabItem<K>>> activeItem;
        /// Access-order LRU map of cached panel activities keyed by tab identity.
        private final LinkedHashMap<K, ActivityWidget> cache = new LinkedHashMap<>(16, 0.75f, true);
        /// Currently active panel widget (cached {@link ActivityWidget} or direct uncached panel).
        private @Nullable Widget activePanel;
        /// Key of {@link #activePanel}, or {@code null} when no tab is active.
        private @Nullable K activeKey;
        /// Currently mounted non-cacheable tab panel, disposed immediately upon switching away.
        private @Nullable Widget uncachedPanel;
        /// Key of {@link #uncachedPanel}, or {@code null} when none is active.
        private @Nullable K uncachedKey;
        /// Suppresses duplicate initial effect synchronization.
        private boolean initialized;

        /// Initializes the deck with the current active tab panel if present.
        KeepAliveDeck(TabsWidget<K> owner, ReadableSignal<Optional<TabItem<K>>> activeItem) {
            this.owner = owner;
            this.activeItem = activeItem;
            syncEntries(owner.itemsSource.peek(), activeItem.peek(), false, false);
        }

        /// Builds the ordered child array containing all cached activities plus any active uncached panel.
        private Widget[] buildChildrenArray() {
            int size = cache.size() + (uncachedPanel != null ? 1 : 0);
            if (size == 0) return new Widget[0];
            var next = new Widget[size];
            int idx = 0;
            for (var activity : cache.values()) {
                next[idx++] = activity;
            }
            if (uncachedPanel != null) {
                next[idx] = uncachedPanel;
            }
            return next;
        }

        /// Lazily materializes newly visited tabs, enforces LRU capacity, and prunes removed dynamic keys.
        private void syncEntries(List<TabItem<K>> allItems, Optional<TabItem<K>> current,
                                 boolean forceRebuildActive, boolean forceListSync) {
            var liveKeys = new HashSet<K>(Math.max(4, allItems.size() * 2));
            for (var item : allItems) liveKeys.add(item.key());
            boolean listChanged = forceListSync | cache.keySet().removeIf(k -> !liveKeys.contains(k));
            if (uncachedPanel != null && !liveKeys.contains(uncachedKey)) {
                uncachedPanel = null;
                uncachedKey = null;
                listChanged = true;
            }
            @Nullable Widget nextActive = null;
            @Nullable K nextKey = null;
            if (current.isPresent()) {
                var item = current.get();
                K key = item.key();
                nextKey = key;
                boolean cacheable = owner.cacheIf.test(key);
                if (cacheable) {
                    if (uncachedPanel != null) {
                        uncachedPanel = null;
                        uncachedKey = null;
                        listChanged = true;
                    }
                    @Nullable ActivityWidget existing = forceRebuildActive ? null : cache.get(key);
                    if (existing == null) {
                        var panel = new TabsStrip.Panel<>(key, owner)
                                .children(item.content().get().materialize())
                                .semanticName(item.label());
                        existing = ActivityWidget.of(
                                Signal.computed(() -> activeItem.get()
                                        .map(t -> Objects.equals(t.key(), key))
                                        .orElse(false)
                                        ? ActivityMode.VISIBLE
                                        : ActivityMode.HIDDEN),
                                panel);
                        cache.put(key, existing);
                        var it = cache.entrySet().iterator();
                        while (cache.size() > owner.maxCached && it.hasNext()) {
                            var eldest = it.next();
                            // Never evict the branch currently being activated during automatic LRU trimming.
                            if (!Objects.equals(eldest.getKey(), key)) {
                                it.remove();
                            }
                        }
                        listChanged = true;
                    }
                    nextActive = existing;
                } else {
                    if (forceRebuildActive || uncachedPanel == null || !Objects.equals(uncachedKey, key)) {
                        uncachedPanel = new TabsStrip.Panel<>(key, owner)
                                .children(item.content().get().materialize())
                                .semanticName(item.label());
                        uncachedKey = key;
                        listChanged = true;
                    }
                    nextActive = uncachedPanel;
                }
            } else if (uncachedPanel != null) {
                uncachedPanel = null;
                uncachedKey = null;
                listChanged = true;
            }
            if (listChanged) {
                children(buildChildrenArray());
            }
            activeKey = nextKey;
            if (activePanel != nextActive) {
                activePanel = nextActive;
                if (isMounted()) {
                    markDirty(DirtyDomain.LAYOUT);
                    markDirty(DirtyDomain.PAINT);
                }
            }
        }

        /// Exposes only the active tab panel without touching the access-order LRU map.
        @Override
        public @Unmodifiable List<Widget> activeChildren() {
            return activePanel == null ? List.of() : List.of(activePanel);
        }

        /// Measures only the active tab panel without touching the access-order LRU map.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            if (activePanel == null) {
                return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
            }
            var metrics = cx.layout(activePanel, limits, cx.parentUsesBaseline());
            cx.place(activePanel, 0f, 0f);
            return metrics;
        }

        /// Synchronizes lazy materialization, dynamic-key pruning, and controller attachment.
        @Override
        protected void onMount() {
            var controller = owner.cacheController;
            if (controller != null) {
                MountId attachedId = mountId();
                controller.attach(this, new CacheTarget());
                // Capture the active mount generation before TreeReconciler increments mountId on dispose.
                mountScope().onDispose(() -> controller.detach(this, attachedId));
            }
            mountScope().effect(() -> {
                var allItems = owner.itemsSource.get();
                var current = activeItem.get();
                if (!initialized) {
                    initialized = true;
                    return;
                }
                var guard = mountGuard();
                Runnable apply = () -> {
                    if (!guard.isAlive()) return;
                    syncEntries(allItems, current, false, false);
                };
                if (runtime().currentPhase() == CommitPhase.IDLE) apply.run();
                else runtime().scheduleAfterCommit(apply);
            });
        }

        /// Releases retained panel references when the deck unmounts.
        @Override
        protected void onUnmount() {
            cache.clear();
            activePanel = null;
            activeKey = null;
            uncachedPanel = null;
            uncachedKey = null;
            initialized = false;
        }

        /// Imperative keep-alive cache binding exposed through {@link KeepAliveController}.
        @NotNullByDefault
        private final class CacheTarget implements KeepAliveController.Target<K> {
            /// Evicts {@code targetKey}, rebuilding immediately if it is currently active.
            @Override
            public boolean evict(K targetKey) {
                KeepAliveDeck.this.checkMutation();
                boolean isActive = activePanel != null && Objects.equals(activeKey, targetKey);
                boolean removed = cache.remove(targetKey) != null;
                if (!removed && !isActive) return false;
                if (isActive) {
                    syncEntries(owner.itemsSource.peek(), activeItem.peek(), true, true);
                } else {
                    children(buildChildrenArray());
                }
                return true;
            }

            /// Evicts all cached tab panels except the currently active key.
            @Override
            public int evictInactive() {
                KeepAliveDeck.this.checkMutation();
                int evicted = 0;
                var it = cache.entrySet().iterator();
                while (it.hasNext()) {
                    var entry = it.next();
                    if (activePanel == null || !Objects.equals(entry.getKey(), activeKey)) {
                        it.remove();
                        evicted++;
                    }
                }
                if (evicted > 0) {
                    children(buildChildrenArray());
                }
                return evicted;
            }

            /// Evicts all cached tab panels and rebuilds the active tab fresh.
            @Override
            public int evictAll() {
                KeepAliveDeck.this.checkMutation();
                int evicted = cache.size() + (uncachedPanel != null ? 1 : 0);
                cache.clear();
                uncachedPanel = null;
                uncachedKey = null;
                if (evicted > 0) {
                    syncEntries(owner.itemsSource.peek(), activeItem.peek(), true, true);
                }
                return evicted;
            }

            /// Returns the number of cached tab panels, excluding any non-cacheable active panel.
            @Override
            public int cachedCount() {
                return cache.size();
            }

            /// Returns a snapshot of cached tab keys in LRU-to-MRU order.
            @Override
            public @Unmodifiable List<K> cachedKeys() {
                return List.copyOf(cache.keySet());
            }
        }
    }

    /// A distinct panel is mounted only when the selected key changes.
    @Override
    protected Widget build(BuildContext cx) {
        if (body == null) body = createBody();
        return body;
    }

    /// Header control. Each item owns a stable independent part.
    @NotNullByDefault
    public static final class Bar<K> extends ThemedControl<Bar<K>> implements HoverBoundary, FocusEditable {
        @Override public boolean supportsEditMode(@Nullable PartId part) {
            return owner.supportsEditMode(null);
        }

        @Override public EditModeTrigger editModeTrigger(@Nullable PartId part) {
            return EditModeTrigger.ROTARY_ONLY;
        }

        @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
            if (!owner.handleEditStep(null, delta)) return false;
            int idx = owner.index(owner.selectedKey());
            if (idx >= 0 && isMounted()) {
                active = idx;
                reveal(idx);
                var fm = runtime().focusManager();
                var cur = fm.currentFocus();
                if (cur != null && cur.widget() == this) {
                    fm.requestFocus(new FocusTarget(this, ids.get(idx)),
                            fm.currentFocusOrigin() == null ? org.glavo.oruto.core.focus.FocusOrigin.ENCODER : fm.currentFocusOrigin());
                }
            }
            return true;
        }
        /// Owning page model.
        final TabsWidget<K> owner;
        /// Independent focus identities in logical order.
        @Unmodifiable List<PartId> ids = List.of();
        /// Per-key auxiliary action identities.
        @Unmodifiable List<PartId> closes = List.of();
        /// Natural cumulative inline positions.
        float[] starts = new float[1];
        /// Track width and scroll position in logical inline units.
        float track, offset;
        /// Whether to reveal the selected tab on the next measure.
        boolean pending = true;
        /// Pending or captured reorder gesture.
        int pointer = -1, from = -1, target = -1;
        /// Initial and current logical pointer positions.
        float down, ghost;
        /// Whether the drag threshold was crossed.
        boolean dragging;
        /// Current roving position.
        int active;
        /// Anti-misclick width lock active after a pointer click on a tab close button.
        boolean closeWidthLocked;
        /// Locked per-tab width preserved until the pointer leaves the tab bar.
        float lockedTabWidth;
        /// Last measured natural segment span (equal-width mode or average workspace width).
        float lastSpan;
        /// Spring animating locked tab width back to natural width after pointer exit.
        @Nullable SpringState widthSpring;
        /// Springs gliding the active indicator pill edges (leading slightly snappier).
        private @Nullable SpringState pillStartSpring;
        private @Nullable SpringState pillEndSpring;
        /// Last tick timestamp for spring advancement.
        private long lastTickNanos = Long.MIN_VALUE;
        /// Cached mount-scoped ticker deactivated immediately when springs settle.
        private @Nullable FrameTicker motionTicker;

        /// Reports whether pointer-initiated close-button width locking is currently active.
        public boolean isCloseWidthLocked() {
            return closeWidthLocked;
        }

        /// Returns the current locked tab width in logical pixels (or `0` when unlocked).
        public float lockedTabWidth() {
            return closeWidthLocked ? lockedTabWidth : 0f;
        }

        /// Returns the current sliding indicator leading position in logical bar coordinates.
        public float indicatorStart() {
            return pillStartSpring == null ? Float.NaN : pillStartSpring.position();
        }

        /// Returns the current sliding indicator trailing position in logical bar coordinates.
        public float indicatorEnd() {
            return pillEndSpring == null ? Float.NaN : pillEndSpring.position();
        }

        /// Releases the close-width lock once the pointer leaves the tab bar.
        @Override public void onHoverWithin(boolean inside) {
            if (!inside && closeWidthLocked) {
                closeWidthLocked = false;
                if (!animationsEnabled()) {
                    widthSpring = null;
                    markDirty(DirtyDomain.LAYOUT);
                } else {
                    widthSpring = new SpringState(SpringSpec.SNAPPY, lockedTabWidth, 0f, Math.max(1f, lastSpan));
                    ensureTicker();
                }
                markDirty(DirtyDomain.PAINT);
            }
        }

        /// Engages close-width lock before a pointer-initiated close action executes.
        void lockWidthForClose(float currentWidth) {
            if (items().size() <= 1) return;
            lockedTabWidth = currentWidth;
            closeWidthLocked = true;
            widthSpring = null;
        }

        /// Ensures the mount-scoped spring ticker is registered and active.
        private void ensureTicker() {
            if (!isMounted()) return;
            if (motionTicker == null) {
                motionTicker = new FrameTicker() {
                    @Override public boolean isActive() {
                        return animationsEnabled()
                                && ((widthSpring != null && !widthSpring.isAtRest())
                                || (pillStartSpring != null && !pillStartSpring.isAtRest())
                                || (pillEndSpring != null && !pillEndSpring.isAtRest()));
                    }

                    @Override public void tick(long now) {
                        if (lastTickNanos == Long.MIN_VALUE) lastTickNanos = now;
                        float dt = Math.clamp((now - lastTickNanos) / 1_000_000_000f, 0f, 0.05f);
                        lastTickNanos = now;
                        if (widthSpring != null && !widthSpring.isAtRest()) {
                            widthSpring.advance(dt);
                            if (widthSpring.isAtRest()) widthSpring = null;
                            runtime().invalidateTickerOwner(Bar.this, DirtyDomain.LAYOUT);
                        }
                        if (pillStartSpring != null && !pillStartSpring.isAtRest()) pillStartSpring.advance(dt);
                        if (pillEndSpring != null && !pillEndSpring.isAtRest()) pillEndSpring.advance(dt);
                        runtime().invalidateTickerOwner(Bar.this, DirtyDomain.PAINT);
                        if (!isActive()) lastTickNanos = Long.MIN_VALUE;
                    }
                };
                runtime().addTicker(mountScope(), motionTicker);
            }
            runtime().notifyTickerActive();
        }

        /// Retargets the sliding selection indicator pill toward `[targetStart, targetEnd]`.
        void updatePillTarget(float targetStart, float targetEnd) {
            if (!animationsEnabled() || pillStartSpring == null || pillEndSpring == null) {
                pillStartSpring = new SpringState(SpringSpec.SNAPPY, targetStart, 0f, targetStart);
                pillEndSpring = new SpringState(SpringSpec.SMOOTH, targetEnd, 0f, targetEnd);
                return;
            }
            if (Math.abs(pillStartSpring.target() - targetStart) < 0.01f
                    && Math.abs(pillEndSpring.target() - targetEnd) < 0.01f) {
                return;
            }
            boolean movingForward = targetStart >= pillStartSpring.target();
            var startSpec = movingForward ? SpringSpec.SMOOTH : SpringSpec.SNAPPY;
            var endSpec = movingForward ? SpringSpec.SNAPPY : SpringSpec.SMOOTH;
            pillStartSpring = new SpringState(startSpec, pillStartSpring.position(), pillStartSpring.velocity(), targetStart);
            pillEndSpring = new SpringState(endSpec, pillEndSpring.position(), pillEndSpring.velocity(), targetEnd);
            if (!pillStartSpring.isAtRest() || !pillEndSpring.isAtRest()) ensureTicker();
        }

        /// Starts on the selected item.
        private Bar(TabsWidget<K> owner) {
            super(new TabsStrip.Behavior<>(), new Skin<>());
            this.owner = owner;
            sync(owner.items);
            active = owner.index(owner.selectedKey());
            focusable(false);
        }

        /// Tab descriptors in page order.
        public @Unmodifiable List<TabItem<K>> items() { return owner.items; }
        /// Returns the part associated with one tab.
        public PartId part(int index) { return ids.get(index); }
        /// Key of the currently selected page.
        public K selectedKey() { return owner.selectedKey(); }
        /// Stable target for a tab's close button when closable.
        public PartId closePart(int index) { return closes.get(index); }
        /// Whether the pointer is over the tab or its close button.
        public boolean isHovered(int index) {
            return hasPartPseudoState(part(index), PseudoState.HOVERED)
                    || hasPartPseudoState(closePart(index), PseudoState.HOVERED);
        }
        /// Index of the dragged tab, or -1 when no tab is being reordered.
        public int draggedIndex() { return dragging ? from : -1; }
        /// Proposed destination index, or -1 when no tab is being reordered.
        public int dropIndex() { return dragging ? target : -1; }

        /// Reuses focus tokens when tabs move or change their presentation.
        private void sync(List<TabItem<K>> next) {
            var old = new HashMap<K, Integer>();
            for (int i = 0; i < ids.size(); i++) old.put(owner.items.get(i).key(), i);
            var tabs = new ArrayList<PartId>();
            var buttons = new ArrayList<PartId>();
            var seen = new HashSet<K>();
            for (var item : next) {
                if (!seen.add(item.key())) throw new IllegalArgumentException("Duplicate tab key");
                @Nullable Integer i = old.get(item.key());
                tabs.add(i == null ? PartId.of(item.label()) : ids.get(i));
                buttons.add(i == null ? PartId.of("Close " + item.label()) : closes.get(i));
            }
            ids = List.copyOf(tabs);
            closes = List.copyOf(buttons);
            owner.items = List.copyOf(next);
            starts = new float[ids.size() + 1];
        }

        /// Watches externally controlled page changes safely.
        @Override protected void onMount() {
            super.onMount();
            watchLayout(() -> {
                var next = owner.itemsSource.get();
                if (!owner.items.equals(next)) {
                    cancel();
                    sync(next);
                }
                active = owner.index(owner.selected.get());
                if (active < 0) {
                    for (int i = 0; i < items().size(); i++) {
                        if (!items().get(i).disabled()) {
                            active = i;
                            break;
                        }
                    }
                }
                pending = true;
            });
        }

        /// Tests whether a close action is currently available.
        public boolean isClosable(int i) {
            return owner.close != null && items().get(i).closable() && !items().get(i).disabled();
        }

        /// Keeps the requested segment within the visible track.
        void reveal(int i) {
            if (!owner.workspace() || i < 0 || i >= ids.size()) return;
            active = i;
            pending = true;
            markDirty(DirtyDomain.LAYOUT);
        }

        /// Cancels capture safely on replacement or Escape.
        void cancel() {
            if (pointer >= 0 && isMounted()) runtime().inputDispatcher().releasePointerCapture(pointer);
            pointer = from = target = -1;
            dragging = false;
        }

        /// Provides routed input access to the shared behavior.
        UIRuntime ui() { return runtime(); }
        /// Exposes the focus manager to package-private collaborators.
        FocusManager ownerFocusManager() { return focusManager(); }
        /// Bounds of the strip in pointer coordinates.
        Rect world() { return hitEntry().worldBounds(); }
        /// Bridge to {@link #ring(Canvas, Rect, float, PartId)}.
        void paintBarFocusRing(Canvas canvas, Rect rect, float radius, PartId part) { ring(canvas, rect, radius, part); }
        /// Ends any pending gesture.
        @Override protected void onUnmount() { cancel(); super.onUnmount(); }
        /// Identifies the parent of all tab buttons.
        @Override public SemanticRole semanticRole() { return SemanticRole.TAB_LIST; }
        /// Only one of the available parts is sequentially focusable.
        @Override public boolean isTabStop(@Nullable PartId part) { return active >= 0 && part == ids.get(active); }
        /// Blocks disabled options even for accessibility actions.
        @Override public boolean isPartDisabled(PartId part) {
            int i = ids.indexOf(part);
            return i < 0 ? !closes.contains(part) || !isClosable(closes.indexOf(part)) : owner.items.get(i).disabled();
        }
        /// Selection can differ from focus in manual mode.
        @Override public int semanticFlags(@Nullable PartId part) {
            int i = owner.index(owner.selectedKey());
            if (i < 0) i = active;
            return i >= 0 && part == ids.get(i) ? SemanticFlag.SELECTED.mask() : 0;
        }

        /// Changes focus and optionally requests a page switch.
        void move(int index, boolean activate, boolean keyboard) {
            if (index < 0 || owner.items.get(index).disabled()) return;
            reveal(index);
            if (!runtime().focusManager().requestFocus(new FocusTarget(this, ids.get(index)), keyboard)) {
                if (!owner.workspace()) return;
                var id = ids.get(index);
                runtime().scheduleAfterCommit(() -> {
                    if (isMounted() && ids.contains(id)) focusManager().requestFocus(new FocusTarget(this, id), keyboard);
                });
            }
            active = index;
            K next = owner.items.get(index).key();
            if (activate && !next.equals(owner.selectedKey())) {
                owner.selectKey(next);
            }
        }

        /// Shapes one inline label at the current density.
        @Nullable TextLayoutResult label(String value) {
            return shape(value, 0, environment().get(Environment.WRITING_MODE), theme().fontSize(ControlSize.M));
        }
        /// Physical progression of the inline axis.
        boolean vertical() { return environment().get(Environment.WRITING_MODE).isVertical(); }
        /// Horizontal language direction.
        boolean rtl() { return !vertical() && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL; }
    }

    /// Equal-width tab strip with an accent indicator on the panel side.
    @NotNullByDefault
    public static class Skin<K> implements ControlSkin<Bar<K>> {
        /// Shaped labels are retained between paints.
        private final List<@Nullable TextLayoutResult> labels = new ArrayList<>();

        /// Creates a per-bar skin with standard tab scrolling and hit geometry.
        public Skin() {}

        /// Uses the largest natural label to size the tabs.
        @Override public LayoutMetrics measure(Bar<K> c, LayoutContext cx, BoxConstraints limits) {
            return TabsBarSkin.measure(c, limits, labels);
        }

        /// Returns the label retained by the latest measurement, or null if unavailable.
        protected final @Nullable TextLayoutResult measuredLabel(int index) {
            return index >= 0 && index < labels.size() ? labels.get(index) : null;
        }

        /// Uses the same subdivision for painting and hit testing, respecting close-width locking.
        protected Rect segment(Bar<K> c, Rect box, int i) { return TabsBarSkin.segment(c, box, i); }
        /// Excludes the docked overflow trigger.
        protected Rect track(Bar<K> c, Rect b) { return TabsBarSkin.track(c, b); }
        /// Trailing hit target inside a closable tab.
        protected Rect button(Bar<K> c, Rect r) { return TabsBarSkin.button(c, r); }

        /// Emits a tab part even for a disabled item.
        @Override public @Unmodifiable List<SubPart> subParts(Bar<K> c, Rect b) {
            return TabsBarSkin.subParts(this, c, b);
        }

        /// Paints baseline divider, labels, optional icons and an independent keyboard ring.
        @Override public void paint(Bar<K> c, Canvas canvas, Rect b, float scale) {
            TabsBarSkin.paint(this, c, canvas, b);
        }

        /// Paints the insertion mark and drag handle for a tab being reordered.
        protected void paintDragIndicator(Bar<K> c, Canvas canvas, Rect b) {
            TabsBarSkin.paintDragIndicator(this, c, canvas, b);
        }
    }
}
