package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.Nullable;
import java.util.Objects;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import java.time.Duration;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.BringIntoViewEvent;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.scroll.BringIntoViewParticipant;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.scroll.ScrollBehavior;
import org.glavo.oruto.core.scroll.ScrollDriver;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.scroll.ScrollSnapPolicy;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;

/// A two-axis viewport. Scroll offsets are absolute logical content coordinates, without clamping.
@NotNullByDefault
public final class ScrollViewWidget extends ContainerWidget implements ScrollableViewport, BringIntoViewParticipant, org.glavo.oruto.core.scene.OverlayPainter, org.glavo.oruto.core.input.HoverBoundary {
    /// Allows a single moved child inside this scroll viewport.
    @Override
    public void validateMovedChild(Widget child) {
        if (!children().isEmpty()) {
            throw new IllegalArgumentException("Only one scroll child is supported");
        }
    }

    /// Deferred deduplicated scroll-geometry observers attached on mount.
    private final java.util.List<Runnable> geometrySubscriptions = new java.util.ArrayList<>();

    /// Registers a deduplicated 2D scroll-geometry observer bound to this view's mount lifetime.
    public <T> ScrollViewWidget onScrollGeometryChange(
            java.util.function.Function<org.glavo.oruto.core.scroll.ScrollGeometry, T> transform,
            java.util.function.BiConsumer<T, T> onChange) {
        Objects.requireNonNull(transform, "transform");
        Objects.requireNonNull(onChange, "onChange");
        Runnable attach = () -> {
            var hx = horizontalPosition.metricsSignal();
            var vy = verticalPosition.metricsSignal();
            @SuppressWarnings("unchecked")
            T[] prev = (T[]) new Object[1];
            boolean[] seeded = {false};
            mountScope().effect(() -> {
                var geom = org.glavo.oruto.core.scroll.ScrollGeometry.fromAxes(hx.get(), vy.get());
                T next = transform.apply(geom);
                if (!seeded[0]) {
                    seeded[0] = true;
                    prev[0] = next;
                    return;
                }
                if (!Objects.equals(prev[0], next)) {
                    T old = prev[0];
                    prev[0] = next;
                    onChange.accept(old, next);
                }
            });
        };
        if (isMounted()) attach.run();
        else geometrySubscriptions.add(attach);
        return this;
    }

    /// Optional key used to persist scroll offsets in {@link Environment#SAVEABLE_STATE_REGISTRY}.
    private @Nullable String saveableKey;

    /// Configures an optional key for saving and restoring scroll offsets across branch unmounts.
    public ScrollViewWidget saveableKey(@Nullable String key) {
        checkBeforeMount();
        if (key != null && key.isEmpty()) throw new IllegalArgumentException("saveableKey must not be empty");
        saveableKey = key;
        return this;
    }

    /// Attaches both axes before layout.
    @Override protected void onMount() {
    super.onMount();
        horizontalPosition.mount(runtime(), v -> scrollX = v);
        verticalPosition.mount(runtime(), v -> scrollY = v);
        if (saveableKey != null) {
            @Nullable var registry = environment().get(Environment.SAVEABLE_STATE_REGISTRY);
            if (registry != null) {
                var saver = org.glavo.oruto.core.saveable.StateSavers.scrollOffset2D();
                @Nullable var restored = registry.consumeRestored(saveableKey, saver.snapshotType());
                if (restored != null) {
                    scrollX = restored.x();
                    scrollY = restored.y();
                    horizontalPosition.notifyMetricsChanged();
                    verticalPosition.notifyMetricsChanged();
                }
                registry.registerProvider(mountScope(), saveableKey,
                        () -> saver.save(new org.glavo.oruto.core.saveable.StateSavers.ScrollOffsetSnapshot(scrollX, scrollY)));
            }
        }
        for (var sub : geometrySubscriptions) sub.run();
    }

    /// Children occupy the full logical document.
    @Override public double scrollTranslationX() { return scrollX + driver.overscrollX(); }

    /// Children occupy the full logical document.
    @Override public double scrollTranslationY() { return scrollY + driver.overscrollY(); }

    /// Seeks both axes with one motion cancellation.
    @Override public void jumpTo(double x, double y) { scrollTo(x, y); }

    /// Applies bounded travel without disturbing an untouched axis.
    @Override public boolean scrollByClamped(double dx, double dy) {
        if (!Double.isFinite(dx) || !Double.isFinite(dy)) throw new IllegalArgumentException("Nonfinite scroll");
        if (children().isEmpty()) return false;
        double x = dx == 0 ? scrollX : Math.clamp(scrollX + dx, 0d, maxX());
        double y = dy == 0 ? scrollY : Math.clamp(scrollY + dy, 0d, maxY());
        if (x == scrollX && y == scrollY) return false;
        scrollTo(x, y);
        return true;
    }

    /// Scrolls to reveal a bubbling target rectangle and relays the adjusted rectangle upward.
    @Override public void handleBringIntoView(BringIntoViewEvent event) {
        Rect rect = event.targetRect();
        BringIntoViewOptions options = event.options();
        double vpX = 0d, vpY = 0d, vpW = viewportWidth, vpH = viewportHeight;
        @Nullable Rect uv = event.unobscuredViewport();
        if (uv != null) {
            double left = Math.max(0d, uv.x());
            double top = Math.max(0d, uv.y());
            double right = Math.min(viewportWidth, uv.x() + uv.width());
            double bottom = Math.min(viewportHeight, uv.y() + uv.height());
            if (right > left && bottom > top) {
                vpX = left;
                vpY = top;
                vpW = right - left;
                vpH = bottom - top;
            }
        }
        double rawDx = BringIntoViewOptions.computeAxisDelta(rect.x() - vpX, rect.width(), vpW,
                options.horizontalAlignmentRatio());
        double rawDy = BringIntoViewOptions.computeAxisDelta(rect.y() - vpY, rect.height(), vpH,
                options.verticalAlignmentRatio());
        double nextX = rawDx == 0d ? scrollX : Math.clamp(scrollX + rawDx, 0d, maxX());
        double nextY = rawDy == 0d ? scrollY : Math.clamp(scrollY + rawDy, 0d, maxY());
        double appliedDx = nextX - scrollX;
        double appliedDy = nextY - scrollY;
        if (appliedDx != 0d || appliedDy != 0d) {
            if (options.animate() && animationsEnabled()) {
                animateTo(nextX, nextY, Duration.ofMillis(200));
            } else {
                jumpTo(nextX, nextY);
            }
            event.setTargetRect(new Rect(
                    rect.x() - (float) appliedDx,
                    rect.y() - (float) appliedDy,
                    rect.width(), rect.height()));
            event.markRevealed();
        }
    }

    /// Logical horizontal travel.
    private final AxisScrollPosition horizontalPosition = new AxisScrollPosition(
            ScrollAxis.HORIZONTAL, () -> this.scrollX, () -> 0, this::maxX,
            this::viewportWidth, this::contentWidth, v -> scrollTo(v, this.scrollY)).bindOwner(this);

    /// Current horizontal document position.
    @Override public ScrollPosition horizontalScrollPosition() { return horizontalPosition; }

    /// Binds an optional horizontal controller for this viewport's lifetime.
    public ScrollViewWidget horizontalController(@Nullable ScrollController controller) {
        checkMutation();
        horizontalPosition.controller(controller);
        return this;
    }

    /// Logical vertical travel.
    private final AxisScrollPosition verticalPosition = new AxisScrollPosition(
            ScrollAxis.VERTICAL, () -> this.scrollY, () -> 0, this::maxY,
            this::viewportHeight, this::contentHeight, v -> scrollTo(this.scrollX, v)).bindOwner(this);

    /// Current vertical document position.
    @Override public ScrollPosition verticalScrollPosition() { return verticalPosition; }

    /// Binds an optional vertical controller for this viewport's lifetime.
    public ScrollViewWidget verticalController(@Nullable ScrollController controller) {
        checkMutation();
        verticalPosition.controller(controller);
        return this;
    }

    /// Horizontal content coordinate at the viewport origin.
    private double scrollX;
    /// Vertical content coordinate at the viewport origin.
    private double scrollY;
    /// Last measured child extents for clamping interactive scroll input.
    private float contentWidth, contentHeight;
    /// Last measured viewport extents for clamping interactive scroll input.
    private float viewportWidth, viewportHeight;
    /// Whether the child width is constrained to the viewport width for vertical-only scrolling.
    private boolean fitWidth;
    /// Constrain height for horizontally scrolling columns.
    private boolean fitHeight;
    /// Whether layout has established the right-to-left starting edge.
    private boolean initializedRtlAnchor;
    /// Previous trailing limit for preserving distance from the right edge.
    private float previousMaxScrollX;

    /// Horizontal alignment of content stops.
    private ScrollSnapAlign snapAlignX = ScrollSnapAlign.NONE;

    /// Horizontal alignment of content stops.
    public ScrollSnapAlign snapAlignX() { return snapAlignX; }

    /// Sets horizontal alignment of content stops.
    public ScrollViewWidget snapAlignX(ScrollSnapAlign value) {
        checkMutation();
        snapAlignX = Objects.requireNonNull(value);
        return this;
    }

    /// Vertical alignment of content stops.
    private ScrollSnapAlign snapAlignY = ScrollSnapAlign.NONE;

    /// Vertical alignment of content stops.
    public ScrollSnapAlign snapAlignY() { return snapAlignY; }

    /// Sets vertical alignment of content stops.
    public ScrollViewWidget snapAlignY(ScrollSnapAlign value) {
        checkMutation();
        snapAlignY = Objects.requireNonNull(value);
        return this;
    }

    /// Horizontal stop spacing in logical pixels, or zero for child geometry.
    private float snapIntervalX;

    /// Horizontal stop spacing in logical pixels, or zero for child geometry.
    public float snapIntervalX() { return snapIntervalX; }

    /// Sets horizontal stop spacing in logical pixels, or zero for child geometry.
    public ScrollViewWidget snapIntervalX(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid snap interval");
        snapIntervalX = value;
        intervalX = value == 0 ? ScrollSnapPolicy.NONE : ScrollSnapPolicy.interval(value);
        return this;
    }

    /// Vertical stop spacing in logical pixels, or zero for child geometry.
    private float snapIntervalY;

    /// Vertical stop spacing in logical pixels, or zero for child geometry.
    public float snapIntervalY() { return snapIntervalY; }

    /// Sets vertical stop spacing in logical pixels, or zero for child geometry.
    public ScrollViewWidget snapIntervalY(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid snap interval");
        snapIntervalY = value;
        intervalY = value == 0 ? ScrollSnapPolicy.NONE : ScrollSnapPolicy.interval(value);
        return this;
    }

    /// Whether each gesture travels at most one stop per snapping axis.
    private boolean scrollOne;

    /// Whether each gesture travels at most one stop per snapping axis.
    public boolean scrollOne() { return scrollOne; }

    /// Sets whether each gesture travels at most one stop per snapping axis.
    public ScrollViewWidget scrollOne(boolean value) {
        checkMutation();
        scrollOne = value;
        return this;
    }

    /// Shared input, chaining and physics configuration.
    public ScrollBehavior behavior() { return driver.behavior(); }

    /// Replaces the user input and physics configuration.
    public ScrollViewWidget behavior(ScrollBehavior value) {
        checkMutation();
        driver.behavior(value);
        return this;
    }

    /// Current boundary response and coasting model.
    public ScrollPhysics physics() { return behavior().physics(); }

    /// Changes boundary and coasting behavior independently of snap alignment.
    public ScrollViewWidget physics(ScrollPhysics value) { return behavior(behavior().withPhysics(value)); }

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

    /// Whether user-initiated scrolling is enabled for this viewport.
    @Override public boolean canUserScroll() { return behavior().userScrollEnabled(); }

    /// Settles snap alignment when a continuous stick-scroll gesture returns to neutral.
    @Override public void onUserScrollEnd() {
        if (horizontalStops().isSnapping() || verticalStops().isSnapping()) {
            driver.snapToNearest();
        }
    }

    /// Sets whether unconsumed travel can reach enclosing viewports.
    public ScrollViewWidget scrollChaining(boolean value) {
        return behavior(behavior().withScrollChaining(value));
    }

    /// Whether touch drags can scroll the viewport.
    public boolean touchDragEnabled() { return behavior().touchDragEnabled(); }

    /// Sets whether touch drags can scroll the viewport.
    public ScrollViewWidget touchDragEnabled(boolean value) {
        return behavior(behavior().withTouchDragEnabled(value));
    }

    /// Whether mouse and pen drags can scroll the viewport.
    public boolean pointerDragEnabled() { return behavior().pointerDragEnabled(); }

    /// Sets whether mouse and pen drags can scroll the viewport.
    public ScrollViewWidget pointerDragEnabled(boolean value) {
        return behavior(behavior().withPointerDragEnabled(value));
    }

    /// Explicit stop policy, or null to use the alignment settings.
    private @Nullable ScrollSnapPolicy snapPolicyX;

    /// Explicit stop policy, if set.
    public @Nullable ScrollSnapPolicy snapPolicyX() { return snapPolicyX; }

    /// Overrides automatic stop selection until cleared.
    public ScrollViewWidget snapPolicyX(@Nullable ScrollSnapPolicy value) {
        checkMutation();
        snapPolicyX = value;
        return this;
    }

    /// Signed visual stretch on the horizontal axis.
    public double overscrollX() { return driver.overscrollX(); }

    /// Explicit stop policy, or null to use the alignment settings.
    private @Nullable ScrollSnapPolicy snapPolicyY;

    /// Explicit stop policy, if set.
    public @Nullable ScrollSnapPolicy snapPolicyY() { return snapPolicyY; }

    /// Overrides automatic stop selection until cleared.
    public ScrollViewWidget snapPolicyY(@Nullable ScrollSnapPolicy value) {
        checkMutation();
        snapPolicyY = value;
        return this;
    }

    /// Signed visual stretch on the vertical axis.
    public double overscrollY() { return driver.overscrollY(); }

    /// Aligns the viewport to its nearest configured stops.
    public ScrollViewWidget snapToNearest() {
        checkMutation();
        driver.snapToNearest();
        return this;
    }

    /// Fixed-spacing policies cached until the interval changes.
    private ScrollSnapPolicy intervalX = ScrollSnapPolicy.NONE, intervalY = ScrollSnapPolicy.NONE;
    /// Stops derived from the horizontal child geometry.
    private final ScrollSnapPolicy childX = ScrollSnapPolicy.stops((m, ref, dir) -> stop(true, ref, dir, m.maxScrollExtent()));
    /// Stops derived from the vertical child geometry.
    private final ScrollSnapPolicy childY = ScrollSnapPolicy.stops((m, ref, dir) -> stop(false, ref, dir, m.maxScrollExtent()));

    /// Resolves explicit, fixed-spacing and child-based horizontal stops.
    private ScrollSnapPolicy horizontalStops() {
        if (snapPolicyX != null) return snapPolicyX;
        if (snapIntervalX > 0) return intervalX;
        return snapAlignX == ScrollSnapAlign.NONE ? ScrollSnapPolicy.NONE : childX;
    }

    /// Resolves explicit, fixed-spacing and child-based vertical stops.
    private ScrollSnapPolicy verticalStops() {
        if (snapPolicyY != null) return snapPolicyY;
        if (snapIntervalY > 0) return intervalY;
        return snapAlignY == ScrollSnapAlign.NONE ? ScrollSnapPolicy.NONE : childY;
    }

    /// Paint-only motion shared across both axes.
    private final ScrollDriver driver;

    /// Animates both logical coordinates to a bounded destination.
    public ScrollViewWidget animateTo(double x, double y, Duration duration) {
        checkMutation();
        driver.animateTo(x, y, duration);
        return this;
    }

    /// Installs or clears an optional horizontal {@link org.glavo.oruto.core.scroll.InertiaModifier}.
    public ScrollViewWidget inertiaModifierX(@Nullable org.glavo.oruto.core.scroll.InertiaModifier modifier) {
        checkMutation();
        driver.inertiaModifierX(modifier);
        return this;
    }

    /// Installs or clears an optional vertical {@link org.glavo.oruto.core.scroll.InertiaModifier}.
    public ScrollViewWidget inertiaModifierY(@Nullable org.glavo.oruto.core.scroll.InertiaModifier modifier) {
        checkMutation();
        driver.inertiaModifierY(modifier);
        return this;
    }

    /// Applies vertical wheel input in the column progression direction.
    private double horizontalWheelSign() {
        if (!fitHeight) return 0;
        return environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL ? -1 : 1;
    }

    /// Starts with empty content.
    public ScrollViewWidget() {
        driver = new ScrollDriver(this, DirtyDomain.PAINT, this::horizontalWheelSign, bars::isDragging,
                this::horizontalStops, this::verticalStops, this::scrollOne, (x, y) -> {
                    scrollX = x;
                    scrollY = y;
                });
        horizontalPosition.bindDriver(driver::overscrollX, (x, duration) -> animateTo(x, scrollY, duration));
        verticalPosition.bindDriver(driver::overscrollY, (y, duration) -> animateTo(scrollX, y, duration));
        onPointer(EventPhase.CAPTURING, bars::pointer);
        onPointer(EventPhase.AT_TARGET, bars::pointer);
    }

    /// Starts at the origin of the given content.
    public ScrollViewWidget(Widget child) {
        this();
        child(child);
    }

    /// Nearest configured stop, optionally restricted to one side of the reference.
    private double stop(boolean horizontal, double reference, int direction, double max) {
        if (children().isEmpty()) return reference;
        var content = children().getFirst();
        var stops = content instanceof ContainerWidget && !content.children().isEmpty() ? content.children() : children();
        double fraction = switch (horizontal ? snapAlignX : snapAlignY) {
            case CENTER -> 0.5;
            case END -> 1;
            default -> 0;
        };
        double best = reference, distance = Double.POSITIVE_INFINITY;
        for (var child : stops) {
            @Nullable var layout = child.layoutGeometry();
            if (layout == null) continue;
            var box = layout.logicalBounds();
            double point = horizontal ? box.x() + fraction * (box.width() - viewportWidth)
                    : box.y() + fraction * (box.height() - viewportHeight);
            point = Math.clamp(point, 0d, max);
            if (direction != 0 && direction * (point - reference) <= 0) continue;
            if (Math.abs(point - reference) < distance) {
                best = point;
                distance = Math.abs(point - reference);
            }
        }
        return best;
    }

    /// Measured horizontal travel.
    private double maxX() { return Math.max(0d, contentWidth - viewportWidth); }

    /// Measured vertical travel.
    private double maxY() { return Math.max(0d, contentHeight - viewportHeight); }

    /// Constrains the child's width to the viewport width when enabled for vertical scrolling.
    public ScrollViewWidget fitWidth(boolean value) {
        checkMutation();
        if (fitWidth != value || value && fitHeight) {
            if (value) fitHeight = false;
            fitWidth = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Fits the content height and scrolls horizontally, including with a vertical mouse wheel.
    /// Enabling this option replaces fitWidth and vice versa.
    public ScrollViewWidget fitHeight(boolean value) {
        checkMutation();
        if (fitHeight != value || value && fitWidth) {
            if (value) fitWidth = false;
            fitHeight = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Creates a viewport for a single content subtree.
    public static ScrollViewWidget of(Widget child) {
        return new ScrollViewWidget(child);
    }

    /// Replaces the scrollable content.
    public ScrollViewWidget child(WidgetSource child) {
        children(child);
        return this;
    }

    /// Accepts one content subtree or clears the existing one.
    @Override
    public ScrollViewWidget children(WidgetSource... sources) {
        if (sources.length > 1) throw new IllegalArgumentException("Only one scroll child is supported");
        super.children(sources);
        return this;
    }

    /// Current horizontal origin.
    public double scrollX() {
        return scrollX;
    }

    /// Current vertical origin.
    public double scrollY() {
        return scrollY;
    }

    /// Sets the position without remeasuring content.
    public ScrollViewWidget scrollTo(double x, double y) {
        checkMutation();
        if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("Nonfinite scroll");
        driver.cancelMotion();
        position(x, y);
        return this;
    }

    /// Publishes an explicit paint-only seek.
    private void position(double x, double y) {
        if (scrollX != x || scrollY != y) {
            scrollX = x;
            scrollY = y;
            horizontalPosition.notifyMetricsChanged();
            verticalPosition.notifyMetricsChanged();
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Moves the viewport by a logical delta.
    public ScrollViewWidget scrollBy(double dx, double dy) {
        return scrollTo(scrollX + dx, scrollY + dy);
    }

    /// Only the viewport dimensions are exported to the parent.
    @Override
    public boolean isViewportClipBoundary() {
        return true;
    }

    /// Scrolling never exports a child's baseline.
    @Override
    public boolean exportsDynamicBaseline() {
        return false;
    }

    /// Fills bounded axes and uses the requested minimum along unbounded axes.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        contentWidth = contentHeight = 0;
        var childLimits = fitWidth && Float.isFinite(constraints.maxWidth())
                ? new BoxConstraints(constraints.maxWidth(), constraints.maxWidth(), 0, Float.POSITIVE_INFINITY)
                : fitHeight && Float.isFinite(constraints.maxHeight())
                ? new BoxConstraints(0, Float.POSITIVE_INFINITY, constraints.maxHeight(), constraints.maxHeight())
                : BoxConstraints.unbounded();
        for (var child : children()) {
            var measured = cx.layout(child, childLimits, false);
            contentWidth = Math.max(contentWidth, measured.width());
            contentHeight = Math.max(contentHeight, measured.height());
            cx.place(child, 0, 0);
        }
        var size = viewport(constraints);
        viewportWidth = size.width();
        viewportHeight = size.height();
        float maxX = Math.max(0, contentWidth - viewportWidth);
        if (fitHeight && cx.writingMode() == WritingMode.VERTICAL_RL) {
            double fromRight = initializedRtlAnchor ? Math.max(0d, previousMaxScrollX - scrollX) : 0;
            scrollX = Math.clamp(maxX - fromRight, 0d, maxX);
            initializedRtlAnchor = maxX > 0;
        } else if (initializedRtlAnchor) {
            initializedRtlAnchor = false;
            scrollX = 0;
        }
        previousMaxScrollX = maxX;
        horizontalPosition.notifyMetricsChanged();
        verticalPosition.notifyMetricsChanged();
        return size;
    }

    /// Clipped viewports decouple ancestor intrinsic sizing from unbounded content.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return 0;
    }

    /// A clipped viewport's own size is independent of its contents.
    static LayoutMetrics viewport(BoxConstraints constraints) {
        float width = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : constraints.minWidth();
        float height = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : constraints.minHeight();
        return LayoutMetrics.of(width, height);
    }

    /// Returns to the first column, on the right for right-to-left vertical flow.
    public ScrollViewWidget scrollToStart() {
        return scrollTo(fitHeight && environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                ? previousMaxScrollX : 0, 0);
    }


    /// Scroll chrome stays in viewport coordinates.
    private final OverlayBars bars = new OverlayBars(this, this::runtime);

    /// Changes visual and pointer availability without affecting wheel scrolling.
    public ScrollViewWidget scrollBarPolicy(ScrollBarPolicy policy) {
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

    /// Measured contentWidth.
    public float contentWidth() { return contentWidth; }
    /// Measured contentHeight.
    public float contentHeight() { return contentHeight; }
    /// Measured viewportWidth.
    public float viewportWidth() { return viewportWidth; }
    /// Measured viewportHeight.
    public float viewportHeight() { return viewportHeight; }
    /// Cancels any pending thumb gesture.
    @Override protected void onUnmount() {
        horizontalPosition.unmount();
        verticalPosition.unmount();
        bars.reset();
        driver.onUnmount();
    }
}
