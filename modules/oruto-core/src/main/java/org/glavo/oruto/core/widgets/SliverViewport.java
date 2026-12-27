package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.VirtualizationScope;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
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
@SuppressWarnings("exports")
@NotNullByDefault
public final class SliverViewport extends ContainerWidget
        implements ScrollableViewport, OverlayPainter, HoverBoundary, SliverHost {
    /// Final geometry and constraints used for placement and continuation checks.
    @NotNullByDefault
    private record Placement(Sliver sliver, SliverConstraints constraints, SliverGeometry geometry, double start) {}

    /// Main axis for all sections.
    private final ScrollAxis axis;
    /// Ordered document with unique section identities.
    private @Unmodifiable List<Sliver> sections = List.of();
    /// Invalidates the set of watched sources when the document is replaced.
    private final IntSignal revision = Signal.ofInt(0);
    /// Extra logical distance to realize on each side.
    private float overscan = 160;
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
    /// Whether each gesture advances at most one stop.
    private boolean scrollOne;
    /// Stop policy spanning the sections that offer item alignment.
    private final ScrollSnapPolicy itemStops = ScrollSnapPolicy.stops(this::itemStop);

    /// Creates a vertical viewport.
    public static SliverViewport create() { return vertical(); }

    /// Stacks sections from top to bottom.
    public static SliverViewport vertical() { return new SliverViewport(ScrollAxis.VERTICAL); }

    /// Stacks sections from left to right.
    public static SliverViewport horizontal() { return new SliverViewport(ScrollAxis.HORIZONTAL); }

    /// Connects the single active axis to the shared scroll driver and overlay.
    private SliverViewport(ScrollAxis axis) {
        this.axis = axis;
        position = new AxisScrollPosition(axis, this::scrollOffset, () -> 0, this::limit,
                this::viewportExtent, this::contentExtent, this::scrollTo);
        boolean horizontal = axis == ScrollAxis.HORIZONTAL;
        driver = new ScrollDriver(this, DirtyDomain.LAYOUT, () -> horizontal ? 1 : 0, bars::isDragging,
                horizontal ? this::stops : () -> ScrollSnapPolicy.NONE,
                horizontal ? () -> ScrollSnapPolicy.NONE : this::stops,
                this::scrollOne, (x, y) -> setOffset(horizontal ? x : y));
        position.bindDriver(this::overscroll, this::animateTo);
        onPointer(EventPhase.CAPTURING, bars::pointer);
        onPointer(EventPhase.AT_TARGET, bars::pointer);
    }

    /// Main axis of the document.
    @Override public ScrollAxis axis() { return axis; }

    /// Immutable snapshot in document order.
    public @Unmodifiable List<Sliver> slivers() { return sections; }

    /// Replaces the entire document, retaining descriptors present in both compositions.
    public SliverViewport slivers(Sliver... slivers) { return slivers(List.of(slivers)); }

    /// Replaces the document. Section keys must be unique within a viewport.
    public SliverViewport slivers(List<? extends Sliver> slivers) {
        checkMutation();
        @Unmodifiable List<Sliver> next = List.<Sliver>copyOf(slivers);
        validateSections(next);
        if (isMounted()) {
            var retained = new IdentityHashMap<Sliver, Boolean>();
            for (var section : next) retained.put(section, true);
            attachSections(next);
            rememberAnchor();
            for (var old : sections) if (!retained.containsKey(old)) old.detach(this);
        }
        sections = next;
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
            for (var section : sections) previous.put(section, true);
            for (var section : next) if (!previous.containsKey(section)) section.detach(this);
            throw failure;
        }
    }

    /// Appends a document section.
    public SliverViewport add(Sliver sliver) {
        var next = new ArrayList<>(sections);
        next.add(sliver);
        return slivers(next);
    }

    /// Appends a persistent widget section.
    public SliverViewport add(Widget widget) { return add(Sliver.of(widget)); }

    /// Direct child slots belong to the section layout.
    @Override public SliverViewport children(Widget... widgets) {
        throw new UnsupportedOperationException("Use slivers(...) or add(...)");
    }

    /// Sets the extra realization distance on each side of the viewport.
    public SliverViewport overscanExtent(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid overscan");
        overscan = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Limits new row mounts across the entire viewport.
    public SliverViewport maxRealizationsPerCommit(int value) {
        checkMutation();
        if (value <= 0) throw new IllegalArgumentException("Invalid realization budget");
        budget = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Follows appends at the trailing edge until the reader scrolls away.
    public SliverViewport anchorGravity(AnchorGravity value) {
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
    public SliverViewport controller(@Nullable ScrollController controller) {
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
        double start = 0;
        double best = reference;
        double distance = Double.POSITIVE_INFINITY;
        for (var section : sections) {
            double stop = section.findSnapStop(reference - start, direction, viewport, start, metrics.maxScrollExtent());
            double delta = stop - reference;
            if ((direction == 0 || direction * delta > 0) && Math.abs(delta) < distance) {
                best = stop;
                distance = Math.abs(delta);
            }
            start += section.estimatedExtent();
        }
        return best;
    }

    /// Whether each gesture moves at most one stop.
    public boolean scrollOne() { return scrollOne; }

    /// Limits snapping to adjacent stops.
    public SliverViewport scrollOne(boolean value) {
        checkMutation();
        scrollOne = value;
        return this;
    }

    /// Animates the absolute logical offset.
    public SliverViewport animateTo(double next, Duration duration) {
        checkMutation();
        driver.animateTo(axis, next, duration);
        return this;
    }

    /// Shared input, chaining and physics configuration.
    public ScrollBehavior behavior() { return driver.behavior(); }

    /// Replaces the user input and physics configuration.
    public SliverViewport behavior(ScrollBehavior value) {
        checkMutation();
        driver.behavior(value);
        return this;
    }

    /// Current boundary response and coasting model.
    public ScrollPhysics physics() { return behavior().physics(); }

    /// Changes boundary and coasting behavior independently of snap alignment.
    public SliverViewport physics(ScrollPhysics value) { return behavior(behavior().withPhysics(value)); }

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
    public SliverViewport scrollChaining(boolean value) {
        return behavior(behavior().withScrollChaining(value));
    }

    /// Whether touch drags can scroll the viewport.
    public boolean touchDragEnabled() { return behavior().touchDragEnabled(); }

    /// Sets whether touch drags can scroll the viewport.
    public SliverViewport touchDragEnabled(boolean value) {
        return behavior(behavior().withTouchDragEnabled(value));
    }

    /// Whether mouse and pen drags can scroll the viewport.
    public boolean pointerDragEnabled() { return behavior().pointerDragEnabled(); }

    /// Sets whether mouse and pen drags can scroll the viewport.
    public SliverViewport pointerDragEnabled(boolean value) {
        return behavior(behavior().withPointerDragEnabled(value));
    }

    /// Explicit stop policy, or null to use the alignment settings.
    private @Nullable ScrollSnapPolicy snapPolicy;

    /// Explicit stop policy, if set.
    public @Nullable ScrollSnapPolicy snapPolicy() { return snapPolicy; }

    /// Overrides automatic stop selection until cleared.
    public SliverViewport snapPolicy(@Nullable ScrollSnapPolicy value) {
        checkMutation();
        snapPolicy = value;
        return this;
    }

    /// Aligns the viewport to its nearest configured stops.
    public SliverViewport snapToNearest() {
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

    /// Supersedes pending anchors without scheduling a second driver update.
    private void setOffset(double next) {
        reading = null;
        seekSection = null;
        requested = true;
        pinned = false;
        moveTo(Math.max(0, next));
    }

    /// Requests an absolute position, including before first mount.
    public SliverViewport scrollTo(double next) {
        checkMutation();
        if (!Double.isFinite(next)) throw new IllegalArgumentException("Nonfinite scroll offset");
        driver.cancelMotion();
        setOffset(next);
        position.notifyMetricsChanged();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Moves by a logical distance.
    public SliverViewport scrollBy(double delta) { return scrollTo(offset + delta); }

    /// Seeks to a section's leading edge if present at the next layout.
    public SliverViewport scrollToSection(Object sectionKey) {
        Objects.requireNonNull(sectionKey);
        scrollTo(offset);
        seekSection = sectionKey;
        return this;
    }

    /// Seeks by stable identity, leaving the position unchanged if the key is absent at layout.
    public SliverViewport scrollToKey(Object sectionKey, Object itemKey, double intraItemOffsetDp) {
        var target = new SliverAnchor(sectionKey, itemKey, intraItemOffsetDp);
        scrollTo(offset);
        reading = target;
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

    /// Attaches descriptors and tracks both composition and current source dependencies.
    @Override protected void onMount() {
        direction = SliverScrollDirection.IDLE;
        position.mount(runtime(), initial -> {
            if (!requested) setOffset(initial);
        });
        validateSections(sections);
        attachSections(sections);
        watchLayout(() -> {
            revision.get();
            for (var section : sections) section.watchSources();
        });
    }

    /// Updates retained slot inputs before layout.
    @Override protected void onReconcile() {
        rememberAnchor();
        for (var section : sections) section.reconcile(this);
    }

    /// Releases motion, subscriptions and all mount-scoped slots.
    @Override protected void onUnmount() {
        position.unmount();
        driver.onUnmount();
        bars.reset();
        for (var section : sections) section.detach(this);
        clearGenerated();
        viewport = 0;
        content = 0;
        reading = null;
        seekSection = null;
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
        content = 0;
        for (var section : sections) {
            if (seekSection != null && section.key().equals(seekSection)) target = content;
            if (reading != null && section.key().equals(reading.sectionKey())) {
                double local = section.resolveAnchorOffset(reading.itemKey(), reading.intraItemOffsetDp());
                if (Double.isFinite(local)) target = content + local;
            }
            content += section.estimatedExtent();
        }
        moveTo(pinned ? limit() : Math.clamp(target, 0, limit()));
    }

    /// Translates document-wide paint and cache windows into section-local coordinates.
    private SliverConstraints window(double start, double painted, double overlap) {
        double local = Math.max(0, offset - start);
        double cacheOrigin = -Math.min(local, overscan);
        double cache = viewport == 0 ? 0 : Math.max(0, offset + viewport + overscan - start - (local + cacheOrigin));
        return new SliverConstraints(axis, local, cross, viewport, Math.max(0, viewport - painted),
                cacheOrigin, cache, overlap, direction);
    }

    /// Collects the entire slot sequence before applying a single structural change.
    private void realize(VirtualizationScope scope) {
        var realized = new ArrayList<Widget>();
        double start = 0;
        int remaining = budget;
        for (var section : sections) {
            var constraints = window(start, Math.max(0, start - offset), 0);
            remaining = section.collectSlots(this, constraints, remaining, realized);
            start += section.estimatedExtent();
        }
        if (!children().equals(realized)) scope.slots(realized.toArray(Widget[]::new));
    }

    /// Resolves overlap and correction requests without remeasuring any widget.
    private List<Placement> geometry() {
        var placements = new ArrayList<Placement>(sections.size());
        for (int pass = 0; pass < 3; pass++) {
            placements.clear();
            double start = 0;
            double laidOut = 0;
            double paintEnd = 0;
            for (var section : sections) {
                var constraints = window(start, laidOut, paintEnd - laidOut);
                var geometry = section.computeGeometry(constraints);
                if (geometry.scrollOffsetCorrection() != 0) {
                    moveTo(Math.clamp(offset + geometry.scrollOffsetCorrection(), 0, limit()));
                    break;
                }
                placements.add(new Placement(section, constraints, geometry, start));
                start += geometry.scrollExtent();
                paintEnd = Math.max(paintEnd, laidOut + geometry.paintOrigin() + geometry.paintExtent());
                laidOut += geometry.layoutExtent();
            }
            if (placements.size() == sections.size()) return placements;
        }
        throw new IllegalStateException("Sliver scroll corrections did not converge");
    }

    /// Measures the estimated window once, then places it against corrected document geometry.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var size = ScrollView.viewport(constraints);
        rememberAnchor();
        viewport = axis == ScrollAxis.VERTICAL ? size.height() : size.width();
        cross = axis == ScrollAxis.VERTICAL ? size.width() : size.height();
        double fallback = offset;
        restore(fallback);
        runtime().withVirtualization(this, this::realize);
        var childConstraints = axis == ScrollAxis.VERTICAL
                ? new BoxConstraints(cross, cross, 0, Float.POSITIVE_INFINITY)
                : new BoxConstraints(0, Float.POSITIVE_INFINITY, cross, cross);
        for (var section : sections) section.measureRealized(cx, childConstraints, axis);
        restore(fallback);
        var placements = geometry();
        pinned = gravity == AnchorGravity.END && offset >= limit();
        reading = null;
        seekSection = null;
        requested = false;
        origin = Math.floor(offset * cx.scaleFactor()) / cx.scaleFactor();
        boolean more = false;
        for (var placement : placements) {
            var section = placement.sliver();
            section.placeRealized(cx, placement.constraints(), placement.geometry(), placement.start(), origin, axis);
            more |= section.needsContinuation(placement.constraints());
        }
        if (more) cx.requestNextLayout();
        position.notifyMetricsChanged();
        return size;
    }

    /// Scroll chrome stays in viewport coordinates.
    private final OverlayBars bars = new OverlayBars(this, this::runtime);

    /// Changes visual and pointer availability without affecting wheel scrolling.
    public SliverViewport scrollBarPolicy(ScrollBarPolicy policy) {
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
