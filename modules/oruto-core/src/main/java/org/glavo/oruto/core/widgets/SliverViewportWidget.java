package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.VirtualizationScope;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/// A single scroll position shared by persistent widgets and virtualized sections.
/// Sections share one realization budget. Measured length changes preserve the reading key.
@NotNullByDefault
public final class SliverViewportWidget extends ContainerWidget
        implements ScrollableViewport, BringIntoViewParticipant, OverlayPainter, HoverBoundary, SliverHost {
    /// Elevated direct slots never enter the global overlay registry.
    private final IdentityHashMap<Widget, Integer> elevatedSlots = new IdentityHashMap<>();
    /// Mount and source dependencies, including nested descriptors.
    private @Unmodifiable List<Sliver> descriptors = List.of();
    /// Shared window accounting for this composition.
    private SliverFlow flow = new SliverFlow(List.of());

    /// Main axis for all sections.
    private final ScrollAxis axis;
    /// Ordered document with unique section identities.
    private @Unmodifiable List<Sliver> sections = List.of();
    /// Invalidates the set of watched sources when the document is replaced.
    private final IntSignal revision = Signal.ofInt(0);
    /// Extra logical distance to realize on each side.
    private float overscan = 160;
    /// Direction-aware velocity-weighted idle prefetch coordinator.
    private final VirtualPrefetchController prefetch = new VirtualPrefetchController();
    /// Whether a deferred prefetch turn was queued when this viewport hibernated.
    private boolean resumePrefetchOnActivate;
    /// Transient realization state shared with {@link SliverSlots} during one {@code collect} pass.
    private @Nullable PrefetchPass activePrefetchPass;

    /// Package-private per-pass state tracking visible vs deferred idle prefetch realization.
    @NotNullByDefault
    static final class PrefetchPass {
        final VirtualPrefetchController prefetch;
        final boolean deferred;
        final int direction;
        int remainingIdleBudget;
        boolean visibleMissing;
        boolean prefetchMissing;
        int prefetchedNow;
        final HashSet<Object> liveKeys = new HashSet<>();

        PrefetchPass(VirtualPrefetchController prefetch, boolean deferred, int direction, int idleBudget) {
            this.prefetch = prefetch;
            this.deferred = deferred;
            this.direction = direction;
            this.remainingIdleBudget = idleBudget;
        }
    }

    /// Returns the active prefetch pass while collecting slots, or {@code null} when disabled.
    @Nullable PrefetchPass activePrefetchPass() {
        return activePrefetchPass;
    }

    /// Returns the active {@link VirtualPrefetchPolicy}.
    public VirtualPrefetchPolicy prefetchPolicy() {
        return prefetch.policy();
    }

    /// Configures direction-aware idle prefetching (defaults to {@link VirtualPrefetchPolicy#DISABLED}).
    public SliverViewportWidget prefetchPolicy(VirtualPrefetchPolicy policy) {
        checkMutation();
        prefetch.policy(Objects.requireNonNull(policy, "policy"));
        if (isMounted()) markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns read-only prefetch telemetry for this viewport.
    public VirtualPrefetchStats prefetchStats() {
        return prefetch.stats();
    }
    /// Maximum new virtual rows per layout across all sections.
    private int budget = 32;
    /// Preferred document edge when content changes.
    private AnchorGravity gravity = AnchorGravity.START;
    /// Whether the last layout followed the trailing edge.
    private boolean pinned;
    /// A manual seek takes precedence over automatic anchoring.
    private boolean requested;
    /// Section-only target for the next layout.
    private @Nullable Object seekSection;
    /// Leading clearance requested for the next section or key seek.
    private double seekInset;
    /// Explicit item seek or reading position saved before structural changes.
    private @Nullable SliverAnchor reading;
    /// Absolute logical document position.
    private double offset;
    /// Pixel-aligned coordinate shared by all realized slots.
    private double origin;
    /// Estimated document length including measured corrections.
    private double content;
    /// Visible main-axis length.
    private float viewport;
    /// Tight cross-axis length.
    private float cross;
    /// Most recent logical movement.
    private SliverScrollDirection direction = SliverScrollDirection.IDLE;
    /// Live controller attachment.
    private final AxisScrollPosition position;
    /// Shared wheel, gesture and animation behavior.
    private final ScrollDriver driver;
    /// Header descriptors attached to the current document, including scoped headers.
    private @Unmodifiable List<SliverHeader> headers = List.of();
    /// Whether the driver should observe idle transitions for this document.
    private boolean observing;
    /// Only movement since the last interruption can initiate a snap.
    private boolean moved;
    /// One finite reveal clock shared by all floating headers on this viewport.
    private @Nullable HeaderSnapMotion snapMotion;
    /// Whether each gesture advances at most one stop.
    private boolean scrollOne;
    /// Stop policy spanning the sections that offer item alignment.
    private final ScrollSnapPolicy itemStops = ScrollSnapPolicy.stops(this::itemStop);

    /// Creates a vertical viewport.
    public static SliverViewportWidget create() { return vertical(); }

    /// Stacks sections from top to bottom.
    public static SliverViewportWidget vertical() { return new SliverViewportWidget(ScrollAxis.VERTICAL); }

    /// Stacks sections from left to right.
    public static SliverViewportWidget horizontal() { return new SliverViewportWidget(ScrollAxis.HORIZONTAL); }

    /// Connects the single active axis to the shared scroll driver and overlay.
    private SliverViewportWidget(ScrollAxis axis) {
        transactionPolicy(TransactionPolicy.IGNORE_IMPLICIT);
        this.axis = axis;
        position = new AxisScrollPosition(axis, this::scrollOffset, () -> 0, this::limit,
                this::viewportExtent, this::contentExtent, this::scrollTo).bindOwner(this);
        boolean horizontal = axis == ScrollAxis.HORIZONTAL;
        onPointer(EventPhase.CAPTURING, this::interruptHeaders);
        onPointer(EventPhase.AT_TARGET, this::interruptHeaders);
        driver = new ScrollDriver(this, DirtyDomain.LAYOUT, () -> horizontal ? 1 : 0, bars::isDragging,
                horizontal ? this::stops : () -> ScrollSnapPolicy.NONE,
                horizontal ? () -> ScrollSnapPolicy.NONE : this::stops,
                this::scrollOne, (x, y) -> travel(horizontal ? x : y));
        position.bindDriver(this::overscroll, this::animateTo);
        onPointer(EventPhase.CAPTURING, bars::pointer);
        onPointer(EventPhase.AT_TARGET, bars::pointer);
    }

    /// Main axis of the document.
    @Override public ScrollAxis axis() { return axis; }

    /// Immutable snapshot in document order.
    public @Unmodifiable List<Sliver> slivers() { return sections; }

    /// Replaces the entire document, retaining descriptors present in both compositions.
    public SliverViewportWidget slivers(Sliver... slivers) { return slivers(List.of(slivers)); }

    /// Replaces the document. Section keys must be unique within a viewport.
    public SliverViewportWidget slivers(List<? extends Sliver> slivers) {
        checkMutation();
        @Unmodifiable List<Sliver> next = List.<Sliver>copyOf(slivers);
        var all = new ArrayList<Sliver>();
        for (var section : next) section.register(all);
        @Unmodifiable List<Sliver> registered = List.copyOf(all);
        validateSections(registered);
        if (isMounted()) {
            var retained = new IdentityHashMap<Sliver, Boolean>();
            for (var section : registered) retained.put(section, true);
            attachSections(registered);
            rememberAnchor();
            for (var old : descriptors) if (!retained.containsKey(old)) old.detach(this);
        }
        interruptSnap();
        sections = next;
        descriptors = registered;
        headers = registered.stream().filter(section -> section instanceof SliverHeader)
                .map(section -> (SliverHeader) section).toList();
        observeHeaders();
        flow = new SliverFlow(next);
        if (isMounted()) {
            revision.inc();
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Rejects ambiguous anchors, including keys changed before mount.
    private void validateSections(@Unmodifiable List<Sliver> next) {
        var keys = new HashSet<>();
        for (var section : next) {
            if (!keys.add(section.key())) throw new IllegalArgumentException("Duplicate section key");
            if (isMounted()) section.checkOwner(this);
        }
    }

    /// Rolls back new attachments if a section fails to initialize.
    private void attachSections(@Unmodifiable List<Sliver> next) {
        try {
            for (var section : next) section.attach(this);
        } catch (RuntimeException | Error failure) {
            var previous = new IdentityHashMap<Sliver, Boolean>();
            for (var section : descriptors) previous.put(section, true);
            for (var section : next) if (!previous.containsKey(section)) section.detach(this);
            throw failure;
        }
    }

    /// Appends a document section.
    public SliverViewportWidget add(Sliver sliver) {
        var next = new ArrayList<>(sections);
        next.add(sliver);
        return slivers(next);
    }

    /// Appends a persistent widget section.
    public SliverViewportWidget add(Widget widget) { return add(Sliver.of(widget)); }

    /// Direct child slots belong to the section layout.
    @Override public SliverViewportWidget children(WidgetSource... sources) {
        throw new UnsupportedOperationException("Use slivers(...) or add(...)");
    }

    /// Sets the extra realization distance on each side of the viewport.
    public SliverViewportWidget overscanExtent(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid overscan");
        overscan = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Limits new row mounts across the entire viewport.
    public SliverViewportWidget maxRealizationsPerCommit(int value) {
        checkMutation();
        if (value <= 0) throw new IllegalArgumentException("Invalid realization budget");
        budget = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Follows appends at the trailing edge until the reader scrolls away.
    public SliverViewportWidget anchorGravity(AnchorGravity value) {
        checkMutation();
        gravity = Objects.requireNonNull(value);
        pinned = value == AnchorGravity.END && !requested && offset >= limit();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Creates inputs scoped to this viewport mount.
    @Override public <T> RowBinding<T> bindRow(T value, int position) {
        return super.bindRow(value, position);
    }

    /// Updates private inputs only during this viewport's reconciliation.
    @Override public <T> void updateRow(RowBinding<T> binding, T value, int position) {
        super.updateRow(binding, value, position);
    }

    /// Invalidates the document after descriptor changes.
    @Override public void markNeedsLayout() {
        checkMutation();
        markDirty(DirtyDomain.LAYOUT);
    }

    /// Binds a controller to the active axis.
    public SliverViewportWidget controller(@Nullable ScrollController controller) {
        checkMutation();
        position.controller(controller);
        return this;
    }

    /// Logical horizontal position for horizontal documents.
    @Override public @Nullable ScrollPosition horizontalScrollPosition() {
        return axis == ScrollAxis.HORIZONTAL ? position : null;
    }

    /// Logical vertical position for vertical documents.
    @Override public @Nullable ScrollPosition verticalScrollPosition() {
        return axis == ScrollAxis.VERTICAL ? position : null;
    }

    /// Horizontal projection relative to the placement origin.
    @Override public double scrollTranslationX() {
        return axis == ScrollAxis.HORIZONTAL ? localScrollOffset() + driver.overscrollX() : 0;
    }

    /// Vertical projection relative to the placement origin.
    @Override public double scrollTranslationY() {
        return axis == ScrollAxis.VERTICAL ? localScrollOffset() + driver.overscrollY() : 0;
    }

    /// Selects explicit stops or the current section policies.
    private ScrollSnapPolicy stops() {
        if (snapPolicy != null) return snapPolicy;
        double start = 0;
        for (var section : sections) {
            if (Double.isFinite(section.findSnapStop(offset - start, 0, viewport, start, limit()))) return itemStops;
            start += section.estimatedExtent();
        }
        return ScrollSnapPolicy.NONE;
    }

    /// Compares section candidates in document coordinates.
    private double itemStop(ScrollMetrics metrics, double reference, int direction) {
        double best = SliverFlow.stop(sections, reference, direction, viewport, 0, metrics.maxScrollExtent());
        return Double.isFinite(best) ? best : reference;
    }

    /// Whether each gesture moves at most one stop.
    public boolean scrollOne() { return scrollOne; }

    /// Limits snapping to adjacent stops.
    public SliverViewportWidget scrollOne(boolean value) {
        checkMutation();
        scrollOne = value;
        return this;
    }

    /// Animates the absolute logical offset.
    public SliverViewportWidget animateTo(double next, Duration duration) {
        checkMutation();
        interruptSnap();
        driver.animateTo(axis, next, duration);
        return this;
    }

    /// Installs or clears an optional {@link InertiaModifier} on this viewport's active axis.
    public SliverViewportWidget inertiaModifier(@Nullable InertiaModifier modifier) {
        checkMutation();
        if (axis == ScrollAxis.HORIZONTAL) driver.inertiaModifierX(modifier);
        else driver.inertiaModifierY(modifier);
        return this;
    }

    /// Scrolls along this viewport's axis to reveal a bubbling target and relays upward.
    @Override public void handleBringIntoView(BringIntoViewEvent event) {
        Rect rect = event.targetRect();
        BringIntoViewOptions options = event.options();
        boolean horiz = axis == ScrollAxis.HORIZONTAL;
        double vpStart = 0d;
        double vpExtent = viewport;
        @Nullable Rect uv = event.unobscuredViewport();
        if (uv != null) {
            double uvStart = horiz ? uv.x() : uv.y();
            double uvEnd = uvStart + (horiz ? uv.width() : uv.height());
            double clampedStart = Math.max(0d, uvStart);
            double clampedEnd = Math.min(viewport, uvEnd);
            if (clampedEnd > clampedStart) {
                vpStart = clampedStart;
                vpExtent = clampedEnd - clampedStart;
            }
        }
        double raw = BringIntoViewOptions.computeAxisDelta(
                (horiz ? rect.x() : rect.y()) - vpStart,
                horiz ? rect.width() : rect.height(),
                vpExtent,
                horiz ? options.horizontalAlignmentRatio() : options.verticalAlignmentRatio());
        double next = raw == 0d ? offset : Math.clamp(offset + raw, 0d, limit());
        double applied = next - offset;
        if (applied != 0d) {
            if (options.animate() && animationsEnabled()) {
                animateTo(next, Duration.ofMillis(200));
            } else {
                scrollTo(next);
            }
            event.setTargetRect(horiz
                    ? new Rect(rect.x() - (float) applied, rect.y(), rect.width(), rect.height())
                    : new Rect(rect.x(), rect.y() - (float) applied, rect.width(), rect.height()));
            event.markRevealed();
        }
    }

    /// Shared input, chaining and physics configuration.
    public ScrollBehavior behavior() { return driver.behavior(); }

    /// Replaces the user input and physics configuration.
    public SliverViewportWidget behavior(ScrollBehavior value) {
        checkMutation();
        driver.behavior(value);
        return this;
    }

    /// Current boundary response and coasting model.
    public ScrollPhysics physics() { return behavior().physics(); }

    /// Changes boundary and coasting behavior independently of snap alignment.
    public SliverViewportWidget physics(ScrollPhysics value) { return behavior(behavior().withPhysics(value)); }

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
    public SliverViewportWidget scrollChaining(boolean value) {
        return behavior(behavior().withScrollChaining(value));
    }

    /// Whether touch drags can scroll the viewport.
    public boolean touchDragEnabled() { return behavior().touchDragEnabled(); }

    /// Sets whether touch drags can scroll the viewport.
    public SliverViewportWidget touchDragEnabled(boolean value) {
        return behavior(behavior().withTouchDragEnabled(value));
    }

    /// Whether mouse and pen drags can scroll the viewport.
    public boolean pointerDragEnabled() { return behavior().pointerDragEnabled(); }

    /// Sets whether mouse and pen drags can scroll the viewport.
    public SliverViewportWidget pointerDragEnabled(boolean value) {
        return behavior(behavior().withPointerDragEnabled(value));
    }

    /// Explicit stop policy, or null to use the alignment settings.
    private @Nullable ScrollSnapPolicy snapPolicy;

    /// Explicit stop policy, if set.
    public @Nullable ScrollSnapPolicy snapPolicy() { return snapPolicy; }

    /// Overrides automatic stop selection until cleared.
    public SliverViewportWidget snapPolicy(@Nullable ScrollSnapPolicy value) {
        checkMutation();
        snapPolicy = value;
        return this;
    }

    /// Aligns the viewport to its nearest configured stops.
    public SliverViewportWidget snapToNearest() {
        checkMutation();
        driver.snapToNearest();
        return this;
    }

    /// Viewport intrinsic contribution is decoupled from whichever rows are realized.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return 0;
    }

    /// Logical document coordinate, clamped during layout.
    public double scrollOffset() { return offset; }

    /// Residual travel relative to the placement origin.
    public double localScrollOffset() { return offset - origin; }

    /// Document length including estimates for unseen items.
    public double contentExtent() { return content; }

    /// Last measured main-axis viewport length.
    public float viewportExtent() { return viewport; }

    /// Signed visual displacement outside logical bounds.
    public double overscroll() { return axis == ScrollAxis.VERTICAL ? driver.overscrollY() : driver.overscrollX(); }

    /// Last legal leading coordinate.
    private double limit() { return Math.max(0, content - viewport); }

    /// Records movement independently of the floating origin.
    private void moveTo(double next) {
        if (next > offset) direction = SliverScrollDirection.REVERSE;
        if (next < offset) direction = SliverScrollDirection.FORWARD;
        offset = next;
    }

    /// Routes only driver travel to floating headers. Structural corrections bypass this path.
    private void travel(double next) {
        double delta = next - offset;
        if (delta != 0 && !headers.isEmpty()) {
            if (snapMotion != null) snapMotion.active = false;
            for (var header : headers) header.travel(delta);
            moved = true;
        }
        setOffset(next);
    }

    /// Avoids wheel alarms entirely for documents without snap-reveal headers.
    private void observeHeaders() {
        boolean enabled = false;
        for (var header : headers) enabled |= header.isSnap();
        if (enabled == observing) return;
        observing = enabled;
        driver.scrollActivityListener(enabled ? this::scrollActivity : null);
        if (!enabled) interruptSnap();
    }

    /// A fresh contact or wheel sample takes precedence over header animation.
    private void interruptHeaders(RoutedEventContext<PointerEvent> context) {
        var action = context.event().action();
        if (action == PointerAction.DOWN) interruptSnap();
        else if (action == PointerAction.SCROLL && snapMotion != null && snapMotion.active) interruptSnap();
    }

    /// Cancels any pending reveal without treating the interruption as a gesture end.
    private void interruptSnap() {
        moved = false;
        if (snapMotion != null) snapMotion.active = false;
        for (var header : headers) header.interrupt();
    }

    /// Starts settling only after the final drag, wheel or coasting sample.
    private void scrollActivity(boolean active) {
        if (active || !moved || !isMounted()) return;
        moved = false;
        // Disposing a captured drag during reconciliation must not start another animation.
        if (runtime().currentPhase() == CommitPhase.STRUCTURAL_RECONCILIATION) return;
        boolean animate = false;
        for (var header : headers) animate |= header.beginSnap();
        if (!animate) return;
        if (!animationsEnabled()) {
            for (var header : headers) header.sampleSnap(1);
            if (runtime().currentPhase() == CommitPhase.REACTIVE_PROPAGATION) {
                runtime().invalidateTickerOwner(this, DirtyDomain.LAYOUT);
            } else {
                markNeedsLayout();
            }
            return;
        }
        if (snapMotion == null) {
            snapMotion = new HeaderSnapMotion();
            runtime().addTicker(mountScope(), snapMotion);
        }
        snapMotion.start = runtime().currentPhase() == CommitPhase.REACTIVE_PROPAGATION
                ? runtime().frameTimeNanos() : Long.MIN_VALUE;
        snapMotion.active = true;
        runtime().notifyTickerActive();
    }

    /// A single mount-scoped cubic ease-out invalidates layout in the current frame.
    @NotNullByDefault
    private final class HeaderSnapMotion implements FrameTicker {
        /// First sample time on the animation clock, independent of wheel debounce time.
        private long start;
        /// Whether more samples are required.
        private boolean active;

        /// Stops requesting frames at completion or interruption.
        @Override public boolean isActive() { return active; }

        /// Advances the reveal over 180 milliseconds.
        @Override public void tick(long now) {
            if (start == Long.MIN_VALUE) start = now;
            double t = !animationsEnabled() ? 1
                    : Math.clamp((now - start) / 180_000_000d, 0, 1);
            double rest = 1 - t;
            for (var header : headers) header.sampleSnap(1 - rest * rest * rest);
            active = t < 1;
            runtime().invalidateTickerOwner(SliverViewportWidget.this, DirtyDomain.LAYOUT);
        }
    }

    /// Supersedes pending anchors without scheduling a second driver update.
    private void setOffset(double next) {
        reading = null;
        seekSection = null;
        seekInset = 0;
        requested = true;
        pinned = false;
        moveTo(Math.max(0, next));
    }

    /// Requests an absolute position, including before first mount.
    public SliverViewportWidget scrollTo(double next) {
        checkMutation();
        if (!Double.isFinite(next)) throw new IllegalArgumentException("Nonfinite scroll offset");
        interruptSnap();
        driver.cancelMotion();
        for (var header : headers) header.resetReveal();
        setOffset(next);
        position.notifyMetricsChanged();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Moves by a logical distance, revealing floating headers on reverse travel.
    public SliverViewportWidget scrollBy(double delta) {
        checkMutation();
        double next = offset + delta;
        if (!Double.isFinite(next)) throw new IllegalArgumentException("Nonfinite scroll offset");
        interruptSnap();
        driver.cancelMotion();
        travel(Math.max(0, next));
        position.notifyMetricsChanged();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Seeks to a section's leading edge if present at the next layout.
    public SliverViewportWidget scrollToSection(Object sectionKey) {
        return scrollToSection(sectionKey, 0);
    }

    /// Sum of the collapsed lengths of standalone pinned bars.
    public double pinnedHeaderExtent() {
        double extent = 0;
        for (var section : sections) {
            if (section instanceof SliverHeader header && header.isPinned()) extent += header.minExtent();
        }
        return extent;
    }

    /// Leaves a finite nonnegative clearance before the section's leading edge.
    public SliverViewportWidget scrollToSection(Object sectionKey, double leadingInsetDp) {
        Objects.requireNonNull(sectionKey);
        checkInset(leadingInsetDp);
        scrollTo(offset);
        seekSection = sectionKey;
        seekInset = leadingInsetDp;
        return this;
    }

    /// Seeks by stable identity, leaving the position unchanged if the key is absent at layout.
    public SliverViewportWidget scrollToKey(Object sectionKey, Object itemKey, double intraItemOffsetDp) {
        return scrollToKey(sectionKey, itemKey, intraItemOffsetDp, 0);
    }

    /// Rejects invalid clearance before changing any scroll state.
    private static void checkInset(double value) {
        if (!Double.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid leading inset");
    }

    /// Positions a keyed item below the requested leading clearance.
    public SliverViewportWidget scrollToKey(Object sectionKey, Object itemKey, double intraItemOffsetDp, double leadingInsetDp) {
        var target = new SliverAnchor(sectionKey, itemKey, intraItemOffsetDp);
        checkInset(leadingInsetDp);
        scrollTo(offset);
        reading = target;
        seekInset = leadingInsetDp;
        return this;
    }

    /// Stable reading position at the leading visible coordinate, if anchorable.
    public @Nullable SliverAnchor anchor() {
        if (viewport == 0) return null;
        double local = offset;
        for (var section : sections) {
            double extent = section.estimatedExtent();
            if (local < extent) return section.captureAnchor(local);
            local -= extent;
        }
        return null;
    }

    /// Saves the pre-edit position only once across batched changes.
    private void rememberAnchor() {
        if (!requested && !pinned && reading == null) reading = anchor();
    }

    /// Deferred deduplicated scroll-geometry observers attached on mount.
    private final List<Runnable> geometrySubscriptions = new ArrayList<>();

    /// Registers a deduplicated scroll-geometry observer bound to this viewport's mount lifetime.
    public <T> SliverViewportWidget onScrollGeometryChange(
            java.util.function.Function<ScrollMetrics, T> transform,
            java.util.function.BiConsumer<T, T> onChange) {
        Objects.requireNonNull(transform, "transform");
        Objects.requireNonNull(onChange, "onChange");
        Runnable attach = () -> position.onGeometryChange(mountScope(), transform, onChange);
        if (isMounted()) attach.run();
        else geometrySubscriptions.add(attach);
        return this;
    }

    /// Attaches descriptors and tracks both composition and current source dependencies.
    /// Optional key used to persist {@link SliverAnchor} in {@link Environment#SAVEABLE_STATE_REGISTRY}.
    private @Nullable String saveableKey;

    /// Configures an optional key for saving and restoring {@link SliverAnchor} across branch unmounts.
    public SliverViewportWidget saveableKey(@Nullable String key) {
        checkBeforeMount();
        if (key != null && key.isEmpty()) throw new IllegalArgumentException("saveableKey must not be empty");
        saveableKey = key;
        return this;
    }

    @Override protected void onMount() {
    super.onMount();
        direction = SliverScrollDirection.IDLE;
        if (saveableKey != null) {
            @Nullable var registry = environment().get(Environment.SAVEABLE_STATE_REGISTRY);
            if (registry != null) {
                var saver = org.glavo.oruto.core.saveable.StateSavers.sliverAnchor();
                @Nullable var restored = registry.consumeRestored(saveableKey, saver.snapshotType());
                if (restored != null && reading == null && seekSection == null) {
                    reading = restored;
                    seekInset = 0;
                    requested = true;
                    pinned = false;
                }
                registry.registerProvider(mountScope(), saveableKey, () -> {
                    @Nullable SliverAnchor current = anchor();
                    return current == null ? null : saver.save(current);
                });
            }
        }
        position.mount(runtime(), initial -> {
            if (!requested) setOffset(initial);
        });
        for (var sub : geometrySubscriptions) sub.run();
        validateSections(descriptors);
        attachSections(descriptors);
        watchLayout(() -> {
            revision.get();
            for (var section : descriptors) section.watchSources();
        });
    }

    /// Updates retained slot inputs before layout.
    @Override protected void onReconcile() {
        rememberAnchor();
        for (var section : descriptors) section.reconcile(this);
    }

    /// Cancels any pending deferred prefetch while hibernated in {@link ActivityMode#HIDDEN}.
    @Override protected void onDeactivate() {
        resumePrefetchOnActivate = prefetch.isDeferredPending();
        prefetch.cancel();
    }

    /// Resumes interrupted deferred prefetch when returning to visibility.
    @Override protected void onActivate(org.glavo.oruto.base.reactive.EffectScope activeScope) {
        if (resumePrefetchOnActivate) {
            resumePrefetchOnActivate = false;
            prefetch.scheduleIdlePrefetch(this);
        }
    }

    /// Releases motion, subscriptions and all mount-scoped slots.
    @Override protected void onUnmount() {
        resumePrefetchOnActivate = false;
        activePrefetchPass = null;
        prefetch.reset();
        interruptSnap();
        snapMotion = null;
        position.unmount();
        driver.onUnmount();
        bars.reset();
        for (var section : descriptors) section.detach(this);
        elevatedSlots.clear();
        clearGenerated();
        viewport = 0;
        content = 0;
        reading = null;
        seekSection = null;
        seekInset = 0;
        requested = false;
        direction = SliverScrollDirection.IDLE;
    }

    /// Section placement is clipped to this viewport.
    @Override public boolean isViewportClipBoundary() { return true; }

    /// Row baselines stay local to the document.
    @Override public boolean exportsDynamicBaseline() { return false; }

    /// Restores the same target against estimated and finally measured lengths.
    private void restore(double fallback) {
        double target = fallback;
        @Nullable Object key = reading == null ? seekSection : reading.sectionKey();
        content = 0;
        for (var section : sections) {
            if (key != null) {
                double local = section.locate(key, reading);
                if (Double.isFinite(local)) target = content + local - seekInset;
            }
            content += section.estimatedExtent();
        }
        moveTo(pinned ? limit() : Math.clamp(target, 0, limit()));
    }

    /// Whether any local header participates in the visual ordering.
    @Override public boolean hasLocalPaintPriority() { return !elevatedSlots.isEmpty(); }

    /// Local layers affect only painting and hit testing.
    @Override public int localPaintPriority(Widget child) { return elevatedSlots.getOrDefault(child, 0); }

    /// The document window before translating into individual sections.
    private SliverConstraints window() {
        if (!prefetch.policy().enabled()) {
            double leading = Math.min(offset, overscan);
            return new SliverConstraints(axis, offset, cross, viewport, viewport, -leading,
                    viewport == 0 ? 0 : leading + viewport + overscan, 0, direction);
        }
        var w = prefetch.computeWindow(offset, viewport, overscan, content);
        double leading = Math.max(0.0, offset - w.leadingKeepStart());
        double trailing = Math.max(0.0, w.trailingKeepEnd() - (offset + viewport));
        return new SliverConstraints(axis, offset, cross, viewport, viewport, -leading,
                viewport == 0 ? 0 : leading + viewport + trailing, 0, direction);
    }

    /// Visible-only window excluding off-screen prefetch bands.
    private SliverConstraints visibleWindow() {
        return new SliverConstraints(axis, offset, cross, viewport, viewport, 0, viewport, 0, direction);
    }

    /// Collects the entire slot sequence before applying a single structural change.
    private void realize(VirtualizationScope scope) {
        var realized = new ArrayList<Widget>();
        flow.collect(this, window(), budget, realized);
        if (!children().equals(realized)) scope.slots(realized.toArray(Widget[]::new));
    }

    /// Resolves overlap and correction requests without remeasuring any widget.
    private void geometry() {
        for (int pass = 0; pass < 3; pass++) {
            double correction = flow.compute(window());
            if (correction == 0) return;
            moveTo(Math.clamp(offset + correction, 0, limit()));
        }
        throw new IllegalStateException("Sliver scroll corrections did not converge");
    }

    /// Measures the estimated window once, then places it against corrected document geometry.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        observeHeaders();
        var size = ScrollViewWidget.viewport(constraints);
        rememberAnchor();
        viewport = axis == ScrollAxis.VERTICAL ? size.height() : size.width();
        cross = axis == ScrollAxis.VERTICAL ? size.width() : size.height();
        for (var section : descriptors) section.prepareLayout(cross, axis);
        double fallback = offset;
        restore(fallback);
        boolean prefetchEnabled = prefetch.policy().enabled();
        boolean deferredPass = prefetch.consumeDeferredPass();
        prefetch.observeScroll(offset, runtime().frameTimeNanos());
        @Nullable PrefetchPass pass = prefetchEnabled
                ? new PrefetchPass(prefetch, deferredPass, prefetch.direction(), prefetch.policy().idleBudgetPerFrame())
                : null;
        activePrefetchPass = pass;
        try {
            runtime().withVirtualization(this, this::realize);
        } finally {
            activePrefetchPass = null;
        }
        var childConstraints = axis == ScrollAxis.VERTICAL
                ? new BoxConstraints(cross, cross, 0, Float.POSITIVE_INFINITY)
                : new BoxConstraints(0, Float.POSITIVE_INFINITY, cross, cross);
        for (var section : sections) section.measureRealized(cx, childConstraints, axis);
        restore(fallback);
        geometry();
        pinned = gravity == AnchorGravity.END && offset >= limit();
        reading = null;
        seekSection = null;
        seekInset = 0;
        requested = false;
        origin = Math.floor(offset * cx.scaleFactor()) / cx.scaleFactor();
        flow.place(cx, 0, origin, axis, Double.POSITIVE_INFINITY);
        if (!elevatedSlots.isEmpty()) elevatedSlots.clear();
        flow.priorities(children(), elevatedSlots);
        if (pass == null) {
            if (flow.needsContinuation()) cx.requestNextLayout();
        } else {
            prefetch.retainPrefetched(pass.liveKeys::contains);
            if (pass.visibleMissing || flow.hasMissingIn(visibleWindow())) {
                cx.requestNextLayout();
            } else if (pass.prefetchMissing && (!deferredPass || pass.prefetchedNow > 0)) {
                prefetch.scheduleIdlePrefetch(this);
            }
        }
        position.notifyMetricsChanged();
        return size;
    }

    /// Scroll chrome stays in viewport coordinates.
    private final OverlayBars bars = new OverlayBars(this, this::runtime);

    /// Changes visual and pointer availability without affecting wheel scrolling.
    public SliverViewportWidget scrollBarPolicy(ScrollBarPolicy policy) {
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
