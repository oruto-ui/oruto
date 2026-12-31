package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.*;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import java.util.*;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Single-selection pages with a roving tab stop and lazy page content.
@NotNullByDefault
public final class TabsWidget<K> extends Component implements org.glavo.oruto.core.focus.FocusEditable {
    @Override public boolean supportsEditMode(@Nullable PartId part) {
        if (part != null || isDisabled()) return false;
        int enabled = 0;
        for (var item : items) {
            if (!item.disabled() && ++enabled > 1) return true;
        }
        return false;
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
            if (selected == local) local.set(nextKey);
            listener.accept(nextKey);
        }
        return true;
    }
    /// Current ordered snapshot.
    private @Unmodifiable List<TabItem<K>> items;
    /// Shared source for static and dynamic models.
    private final ReadableSignal<List<TabItem<K>>> itemsSource;
    /// Optional close requests.
    private @Nullable Consumer<K> close;
    /// Optional new-page action.
    private @Nullable Runnable add;
    /// Receives original and final indices.
    private @Nullable java.util.function.BiConsumer<Integer, Integer> reorder;
    /// Enables natural-width scrolling independently of workspace actions.
    private boolean scrollable;
    /// Local value for uncontrolled selection.
    private final Signal<K> local;
    /// External authority, when supplied.
    private final ReadableSignal<K> selected;
    /// Selection intent.
    private Consumer<K> listener;
    /// Keyboard activation policy.
    private TabActivationMode mode = TabActivationMode.AUTOMATIC;
    /// Stable header retained across page replacements.
    private final Bar<K> bar;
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
        var body = FlexWidget.create(FlexDirection.BLOCK)
                .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.STRETCH)
                .children(workspace() ? new Strip() : bar, org.glavo.oruto.core.widgets.FlexLayoutData.grow(1)
                        .applyTo(SwitchWidget.of(current, page -> {
                            if (page.isEmpty()) return new Panel<>(null, this);
                            var item = page.get();
                            return new Panel<>(item.key(), this).children(item.content().get().materialize()).semanticName(item.label());
                        })));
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
    /// Reports drag requests using final insertion indices.
    public TabsWidget<K> onReorder(@Nullable java.util.function.BiConsumer<Integer, Integer> handler) {
        reorder = handler;
        return this;
    }

    /// Workspace actions require room for natural label widths.
    private boolean workspace() { return scrollable || close != null || add != null || reorder != null; }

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
    private int index(K key) {
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            if (item.key().equals(key) && !item.disabled()) return i;
        }
        return -1;
    }

    /// A distinct panel is mounted only when the selected key changes.
    @Override
    protected Widget build(BuildContext cx) {
        if (body == null) body = createBody();
        return body;
    }

    /// Reserves trailing space for workspace commands without scrolling them.
    @NotNullByDefault
    private final class Strip extends ContainerWidget {
        /// Replaces overflow commands only when the model changes.
        Strip() {
            var menu = SwitchWidget.of(Signal.computed(() -> {
                var key = selected.get();
                var entries = new ArrayList<MenuItem>();
                for (var item : itemsSource.get()) {
                    entries.add(new MenuItem(item.label(), item.disabled(), () -> select(item.key()),
                            item.key().equals(key), List.of(), org.glavo.oruto.theme.ActionRole.DEFAULT, null));
                }
                return List.copyOf(entries);
            }), entries -> entries.isEmpty() ? org.glavo.oruto.core.widgets.BoxWidget.create()
                    : MenuWidget.of("", entries).semanticName("All tabs"));
            if (add == null) children(bar, menu);
            else children(bar, menu, IconButtonWidget.of(StandardIcon.PLUS, "New tab", add));
        }

        /// Activates even a fully hidden tab.
        private void select(K key) {
            int i = index(key);
            if (i < 0) return;
            bar.reveal(i);
            if (selected == local) local.set(key);
            listener.accept(key);
        }

        /// Lays out the tab list and its trailing buttons in logical coordinates.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var mode = cx.writingMode();
            float side = bar.theme().height(ControlSize.M);
            float full = limits.maxInline(mode);
            if (!Float.isFinite(full)) full = Math.max(1, items.size()) * 160f + side;
            float plus = children().size() == 3 ? Math.min(side, full) : 0;
            float extent = full - plus;
            var measured = cx.layout(bar, BoxConstraints.fromLogical(mode, extent, extent,
                    limits.minBlock(mode), limits.maxBlock(mode)));
            float block = Math.clamp(mode.isVertical() ? measured.width() : measured.height(),
                    limits.minBlock(mode), limits.maxBlock(mode));
            if ((mode.isVertical() ? measured.width() : measured.height()) != block) {
                cx.layout(bar, BoxConstraints.fromLogical(mode, extent, extent, block, block));
            }
            float menu = extent - bar.track;
            boolean rtl = bar.rtl();
            cx.place(bar, rtl ? plus : 0, 0);
            for (int i = 1; i < children().size(); i++) {
                var child = children().get(i);
                float length = i == 1 ? menu : plus;
                if (i == 1) {
                    boolean inert = length <= 0f;
                    if (child.focusScope().inert() != inert) {
                        var guard = mountGuard();
                        runtime().scheduleAfterCommit(() -> {
                            if (guard.isAlive()) child.focusScope(child.focusScope().withInert(inert));
                        });
                    }
                }
                cx.layout(child, BoxConstraints.fromLogical(mode, length, length, block, block));
                float pos = i == 1 ? bar.track : extent;
                if (rtl) pos = full - pos - length;
                cx.place(child, mode.isVertical() ? 0 : pos, mode.isVertical() ? pos : 0);
            }
            return mode.isVertical() ? LayoutMetrics.of(block, full) : LayoutMetrics.of(full, block);
        }
    }

    /// Names the page independently from its descendants.
    @NotNullByDefault
    private static final class Panel<K> extends ContainerWidget {
        /// Key of the tab owning this panel, or null for an empty fallback panel.
        private final @Nullable K key;
        /// Owning tab group for bring-into-view activation.
        private final TabsWidget<K> owner;

        /// Creates a panel associated with {@code key}.
        Panel(@Nullable K key, TabsWidget<K> owner) {
            this.key = key;
            this.owner = owner;
            if (key != null) {
                onBringIntoView(event -> {
                    if (!key.equals(owner.selectedKey())) {
                        int i = owner.index(key);
                        if (i >= 0) {
                            owner.bar.move(i, true, false);
                            event.markRevealed();
                        }
                    }
                });
            }
        }

        /// Exposes the selected content region.
        @Override public SemanticRole semanticRole() { return SemanticRole.TAB_PANEL; }

        /// Allows a retained page description to return on later selections.
        @Override protected void onUnmount() { clearGenerated(); }
    }

    /// Header control. Each item owns a stable independent part.
    @NotNullByDefault
    public static final class Bar<K> extends ThemedControl<Bar<K>> implements HoverBoundary {
        /// Owning page model.
        private final TabsWidget<K> owner;
        /// Independent focus identities in logical order.
        private @Unmodifiable List<PartId> ids = List.of();
        /// Per-key auxiliary action identities.
        private @Unmodifiable List<PartId> closes = List.of();
        /// Natural cumulative inline positions.
        private float[] starts = new float[1];
        /// Track width and scroll position in logical inline units.
        private float track, offset;
        /// Whether to reveal the selected tab on the next measure.
        private boolean pending = true;
        /// Pending or captured reorder gesture.
        private int pointer = -1, from = -1, target = -1;
        /// Initial and current logical pointer positions.
        private float down, ghost;
        /// Whether the drag threshold was crossed.
        private boolean dragging;
        /// Current roving position.
        private int active;
        /// Anti-misclick width lock active after a pointer click on a tab close button.
        private boolean closeWidthLocked;
        /// Locked per-tab width preserved until the pointer leaves the tab bar.
        private float lockedTabWidth;
        /// Last measured natural segment span (equal-width mode or average workspace width).
        private float lastSpan;
        /// Spring animating locked tab width back to natural width after pointer exit.
        private @Nullable SpringState widthSpring;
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
                if (environment().get(Environment.REDUCED_MOTION)) {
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
        private void lockWidthForClose(float currentWidth) {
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
                        return (widthSpring != null && !widthSpring.isAtRest())
                                || (pillStartSpring != null && !pillStartSpring.isAtRest())
                                || (pillEndSpring != null && !pillEndSpring.isAtRest());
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
                        if (pillStartSpring != null && !pillStartSpring.isAtRest()) {
                            pillStartSpring.advance(dt);
                        }
                        if (pillEndSpring != null && !pillEndSpring.isAtRest()) {
                            pillEndSpring.advance(dt);
                        }
                        runtime().invalidateTickerOwner(Bar.this, DirtyDomain.PAINT);
                        if (!isActive()) lastTickNanos = Long.MIN_VALUE;
                    }
                };
                runtime().addTicker(mountScope(), motionTicker);
            }
            runtime().notifyTickerActive();
        }

        /// Retargets the sliding selection indicator pill toward `[targetStart, targetEnd]`.
        private void updatePillTarget(float targetStart, float targetEnd) {
            if (environment().get(Environment.REDUCED_MOTION) || pillStartSpring == null || pillEndSpring == null) {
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
            if (!pillStartSpring.isAtRest() || !pillEndSpring.isAtRest()) {
                ensureTicker();
            }
        }

        /// Starts on the selected item.
        private Bar(TabsWidget<K> owner) {
            super(new Behavior<>(), new Skin<>());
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
                    for (int i = 0; i < items().size(); i++) if (!items().get(i).disabled()) {
                        active = i;
                        break;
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
        private void reveal(int i) {
            if (!owner.workspace() || i < 0 || i >= ids.size()) return;
            active = i;
            pending = true;
            markDirty(org.glavo.oruto.core.DirtyDomain.LAYOUT);
        }

        /// Cancels capture safely on replacement or Escape.
        private void cancel() {
            if (pointer >= 0 && isMounted()) runtime().inputDispatcher().releasePointerCapture(pointer);
            pointer = from = target = -1;
            dragging = false;
        }

        /// Provides routed input access to the shared behavior.
        private org.glavo.oruto.core.UIRuntime ui() { return runtime(); }

        /// Bounds of the strip in pointer coordinates.
        private Rect world() { return hitEntry().worldBounds(); }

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
        private void move(int index, boolean activate, boolean keyboard) {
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
                if (owner.selected == owner.local) owner.local.set(next);
                owner.listener.accept(next);
            }
        }

        /// Shapes one inline label at the current density.
        private @Nullable TextLayoutResult label(String value) {
            return shape(value, 0, environment().get(Environment.WRITING_MODE), theme().fontSize(ControlSize.M));
        }

        /// Physical progression of the inline axis.
        private boolean vertical() { return environment().get(Environment.WRITING_MODE).isVertical(); }

        /// Horizontal language direction.
        private boolean rtl() { return !vertical() && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL; }
    }

    /// Logical keyboard, pointer and assistive activation.
    @NotNullByDefault
    private static final class Behavior<K> implements ControlBehavior<Bar<K>> {
        /// Handles wheel motion, auxiliary clicks and thresholded drag gestures.
        @Override public void pointer(Bar<K> c, RoutedEventContext<PointerEvent> cx) {
            var event = cx.event();
            if (event.action() == PointerAction.SCROLL && c.owner.workspace()) {
                float next = Math.clamp(c.offset + (event.scrollDeltaX() == 0 ? event.scrollDeltaY()
                        : event.scrollDeltaX() * (c.rtl() ? -1 : 1)), 0, Math.max(0, c.starts[c.ids.size()] - c.track));
                if (next == c.offset) return;
                c.offset = next;
                c.markDirty(org.glavo.oruto.core.DirtyDomain.LAYOUT);
            } else if (event.action() == PointerAction.DOWN && cx.targetPartId() != null && c.pointer < 0) {
                int close = c.closes.indexOf(cx.targetPartId());
                int i = close < 0 ? c.ids.indexOf(cx.targetPartId()) : close;
                if (i < 0 || c.items().get(i).disabled()) return;
                if ((close >= 0 && event.button() <= 1 || event.button() == 3) && c.isClosable(i)) {
                    float currentWidth = c.owner.workspace()
                            ? c.starts[i + 1] - c.starts[i]
                            : (c.vertical() ? c.world().height() : c.world().width()) / Math.max(1, c.ids.size());
                    c.lockWidthForClose(currentWidth);
                    Objects.requireNonNull(c.owner.close).accept(c.items().get(i).key());
                } else if (event.button() <= 1 && c.owner.reorder != null) {
                    c.pointer = event.pointerId();
                    c.from = c.target = i;
                    c.down = coordinate(c, cx);
                    c.focusManager().requestFocus(new FocusTarget(c, c.ids.get(i)), false);
                    c.ui().inputDispatcher().setPointerCapture(c.pointer, c, c.ids.get(i),
                            PointerCaptureMode.INTERRUPTIBLE);
                } else if (event.button() <= 1) c.move(i, true, false);
                else return;
            } else if (c.pointer >= 0 && c.pointer == event.pointerId()) {
                if (event.action() == PointerAction.MOVE) {
                    c.ghost = coordinate(c, cx);
                    if (!c.dragging && Math.abs(c.ghost - c.down) > 6) {
                        c.ui().inputDispatcher().setPointerCapture(c.pointer, c, c.ids.get(c.from));
                        c.dragging = true;
                    }
                    if (c.dragging) {
                        int i = c.from;
                        float pos = c.ghost + c.offset;
                        while (i + 1 < c.ids.size() && pos >= (c.starts[i + 1] + c.starts[i + 2]) / 2) i++;
                        while (i > 0 && pos <= (c.starts[i - 1] + c.starts[i]) / 2) i--;
                        c.target = i;
                        c.markDirty(org.glavo.oruto.core.DirtyDomain.PAINT);
                    }
                } else if (event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL) {
                    int from = c.from, to = c.target;
                    boolean drag = c.dragging;
                    c.cancel();
                    if (c.ui().currentPhase() == org.glavo.oruto.core.CommitPhase.STRUCTURAL_RECONCILIATION) return;
                    c.markDirty(org.glavo.oruto.core.DirtyDomain.PAINT);
                    if (event.action() == PointerAction.UP) {
                        if (!drag) c.move(from, true, false);
                        else if (to != from && c.owner.reorder != null) c.owner.reorder.accept(from, to);
                    }
                } else return;
            } else return;
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Maps the sample into increasing logical tab order.
        private float coordinate(Bar<K> c, RoutedEventContext<PointerEvent> cx) {
            return c.vertical() ? cx.localY() : c.rtl() ? c.world().width() - cx.localX() : cx.localX();
        }

        /// Wraps on the inline axis and skips unavailable items.
        @Override public void key(Bar<K> c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() == KeyAction.UP || cx.targetPartId() == null) return;
            if (cx.event().physicalKey() == PhysicalKey.ESCAPE && c.pointer >= 0) {
                c.cancel();
                c.markDirty(org.glavo.oruto.core.DirtyDomain.PAINT);
                cx.preventDefault();
                return;
            }
            int i = c.ids.indexOf(cx.targetPartId());
            int n = c.ids.size();
            int delta = 1;
            switch (cx.event().physicalKey()) {
                case HOME -> i = -1;
                case END -> { i = n; delta = -1; }
                case LEFT, RIGHT -> {
                    if (c.vertical()) return;
                    delta = (cx.event().physicalKey() == PhysicalKey.LEFT) != c.rtl() ? -1 : 1;
                }
                case UP, DOWN -> {
                    if (!c.vertical()) return;
                    delta = cx.event().physicalKey() == PhysicalKey.UP ? -1 : 1;
                }
                case ENTER, SPACE -> {
                    cx.preventDefault();
                    c.move(i, true, true);
                    return;
                }
                default -> { return; }
            }
            cx.preventDefault();
            int next = Navigation.next(n, i, delta, k -> c.owner.items.get(k).disabled());
            c.move(next, c.owner.mode == TabActivationMode.AUTOMATIC, true);
        }

        /// Requests explicit activation.
        @Override public boolean perform(Bar<K> c, @Nullable PartId id, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || id == null || c.isPartDisabled(id)) return false;
            int close = c.closes.indexOf(id);
            if (close >= 0) Objects.requireNonNull(c.owner.close).accept(c.items().get(close).key());
            else c.move(c.ids.indexOf(id), true, true);
            return true;
        }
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
            labels.clear();
            var theme = c.theme();
            float extent = 60;
            int index = 0;
            for (var item : c.items()) {
                @Nullable var shape = c.label(item.label());
                labels.add(shape);
                float inline = shape == null ? item.label().length() * 8f
                        : c.vertical() ? shape.extent().height() : shape.extent().width();
                float natural = inline + 2 * theme.padding(ControlSize.M) + (item.icon() == null ? 0 : 20);
                extent = Math.max(extent, natural);
                c.starts[index + 1] = c.starts[index] + Math.clamp(natural + (c.isClosable(index) ? 22 : 0), 84, 220);
                index++;
            }
            extent = c.owner.workspace() ? c.starts[index] : extent * labels.size();
            float h = theme.height(ControlSize.M);
            var size = limits.constrain(c.vertical() ? new Size(h, extent) : new Size(extent, h));
            float available = c.vertical() ? size.height() : size.width();
            c.track = c.owner.workspace() && extent > available ? Math.max(0, available - h) : available;
            if (c.owner.workspace()) {
                if (c.pending && c.active >= 0) {
                    c.offset = Math.min(c.starts[c.active], Math.max(c.offset, c.starts[c.active + 1] - c.track));
                    c.pending = false;
                }
                c.offset = Math.clamp(c.offset, 0, Math.max(0, extent - c.track));
            }
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Returns the label retained by the latest measurement, or null if unavailable.
        protected final @Nullable TextLayoutResult measuredLabel(int index) {
            return index >= 0 && index < labels.size() ? labels.get(index) : null;
        }

        /// Uses the same subdivision for painting and hit testing, respecting close-width locking.
        protected Rect segment(Bar<K> c, Rect box, int i) {
            int n = Math.max(1, c.ids.size());
            float total = c.vertical() ? box.height() : box.width();
            if (c.owner.workspace()) {
                float start = c.starts[i] - c.offset, span = c.starts[i + 1] - c.starts[i];
                if (c.closeWidthLocked && c.lockedTabWidth > 0f) {
                    float maxSpan = Math.min(c.lockedTabWidth, total / n);
                    span = maxSpan;
                    start = i * maxSpan - c.offset;
                } else if (c.widthSpring != null) {
                    float springSpan = Math.min(c.widthSpring.position(), total / n);
                    span = Math.max(span, springSpan);
                    start = i * span - c.offset;
                }
                return c.vertical() ? new Rect(box.x(), box.y() + start, box.width(), span)
                        : new Rect(c.rtl() ? box.maxX() - start - span : box.x() + start, box.y(), span, box.height());
            }
            float natural = total / n;
            c.lastSpan = natural;
            float length = natural;
            if (c.closeWidthLocked && c.lockedTabWidth > 0f) {
                length = Math.min(c.lockedTabWidth, natural);
            } else if (c.widthSpring != null) {
                length = Math.min(c.widthSpring.position(), natural);
            }
            return c.vertical() ? new Rect(box.x(), box.y() + i * length, box.width(), length)
                    : new Rect(box.x() + (c.rtl() ? total - (i + 1) * length : i * length), box.y(), length, box.height());
        }

        /// Excludes the docked overflow trigger.
        protected Rect track(Bar<K> c, Rect b) {
            if (!c.owner.workspace()) return b;
            return c.vertical() ? new Rect(b.x(), b.y(), b.width(), c.track)
                    : new Rect(c.rtl() ? b.maxX() - c.track : b.x(), b.y(), c.track, b.height());
        }

        /// Trailing hit target inside a closable tab.
        protected Rect button(Bar<K> c, Rect r) {
            return c.vertical() ? new Rect(r.centerX() - 10, r.maxY() - 22, 20, 20)
                    : new Rect(c.rtl() ? r.x() + 2 : r.maxX() - 22, r.centerY() - 10, 20, 20);
        }

        /// Emits a tab part even for a disabled item.
        @Override public @Unmodifiable List<SubPart> subParts(Bar<K> c, Rect b) {
            var result = new ArrayList<SubPart>();
            for (int i = 0; i < c.ids.size(); i++) {
                var item = c.items().get(i);
                var segment = segment(c, b, i);
                var visible = segment.intersect(track(c, b));
                if (visible.isEmpty()) continue;
                result.add(new SubPart(c.part(i), visible, !item.disabled(), true, SemanticRole.TAB,
                        item.label(), null, null, null));
                if (c.isClosable(i)) {
                    var close = button(c, segment).intersect(visible);
                    if (!close.isEmpty()) result.add(new SubPart(c.closes.get(i), close, false, false,
                            SemanticRole.BUTTON, "Close " + item.label(), null, null, null));
                }
            }
            return List.copyOf(result);
        }

        /// Paints baseline divider, labels, optional icons and an independent keyboard ring.
        @Override public void paint(Bar<K> c, Canvas canvas, Rect b, float scale) {
            var theme = c.theme();
            var p = theme.palette();
            var dividerColor = theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.borderSubtle();
            if (c.vertical()) {
                float dx = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                        ? b.x() : b.maxX() - 1;
                canvas.fillRect(new Rect(dx, b.y(), 1, b.height()), Brush.solid(dividerColor));
            } else {
                canvas.fillRect(new Rect(b.x(), b.maxY() - 1, b.width(), 1), Brush.solid(dividerColor));
            }
            for (int i = 0; i < c.ids.size(); i++) {
                var item = c.items().get(i);
                var full = segment(c, b, i);
                var r = full.intersect(track(c, b));
                if (r.isEmpty()) continue;
                boolean selected = c.owner.selectedKey().equals(item.key());
                int mask = c.partPseudoStateMask(c.part(i));
                boolean disabled = c.isEffectivelyDisabled() || item.disabled();
                Color color = disabled ? p.textDisabled() : selected ? p.accent() : p.textPrimary();
                if (!disabled && (mask & PseudoState.PRESSED.mask()) != 0)
                    canvas.fillRect(r, Brush.solid(p.surfaceActive()));
                else if (!disabled && (mask & PseudoState.HOVERED.mask()) != 0)
                    canvas.fillRect(r, Brush.solid(p.surfaceHover()));
                if (selected) {
                    float segStart = c.vertical() ? r.y() - b.y() : r.x() - b.x();
                    float segEnd = c.vertical() ? r.maxY() - b.y() : r.maxX() - b.x();
                    c.updatePillTarget(segStart, segEnd);
                    float pStart = c.indicatorStart();
                    float pEnd = c.indicatorEnd();
                    float drawStart = Float.isFinite(pStart) ? pStart : segStart;
                    float drawEnd = Float.isFinite(pEnd) ? Math.max(drawStart + 2f, pEnd) : segEnd;
                    float x = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                            ? b.x() : b.maxX() - 2;
                    canvas.fillRect(c.vertical() ? new Rect(x, b.y() + drawStart, 2, drawEnd - drawStart)
                            : new Rect(b.x() + drawStart, b.maxY() - 2, drawEnd - drawStart, 2), Brush.solid(color));
                }
                if (c.dragging && i == c.from) canvas.fillRect(r, Brush.solid(p.selectionFill()));
                var textBox = !c.isClosable(i) ? full : c.vertical()
                        ? new Rect(full.x(), full.y(), full.width(), full.height() - 22)
                        : new Rect(full.x() + (c.rtl() ? 22 : 0), full.y(), full.width() - 22, full.height());
                @Nullable var tabShape = measuredLabel(i);
                canvas.withClip(r.intersect(textBox), clip -> {
                    if (item.icon() != null) {
                        float labelExtent = tabShape == null ? 0
                                : c.vertical() ? tabShape.extent().height() : tabShape.extent().width();
                        float total = 14 + (labelExtent > 0 ? 6 + labelExtent : 0);
                        if (c.vertical()) {
                            float start = textBox.centerY() - total / 2;
                            VectorIcons.paint(clip, item.icon(), new Rect(textBox.centerX() - 7, start, 14, 14), color, 1.5f);
                            if (tabShape != null) {
                                Navigation.label(clip, new Rect(textBox.x(), start + 20, textBox.width(), labelExtent), tabShape, color);
                            }
                        } else {
                            float start = textBox.centerX() - total / 2;
                            var iconRect = new Rect(c.rtl() ? textBox.centerX() + total / 2 - 14 : start, textBox.centerY() - 7, 14, 14);
                            VectorIcons.paint(clip, item.icon(), iconRect, color, 1.5f);
                            if (tabShape != null) {
                                float textX = c.rtl() ? start : start + 20;
                                Navigation.label(clip, new Rect(textX, textBox.y(), labelExtent, textBox.height()), tabShape, color);
                            }
                        }
                    } else {
                        Navigation.label(clip, textBox, tabShape, color);
                    }
                });
                if (c.isClosable(i)) {
                    var rect = button(c, full);
                    boolean hot = (c.partPseudoStateMask(c.closes.get(i)) & PseudoState.HOVERED.mask()) != 0;
                    canvas.withClip(r, clip -> {
                        if (hot) clip.fillRoundedRect(RoundedRect.of(rect, CornerRadii.all(5)), Brush.solid(p.surfaceHover()));
                        VectorIcons.paint(clip, StandardIcon.CLOSE, rect.inset(3, 3), color, 1.4f);
                    });
                }
                c.ring(canvas, r, 5, c.part(i));
            }
            paintDragIndicator(c, canvas, b);
        }

        /// Paints the insertion mark and drag handle for a tab being reordered.
        protected void paintDragIndicator(Bar<K> c, Canvas canvas, Rect b) {
            if (c.dragging) {
                var p = c.theme().palette();
                var view = track(c, b);
                float at = c.starts[c.target + (c.target > c.from ? 1 : 0)] - c.offset;
                float pos = Math.clamp(at, 0, Math.max(0, c.track - 2));
                float x = c.rtl() ? view.maxX() - pos - 2 : view.x() + pos;
                canvas.fillRect(c.vertical() ? new Rect(b.x(), b.y() + pos, b.width(), 2)
                        : new Rect(x, b.y(), 2, b.height()), Brush.solid(p.accent()));
                float point = Math.clamp(c.ghost, 0, c.track);
                canvas.fillCircle(c.vertical() ? b.centerX() : c.rtl() ? b.maxX() - point : b.x() + point,
                        c.vertical() ? b.y() + point : b.centerY(), 4, Brush.solid(p.accent()));
            }
        }
    }
}
