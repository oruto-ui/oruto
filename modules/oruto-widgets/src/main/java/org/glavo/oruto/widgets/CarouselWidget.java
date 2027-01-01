package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.scroll.BringIntoViewEvent;
import org.glavo.oruto.core.scroll.BringIntoViewParticipant;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeMotion;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 dynamically-masked Carousel supporting all 5 official keyline strategies
/// (`MULTI_BROWSE`, `HERO`, `CENTER_ALIGNED_HERO`, `UNCONTAINED`, `FULL_SCREEN`), O(visible) keyed virtualization,
/// dynamic rounded clip masks, momentum fling + snap, RTL mirroring, vertical orientation, and `BringIntoView`.
@NotNullByDefault
public final class CarouselWidget<T> extends ContainerWidget
        implements BringIntoViewParticipant, FrameTicker {
    /// Drag threshold before initiating a scroll gesture (preserves card clicks).
    private static final float DRAG_SLOP = 6f;
    /// Exponential momentum deceleration factor per second.
    private static final float DECEL = 4.5f;

    /// Source item list signal.
    private final ReadableSignal<List<T>> items;
    /// Stable item identity extractor.
    private final Function<? super T, ?> keyOf;
    /// Item widget factory receiving live item signal and masked-geometry info signal.
    private final BiFunction<ReadableSignal<T>, ReadableSignal<CarouselItemInfo>, ? extends Widget> itemBuilder;

    /// Optional formal single-owner controller.
    private @Nullable CarouselController controller;
    /// Captured attachment mount generation.
    private @Nullable MountId attachedMountId;
    /// Active keyline strategy.
    private CarouselStrategy strategy = CarouselStrategy.MULTI_BROWSE;
    /// Main scroll axis (`HORIZONTAL` default).
    private CarouselOrientation orientation = CarouselOrientation.HORIZONTAL;
    /// Preferred focal item extent in dp.
    private float preferredItemExtent = 220f;
    /// Inter-item spacing in dp.
    private float itemSpacing = 8f;
    /// Explicit rounded corner radius override (`-1f` resolves `shapes.extraLarge()` / `0dp` for full-screen).
    private float itemCornerRadius = -1f;
    /// Whether releasing a drag or scrolling snaps to the nearest focal item.
    private boolean snapEnabled = true;
    /// Explicit snap override flag distinguishing caller preference from strategy default.
    private boolean snapExplicit;
    /// Preferred viewport height in dp for horizontal carousels.
    private float viewportHeight = 220f;

    /// Current main-axis scroll offset in dp.
    private float scrollOffset;
    /// Momentum velocity in dp/second during active fling.
    private float velocity;
    /// Whether a spring snap animation is actively converging toward {@link #snapTarget}.
    private boolean snapping;
    /// Target scroll offset for spring snap / programmatic scroll.
    private float snapTarget;
    /// Spatial snap spring driver.
    /// Spring animation driver for snapping back to keylines.
    private final SpringDriver snapSpring = new SpringDriver(
            DirtyDomain.PAINT, env -> Theme.from(env).motion() == ThemeMotion.REDUCED);
    /// Optional theme-provided spring specification override for keyline snapping.
    private @Nullable SpringSpec snapSpringSpec;
    /// Optional theme-provided default corner radius resolver (in dp) when {@link #itemCornerRadius} is negative.
    private @Nullable java.util.function.Function<Environment, Float> defaultCornerRadiusResolver;
    /// Optional theme-provided reduced-motion predicate overriding {@link ThemeMotion#REDUCED}.
    private @Nullable java.util.function.Predicate<Environment> reducedMotionPredicate;
    /// Timestamp of last active ticker frame.
    private long lastTickNanos;
    /// Current focal item index signal.
    private final IntSignal activeIndexSignal = Signal.ofInt(0);

    /// Active pointer gesture tracking state.
    private boolean pointerDown;
    private boolean dragging;
    private int activePointerId = -1;
    private float downMain;
    private float lastMain;
    private long lastEventNanos;

    /// Realized item slot pool keyed by {@link #keyOf}.
    private final Map<Object, RealizedSlot<T>> realized = new HashMap<>();
    /// Last computed keyline state from layout pass.
    private CarouselKeylines.KeylineState lastKeylines =
            CarouselKeylines.solve(600f, 8f, CarouselStrategy.MULTI_BROWSE, 220f,
                    CarouselKeylines.MIN_SMALL_EXTENT, CarouselKeylines.MAX_SMALL_EXTENT);
    /// Last measured viewport bounds along main & cross axes.
    private float lastMainExtent = 600f;
    private float lastCrossExtent = 220f;
    /// Ordered active children returned from {@link #activeChildren()}.
    private List<Widget> activeOrdered = List.of();
    /// Reused post-commit invalidation callback.
    private final Runnable applyFrame = () -> {
        if (isMounted()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
    };

    /// Constructs a virtualized MD3 carousel widget.
    public CarouselWidget(
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyOf,
            BiFunction<ReadableSignal<T>, ReadableSignal<CarouselItemInfo>, ? extends Widget> itemBuilder) {
        this.items = Objects.requireNonNull(items, "items");
        this.keyOf = Objects.requireNonNull(keyOf, "keyOf");
        this.itemBuilder = Objects.requireNonNull(itemBuilder, "itemBuilder");
        focusable(true);
        hitTestPolicy(HitTestPolicy.OPAQUE);
        semanticName("Carousel");
        wireInput();
        reconcileVisibleSlots();
    }

    /// Binds an optional formal {@link CarouselController}.
    public CarouselWidget<T> controller(@Nullable CarouselController value) {
        checkBeforeMount();
        controller = value;
        return this;
    }

    /// Selects the MD3 keyline layout strategy.
    public CarouselWidget<T> strategy(CarouselStrategy value) {
        checkMutation();
        strategy = Objects.requireNonNull(value, "value");
        if (!snapExplicit) {
            snapEnabled = value != CarouselStrategy.UNCONTAINED;
        }
        scrollOffset = Math.clamp(scrollOffset, 0f, maxScrollOffset());
        velocity = 0f;
        snapping = false;
        reconcileVisibleSlots();
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Selects horizontal or vertical orientation.
    public CarouselWidget<T> orientation(CarouselOrientation value) {
        checkMutation();
        orientation = Objects.requireNonNull(value, "value");
        reconcileVisibleSlots();
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the preferred focal item extent in dp.
    public CarouselWidget<T> preferredItemExtent(float dp) {
        checkMutation();
        preferredItemExtent = Math.max(48f, dp);
        reconcileVisibleSlots();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets inter-item spacing in dp.
    public CarouselWidget<T> itemSpacing(float dp) {
        checkMutation();
        itemSpacing = Math.max(0f, dp);
        reconcileVisibleSlots();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Overrides the item clip corner radius (`< 0f` uses MD3 default `28dp`, or `0dp` for `FULL_SCREEN`).
    public CarouselWidget<T> itemCornerRadius(float dp) {
        checkMutation();
        itemCornerRadius = dp;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Overrides the snap spring specification used by themed presets.
    public CarouselWidget<T> snapSpringSpec(@Nullable SpringSpec spec) {
        checkMutation();
        snapSpringSpec = spec;
        return this;
    }

    /// Overrides the default corner radius resolver used when {@link #itemCornerRadius(float)} is negative.
    public CarouselWidget<T> defaultCornerRadiusResolver(@Nullable java.util.function.Function<Environment, Float> resolver) {
        checkMutation();
        defaultCornerRadiusResolver = resolver;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Overrides the reduced-motion check used for snap and scroll animations.
    public CarouselWidget<T> reducedMotionPredicate(@Nullable java.util.function.Predicate<Environment> predicate) {
        checkMutation();
        reducedMotionPredicate = predicate;
        return this;
    }

    private boolean isReducedMotion() {
        if (!isMounted()) return false;
        var env = environment();
        return (reducedMotionPredicate != null && reducedMotionPredicate.test(env))
                || Theme.from(env).motion() == ThemeMotion.REDUCED;
    }

    /// Enables or disables snapping to the nearest focal keyline after drag/wheel.
    public CarouselWidget<T> snapEnabled(boolean value) {
        checkMutation();
        snapEnabled = value;
        snapExplicit = true;
        return this;
    }

    /// Sets the preferred height in dp for horizontal carousels.
    public CarouselWidget<T> viewportHeight(float dp) {
        checkMutation();
        viewportHeight = Math.max(64f, dp);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the reactive focal item index signal.
    public ReadableIntSignal activeIndexSignal() {
        return activeIndexSignal;
    }

    /// Returns the current focal item index.
    public int activeIndex() {
        return activeIndexSignal.peek();
    }

    /// Returns the current main-axis scroll offset in dp.
    public float scrollOffset() {
        return scrollOffset;
    }

    /// Returns the count of currently realized (mounted) item slots.
    public int realizedCount() {
        return realized.size();
    }

    /// Returns the active keyline strategy.
    public CarouselStrategy strategy() {
        return strategy;
    }

    /// Returns the total item count in the current data list.
    public int itemCount() {
        return items.peek().size();
    }

    /// Returns the max scroll offset for the current item list and keylines.
    private float maxScrollOffset() {
        int count = items.peek().size();
        if (count <= 1) return 0f;
        if (strategy == CarouselStrategy.UNCONTAINED || strategy == CarouselStrategy.FULL_SCREEN) {
            float total = count * lastKeylines.largeExtent() + (count - 1) * lastKeylines.spacing();
            return Math.max(0f, total - lastKeylines.viewportExtent());
        }
        return CarouselKeylines.maxScrollOffset(lastKeylines, count);
    }

    /// Checks whether RTL horizontal reversal applies.
    private boolean isRtlHorizontal() {
        return orientation == CarouselOrientation.HORIZONTAL
                && isMounted()
                && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
    }

    /// Scrolls smoothly (or immediately) so {@code index} sits at the focal keyline.
    public void scrollToItem(int index, boolean animated) {
        int count = items.peek().size();
        if (count <= 0) return;
        float target = CarouselKeylines.scrollOffsetForItem(lastKeylines, strategy, count, index);
        if (!animated || isReducedMotion()) {
            velocity = 0f;
            snapping = false;
            lastTickNanos = 0L;
            setScrollOffset(target);
        } else {
            velocity = 0f;
            snapTarget = target;
            snapSpring.snap(scrollOffset);
            snapping = true;
            lastTickNanos = 0L;
            if (isMounted()) {
                runtime().notifyTickerActive();
                markDirty(DirtyDomain.LAYOUT);
            }
        }
    }

    /// Applies clamped scroll offset, syncs active index/controller, reconciles slots, and triggers relayout.
    private void setScrollOffset(float next) {
        float clamped = Math.clamp(next, 0f, maxScrollOffset());
        if (Float.compare(clamped, scrollOffset) != 0) {
            scrollOffset = clamped;
            int idx = CarouselKeylines.activeIndex(lastKeylines, items.peek().size(), clamped);
            if (activeIndexSignal.peek() != idx) activeIndexSignal.set(idx);
            if (controller != null) controller.sync(idx, clamped);
            reconcileVisibleSlots();
            if (isMounted()) {
                markDirty(DirtyDomain.LAYOUT);
                markDirty(DirtyDomain.PAINT);
            }
        } else {
            int idx = CarouselKeylines.activeIndex(lastKeylines, items.peek().size(), clamped);
            if (activeIndexSignal.peek() != idx) activeIndexSignal.set(idx);
            if (controller != null) controller.sync(idx, clamped);
        }
    }

    /// Wires pointer drag, fling, wheel scrolling, and directional keyboard navigation.
    private void wireInput() {
        onPointer(EventPhase.CAPTURING, cx -> {
            var e = cx.event();
            if (e.action() == PointerAction.SCROLL) {
                float rawDelta = orientation == CarouselOrientation.HORIZONTAL
                        ? (Math.abs(e.scrollDeltaX()) >= Math.abs(e.scrollDeltaY()) ? e.scrollDeltaX() : e.scrollDeltaY())
                        : e.scrollDeltaY();
                if (rawDelta != 0f) {
                    float dir = isRtlHorizontal() ? -1f : 1f;
                    velocity = 0f;
                    snapping = false;
                    setScrollOffset(scrollOffset + rawDelta * dir);
                    cx.stopPropagation();
                }
                return;
            }
            if (e.button() > 1) return;
            float mainCoord = orientation == CarouselOrientation.HORIZONTAL ? cx.localX() : cx.localY();
            switch (e.action()) {
                case DOWN -> {
                    pointerDown = true;
                    dragging = false;
                    activePointerId = e.pointerId();
                    downMain = mainCoord;
                    lastMain = mainCoord;
                    lastEventNanos = e.timestampNanos();
                    velocity = 0f;
                    snapping = false;
                }
                case MOVE -> {
                    if (!pointerDown || e.pointerId() != activePointerId) return;
                    float totalDelta = Math.abs(mainCoord - downMain);
                    if (!dragging && totalDelta >= DRAG_SLOP) {
                        dragging = true;
                        runtime().inputDispatcher().setPointerCapture(e.pointerId(), this, null);
                    }
                    if (dragging) {
                        float delta = mainCoord - lastMain;
                        long dtNanos = Math.max(1_000_000L, e.timestampNanos() - lastEventNanos);
                        float dir = isRtlHorizontal() ? 1f : -1f;
                        float scrollDelta = delta * dir;
                        setScrollOffset(scrollOffset + scrollDelta);
                        velocity = scrollDelta / (dtNanos * 1e-9f);
                        lastMain = mainCoord;
                        lastEventNanos = e.timestampNanos();
                        cx.stopPropagation();
                    }
                }
                case UP -> {
                    if (!pointerDown || e.pointerId() != activePointerId) return;
                    boolean wasDragging = dragging;
                    pointerDown = false;
                    dragging = false;
                    if (wasDragging) {
                        runtime().inputDispatcher().releasePointerCapture(e.pointerId());
                        finishDrag();
                        cx.stopPropagation();
                    } else {
                        // Clicking a small peek item scrolls it smoothly into the focal position.
                        int peekIdx = findPeekItemAt(mainCoord);
                        if (peekIdx >= 0) {
                            scrollToItem(peekIdx, true);
                            cx.stopPropagation();
                        }
                    }
                }
                case CANCEL -> {
                    if (dragging && e.pointerId() == activePointerId) {
                        runtime().inputDispatcher().releasePointerCapture(e.pointerId());
                    }
                    pointerDown = false;
                    dragging = false;
                }
                default -> {}
            }
        });

        onKey(EventPhase.AT_TARGET, cx -> {
            var e = cx.event();
            if (e.action() != KeyAction.DOWN) return;
            int count = items.peek().size();
            if (count <= 0) return;
            boolean rtl = isRtlHorizontal();
            int nextIdx = switch (e.physicalKey()) {
                case LEFT -> orientation == CarouselOrientation.HORIZONTAL
                        ? activeIndex() + (rtl ? 1 : -1) : -1;
                case RIGHT -> orientation == CarouselOrientation.HORIZONTAL
                        ? activeIndex() + (rtl ? -1 : 1) : -1;
                case UP -> orientation == CarouselOrientation.VERTICAL ? activeIndex() - 1 : -1;
                case DOWN -> orientation == CarouselOrientation.VERTICAL ? activeIndex() + 1 : -1;
                case HOME -> 0;
                case END -> count - 1;
                default -> -1;
            };
            if (nextIdx >= 0) {
                scrollToItem(Math.clamp(nextIdx, 0, count - 1), true);
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
    }

    /// Starts momentum fling or immediate focal snap when a pointer drag finishes.
    private void finishDrag() {
        boolean reduced = isReducedMotion();
        if (reduced) {
            velocity = 0f;
            snapping = false;
            if (snapEnabled) {
                int idx = CarouselKeylines.activeIndex(lastKeylines, items.peek().size(), scrollOffset);
                setScrollOffset(CarouselKeylines.scrollOffsetForItem(lastKeylines, strategy, items.peek().size(), idx));
            }
            return;
        }
        if (Math.abs(velocity) > 80f) {
            lastTickNanos = 0L;
            if (isMounted()) runtime().notifyTickerActive();
        } else if (snapEnabled) {
            int idx = CarouselKeylines.activeIndex(lastKeylines, items.peek().size(), scrollOffset);
            scrollToItem(idx, true);
        }
    }

    /// Checks whether a tap landed on a non-focal peek item and returns its index, or `-1`.
    private int findPeekItemAt(float mainCoord) {
        boolean rtl = isRtlHorizontal();
        var placements = CarouselKeylines.evaluate(lastKeylines, strategy, items.peek().size(), scrollOffset);
        for (var p : placements) {
            float start = rtl ? lastMainExtent - p.maskedStart() - p.maskedExtent() : p.maskedStart();
            if (mainCoord >= start && mainCoord <= start + p.maskedExtent() && !p.focal()) {
                return p.index();
            }
        }
        return -1;
    }

    @Override
    protected void onMount() {
        super.onMount();
        runtime().addTicker(mountScope(), this);
        if (controller != null) {
            attachedMountId = controller.attach(this, new CarouselController.CarouselHandle() {
                @Override public void scrollToItem(int index, boolean animated) {
                    CarouselWidget.this.scrollToItem(index, animated);
                }

                @Override public int itemCount() {
                    return items.peek().size();
                }
            });
            var mountedController = controller;
            postEffect(() -> mountedController.sync(activeIndex(), scrollOffset));
        }
        postWatch(items, (_, _) -> {
            reconcileVisibleSlots();
            markDirty(DirtyDomain.LAYOUT);
        });
    }

    @Override
    protected void onUnmount() {
        if (controller != null && attachedMountId != null) {
            controller.detach(this, attachedMountId);
            attachedMountId = null;
        }
        velocity = 0f;
        snapping = false;
        lastTickNanos = 0L;
        super.onUnmount();
    }

    @Override
    public boolean isActive() {
        return (Math.abs(velocity) > 5f || snapping) && isMounted();
    }

    @Override
    public void tick(long frameTimeNanos) {
        if (!isMounted()) {
            velocity = 0f;
            snapping = false;
            return;
        }
        float dt = lastTickNanos == 0L ? 1f / 60f : Math.clamp((frameTimeNanos - lastTickNanos) * 1e-9f, 0f, 0.05f);
        lastTickNanos = frameTimeNanos;
        boolean changed = false;

        if (Math.abs(velocity) > 5f) {
            float next = scrollOffset + velocity * dt;
            float maxS = maxScrollOffset();
            if (next <= 0f || next >= maxS) {
                next = Math.clamp(next, 0f, maxS);
                velocity = 0f;
            } else {
                velocity *= (float) Math.exp(-DECEL * dt);
            }
            scrollOffset = next;
            changed = true;
            if (Math.abs(velocity) <= 80f && snapEnabled) {
                velocity = 0f;
                int idx = CarouselKeylines.activeIndex(lastKeylines, items.peek().size(), scrollOffset);
                snapTarget = CarouselKeylines.scrollOffsetForItem(lastKeylines, strategy, items.peek().size(), idx);
                snapSpring.snap(scrollOffset);
                snapping = true;
            }
        } else if (snapping) {
            float next = snapSpring.animateTo(this, snapTarget,
                    snapSpringSpec != null ? snapSpringSpec : SpringSpec.SMOOTH);
            if (Math.abs(next - snapTarget) < 0.25f) {
                scrollOffset = snapTarget;
                snapping = false;
                snapSpring.snap(snapTarget);
            } else {
                scrollOffset = next;
            }
            changed = true;
        }
        if (changed) {
            int idx = CarouselKeylines.activeIndex(lastKeylines, items.peek().size(), scrollOffset);
            runtime().scheduleAfterCommit(() -> {
                if (!isMounted()) return;
                if (activeIndexSignal.peek() != idx) activeIndexSignal.set(idx);
                if (controller != null) controller.sync(idx, scrollOffset);
                reconcileVisibleSlots();
                applyFrame.run();
            });
        }
    }

    @Override
    public void handleBringIntoView(BringIntoViewEvent event) {
        var source = event.originalSource();
        for (var slot : realized.values()) {
            for (@Nullable Widget node = source; node != null; node = node.parent()) {
                if (node == slot) {
                    scrollToItem(slot.info.peek().index(), event.options().animate());
                    event.markRevealed();
                    return;
                }
            }
        }
    }

    @Override
    public boolean isViewportClipBoundary() {
        return true;
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.LIST;
    }

    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return activeOrdered;
    }

    /// Resolves effective rounded clip radius (`0dp` for `FULL_SCREEN`, else theme default).
    private float resolveCornerRadius() {
        if (itemCornerRadius >= 0f) return itemCornerRadius;
        if (strategy == CarouselStrategy.FULL_SCREEN) return 0f;
        if (!isMounted()) return 28f;
        return defaultCornerRadiusResolver != null
                ? defaultCornerRadiusResolver.apply(environment())
                : Theme.from(environment()).metrics().radiusLg();
    }

    /// Reconciles the realized keyed item slot pool outside of `LAYOUT_AND_SNAP`.
    private void reconcileVisibleSlots() {
        lastKeylines = CarouselKeylines.solve(lastMainExtent, itemSpacing, strategy, preferredItemExtent,
                CarouselKeylines.MIN_SMALL_EXTENT, CarouselKeylines.MAX_SMALL_EXTENT);
        scrollOffset = Math.clamp(scrollOffset, 0f, maxScrollOffset());
        var list = items.peek();
        var placements = CarouselKeylines.evaluate(lastKeylines, strategy, list.size(), scrollOffset);
        var keepKeys = new HashSet<Object>(placements.size() * 2);
        var nextOrdered = new ArrayList<Widget>(placements.size());
        boolean structureChanged = placements.size() != activeOrdered.size();
        for (int idx = 0; idx < placements.size(); idx++) {
            var p = placements.get(idx);
            T item = list.get(p.index());
            Object key = keyOf.apply(item);
            keepKeys.add(key);
            var info = new CarouselItemInfo(p.index(), p.maskedExtent(),
                    lastKeylines.smallExtent(), lastKeylines.largeExtent(), p.revealFraction(), p.focal());
            var slot = realized.get(key);
            if (slot == null) {
                var itemSig = Signal.of(item);
                var infoSig = Signal.of(info);
                var content = itemBuilder.apply(itemSig, infoSig);
                slot = new RealizedSlot<>(itemSig, infoSig, content);
                realized.put(key, slot);
                structureChanged = true;
            } else {
                slot.updateIfChanged(item, info);
                if (!structureChanged && activeOrdered.get(idx) != slot) structureChanged = true;
            }
            nextOrdered.add(slot);
        }
        realized.entrySet().removeIf(entry -> !keepKeys.contains(entry.getKey()));
        if (structureChanged) {
            activeOrdered = List.copyOf(nextOrdered);
            children(activeOrdered.toArray(Widget[]::new));
        }
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean horiz = orientation == CarouselOrientation.HORIZONTAL;
        boolean inlineKind = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        boolean widthQuery = inlineKind != cx.writingMode().isVertical();
        if (widthQuery) {
            return horiz ? preferredItemExtent : viewportHeight;
        }
        return horiz ? viewportHeight : 400f;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        boolean horiz = orientation == CarouselOrientation.HORIZONTAL;
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 600f;
        float h = horiz ? (Float.isFinite(limits.maxHeight()) ? Math.min(viewportHeight, limits.maxHeight()) : viewportHeight)
                : (Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 400f);
        var total = limits.constrain(new Size(w, h));
        lastMainExtent = horiz ? total.width() : total.height();
        lastCrossExtent = horiz ? total.height() : total.width();

        lastKeylines = CarouselKeylines.solve(lastMainExtent, itemSpacing, strategy, preferredItemExtent,
                CarouselKeylines.MIN_SMALL_EXTENT, CarouselKeylines.MAX_SMALL_EXTENT);
        scrollOffset = Math.clamp(scrollOffset, 0f, maxScrollOffset());

        var list = items.peek();
        var placements = CarouselKeylines.evaluate(lastKeylines, strategy, list.size(), scrollOffset);
        boolean rtl = isRtlHorizontal();
        float cornerR = resolveCornerRadius();
        boolean needsReconcile = false;

        for (var p : placements) {
            Object key = keyOf.apply(list.get(p.index()));
            var slot = realized.get(key);
            if (slot == null || slot.parent() != this) {
                needsReconcile = true;
                continue;
            }
            slot.configure(horiz, p.unmaskedExtent(), p.maskedExtent(), lastCrossExtent, cornerR);
            float mainStart = rtl ? lastMainExtent - p.maskedStart() - p.maskedExtent() : p.maskedStart();
            BoxConstraints slotLimits = horiz
                    ? BoxConstraints.tightFor(p.maskedExtent(), lastCrossExtent)
                    : BoxConstraints.tightFor(lastCrossExtent, p.maskedExtent());
            cx.layout(slot, slotLimits, false);
            cx.place(slot, horiz ? mainStart : 0f, horiz ? 0f : mainStart);
        }
        // Keep every mounted child measured even during a pending viewport-resize reconcile.
        var placedSet = new java.util.HashSet<Widget>(placements.size() * 2);
        for (var p : placements) {
            var slot = realized.get(keyOf.apply(list.get(p.index())));
            if (slot != null && slot.parent() == this) placedSet.add(slot);
        }
        for (var child : children()) {
            if (!placedSet.contains(child)) {
                cx.layout(child, BoxConstraints.tightFor(0f, 0f), false);
                cx.place(child, -10000f, -10000f);
                needsReconcile = true;
            }
        }

        if (needsReconcile && isMounted()) {
            var guard = mountGuard();
            runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) {
                    reconcileVisibleSlots();
                    markDirty(DirtyDomain.LAYOUT);
                    markDirty(DirtyDomain.PAINT);
                }
            });
        }
        return LayoutMetrics.of(total.width(), total.height());
    }

    /// Keyed realized item slot measuring content at unmasked focal extent while clipping to the dynamic mask.
    @NotNullByDefault
    private static final class RealizedSlot<T> extends ContainerWidget {
        /// Reactive item value signal.
        private final Signal<T> item;
        /// Reactive masked geometry telemetry signal.
        private final Signal<CarouselItemInfo> info;
        /// Rounded clipping container wrapping the centered unmasked content.
        private final BoxWidget clipBox = BoxWidget.create().clipContent(true);
        /// Inner centering host allowing content to retain unmasked focal width/height.
        private final UnmaskedHost host;
        /// Orientation flag.
        private boolean horizontal = true;
        /// Active masked clip extent.
        private float maskedExtent = 220f;
        /// Cross-axis extent.
        private float crossExtent = 220f;
        /// Dynamic rounded mask radius.
        private float cornerRadius = 28f;

        RealizedSlot(Signal<T> item, Signal<CarouselItemInfo> info, Widget content) {
            this.item = item;
            this.info = info;
            this.host = new UnmaskedHost(Objects.requireNonNull(content, "content"));
            clipBox.style(s -> s.bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(cornerRadius)));
            clipBox.child(host);
            children(clipBox);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        void updateIfChanged(T nextItem, CarouselItemInfo nextInfo) {
            if (!Objects.equals(item.peek(), nextItem)) item.set(nextItem);
            if (!Objects.equals(info.peek(), nextInfo)) info.set(nextInfo);
        }

        void configure(boolean horizontal, float unmaskedExtent, float maskedExtent,
                       float crossExtent, float cornerRadius) {
            this.horizontal = horizontal;
            this.maskedExtent = maskedExtent;
            this.crossExtent = crossExtent;
            this.cornerRadius = cornerRadius;
            host.configure(horizontal, unmaskedExtent, maskedExtent, crossExtent);
        }

        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.LIST_ITEM;
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = horizontal ? maskedExtent : crossExtent;
            float h = horizontal ? crossExtent : maskedExtent;
            var size = limits.constrain(new Size(w, h));
            cx.layout(clipBox, BoxConstraints.tightFor(size.width(), size.height()), false);
            cx.place(clipBox, 0f, 0f);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Child container measuring item content at unmasked focal extent and centering it inside the mask.
    @NotNullByDefault
    private static final class UnmaskedHost extends ContainerWidget {
        /// Orientation flag.
        private boolean horizontal = true;
        /// Unmasked focal extent preventing reflow while scrolling.
        private float unmaskedExtent = 220f;
        /// Active masked extent.
        private float maskedExtent = 220f;
        /// Cross-axis extent.
        private float crossExtent = 220f;

        UnmaskedHost(Widget content) {
            children(content);
        }

        void configure(boolean horizontal, float unmaskedExtent, float maskedExtent, float crossExtent) {
            this.horizontal = horizontal;
            this.unmaskedExtent = unmaskedExtent;
            this.maskedExtent = maskedExtent;
            this.crossExtent = crossExtent;
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var content = children().getFirst();
            float w = horizontal ? maskedExtent : crossExtent;
            float h = horizontal ? crossExtent : maskedExtent;
            var size = limits.constrain(new Size(w, h));
            if (size.width() <= 0f || size.height() <= 0f) {
                cx.layout(content, BoxConstraints.tightFor(size.width(), size.height()), false);
                cx.place(content, 0f, 0f);
                return LayoutMetrics.of(size.width(), size.height());
            }
            BoxConstraints contentLimits = horizontal
                    ? BoxConstraints.tightFor(unmaskedExtent, size.height())
                    : BoxConstraints.tightFor(size.width(), unmaskedExtent);
            cx.layout(content, contentLimits, false);
            float offset = (horizontal ? size.width() - unmaskedExtent : size.height() - unmaskedExtent) * 0.5f;
            cx.place(content, horizontal ? offset : 0f, horizontal ? 0f : offset);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
