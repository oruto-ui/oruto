package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.input.PointerKind;
import org.jetbrains.annotations.Nullable;
import java.util.Objects;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;

/// A two-axis viewport. Scroll offsets are absolute logical content coordinates, without clamping.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ScrollView extends ContainerWidget implements ScrollableViewport, org.glavo.oruto.core.scene.OverlayPainter, org.glavo.oruto.core.input.HoverBoundary {
    /// Attaches both axes before layout.
    @Override protected void onMount() {
        horizontalPosition.mount(runtime(), v -> scrollX = v);
        verticalPosition.mount(runtime(), v -> scrollY = v);
    }

    /// Children occupy the full logical document.
    @Override public double scrollTranslationX() { return scrollX; }

    /// Children occupy the full logical document.
    @Override public double scrollTranslationY() { return scrollY; }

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

    /// Logical horizontal travel.
    private final AxisScrollPosition horizontalPosition = new AxisScrollPosition(
            ScrollAxis.HORIZONTAL, () -> this.scrollX, () -> 0, this::maxX,
            this::viewportWidth, this::contentWidth, v -> scrollTo(v, this.scrollY));

    /// Current horizontal document position.
    @Override public ScrollPosition horizontalScrollPosition() { return horizontalPosition; }

    /// Binds an optional horizontal controller for this viewport's lifetime.
    public ScrollView horizontalController(@Nullable ScrollController controller) {
        checkMutation();
        horizontalPosition.controller(controller);
        return this;
    }

    /// Logical vertical travel.
    private final AxisScrollPosition verticalPosition = new AxisScrollPosition(
            ScrollAxis.VERTICAL, () -> this.scrollY, () -> 0, this::maxY,
            this::viewportHeight, this::contentHeight, v -> scrollTo(this.scrollX, v));

    /// Current vertical document position.
    @Override public ScrollPosition verticalScrollPosition() { return verticalPosition; }

    /// Binds an optional vertical controller for this viewport's lifetime.
    public ScrollView verticalController(@Nullable ScrollController controller) {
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
    private boolean initializedRtlAnchor;
    private float previousMaxScrollX;

    /// Horizontal alignment of content stops.
    private ScrollSnapAlign snapAlignX = ScrollSnapAlign.NONE;

    /// Horizontal alignment of content stops.
    public ScrollSnapAlign snapAlignX() { return snapAlignX; }

    /// Sets horizontal alignment of content stops.
    public ScrollView snapAlignX(ScrollSnapAlign value) {
        checkMutation();
        snapAlignX = Objects.requireNonNull(value);
        return this;
    }

    /// Vertical alignment of content stops.
    private ScrollSnapAlign snapAlignY = ScrollSnapAlign.NONE;

    /// Vertical alignment of content stops.
    public ScrollSnapAlign snapAlignY() { return snapAlignY; }

    /// Sets vertical alignment of content stops.
    public ScrollView snapAlignY(ScrollSnapAlign value) {
        checkMutation();
        snapAlignY = Objects.requireNonNull(value);
        return this;
    }

    /// Horizontal stop spacing in logical pixels, or zero for child geometry.
    private float snapIntervalX;

    /// Horizontal stop spacing in logical pixels, or zero for child geometry.
    public float snapIntervalX() { return snapIntervalX; }

    /// Sets horizontal stop spacing in logical pixels, or zero for child geometry.
    public ScrollView snapIntervalX(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid snap interval");
        snapIntervalX = value;
        return this;
    }

    /// Vertical stop spacing in logical pixels, or zero for child geometry.
    private float snapIntervalY;

    /// Vertical stop spacing in logical pixels, or zero for child geometry.
    public float snapIntervalY() { return snapIntervalY; }

    /// Sets vertical stop spacing in logical pixels, or zero for child geometry.
    public ScrollView snapIntervalY(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid snap interval");
        snapIntervalY = value;
        return this;
    }

    /// Whether each gesture travels at most one stop per snapping axis.
    private boolean scrollOne;

    /// Whether each gesture travels at most one stop per snapping axis.
    public boolean scrollOne() { return scrollOne; }

    /// Sets whether each gesture travels at most one stop per snapping axis.
    public ScrollView scrollOne(boolean value) {
        checkMutation();
        scrollOne = value;
        return this;
    }

    /// Whether unconsumed wheel motion can reach enclosing viewports.
    private boolean scrollChaining = true;

    /// Whether unconsumed wheel motion can reach enclosing viewports.
    public boolean scrollChaining() { return scrollChaining; }

    /// Sets whether unconsumed wheel motion can reach enclosing viewports.
    public ScrollView scrollChaining(boolean value) {
        checkMutation();
        scrollChaining = value;
        return this;
    }

    /// Whether touch motion can scroll the viewport.
    private boolean touchDragEnabled = true;

    /// Whether touch motion can scroll the viewport.
    public boolean touchDragEnabled() { return touchDragEnabled; }

    /// Sets whether touch motion can scroll the viewport.
    public ScrollView touchDragEnabled(boolean value) {
        checkMutation();
        touchDragEnabled = value;
        return this;
    }

    /// Whether the primary mouse or pen button can drag the viewport.
    private boolean pointerDragEnabled;

    /// Whether the primary mouse or pen button can drag the viewport.
    public boolean pointerDragEnabled() { return pointerDragEnabled; }

    /// Sets whether the primary mouse or pen button can drag the viewport.
    public ScrollView pointerDragEnabled(boolean value) {
        checkMutation();
        pointerDragEnabled = value;
        return this;
    }

    /// Starts with empty content.
    public ScrollView() {
        onPointer(EventPhase.CAPTURING, this::interrupt);
        onPointer(EventPhase.AT_TARGET, this::interrupt);
        onPointer(EventPhase.CAPTURING, bars::pointer);
        onPointer(EventPhase.AT_TARGET, bars::pointer);
        onPointer(EventPhase.AT_TARGET, this::drag);
        onPointer(EventPhase.BUBBLING, this::drag);
        onPointer(EventPhase.AT_TARGET, this::onScroll);
        onPointer(EventPhase.BUBBLING, this::onScroll);
    }

    /// Starts at the origin of the given content.
    public ScrollView(Widget child) {
        this();
        child(child);
    }

    /// Consumes wheel and trackpad scrolling clamped to the measured content extent.
    private void onScroll(RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        if (event.action() != PointerAction.SCROLL || cx.isDefaultPrevented()) return;
        double maxX = maxX(), maxY = maxY();
        double dx = fitHeight && event.scrollDeltaX() == 0
                ? (environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL ? -1 : 1) * event.scrollDeltaY()
                : event.scrollDeltaX();
        double dy = event.scrollDeltaY();
        double nextX = wheelTarget(true, dx, maxX);
        double nextY = wheelTarget(false, dy, maxY);
        boolean moved = nextX != scrollX || nextY != scrollY;
        if (moved) {
            if (dx != 0 && snapAlignX != ScrollSnapAlign.NONE || dy != 0 && snapAlignY != ScrollSnapAlign.NONE)
                settle(nextX, nextY, 0);
            else scrollTo(nextX, nextY);
        }
        if (moved || !scrollChaining) {
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    /// Nearest configured stop, optionally restricted to one side of the reference.
    private double stop(boolean horizontal, double reference, int direction, double max) {
        double interval = horizontal ? snapIntervalX : snapIntervalY;
        if (interval > 0) {
            double index = reference / interval;
            double k = direction > 0 ? Math.floor(index) + 1 : direction < 0 ? Math.ceil(index) - 1 : Math.round(index);
            return Math.clamp(k * interval, 0d, max);
        }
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

    /// Projects a gesture onto legal stops, relative to its original stop.
    private double snapTarget(boolean horizontal, double start, double landing, double max) {
        landing = Math.clamp(landing, 0d, max);
        if ((horizontal ? snapAlignX : snapAlignY) == ScrollSnapAlign.NONE) return landing;
        double target = stop(horizontal, landing, 0, max);
        if (!scrollOne) return target;
        double origin = stop(horizontal, start, 0, max);
        if (target > origin) return Math.min(target, stop(horizontal, origin, 1, max));
        if (target < origin) return Math.max(target, stop(horizontal, origin, -1, max));
        return target;
    }

    /// Small wheel ticks advance at least to the next distinct stop.
    private double wheelTarget(boolean horizontal, double delta, double max) {
        double current = horizontal ? scrollX : scrollY;
        if ((horizontal ? snapAlignX : snapAlignY) == ScrollSnapAlign.NONE)
            return Math.clamp(current + delta, 0d, max);
        if (delta == 0) return current;
        double target = snapTarget(horizontal, current, current + delta, max);
        return (target - current) * delta > 0 ? target : stop(horizontal, current, delta > 0 ? 1 : -1, max);
    }

    /// Aligns each snapping axis to its nearest stop.
    public ScrollView snapToNearest() {
        checkMutation();
        settle(snapTarget(true, scrollX, scrollX, maxX()), snapTarget(false, scrollY, scrollY, maxY()), 0);
        return this;
    }

    /// Measured horizontal travel.
    private double maxX() { return Math.max(0d, contentWidth - viewportWidth); }

    /// Measured vertical travel.
    private double maxY() { return Math.max(0d, contentHeight - viewportHeight); }

    /// Candidate gesture until slop is crossed, then the captured drag.
    private @Nullable Gesture gesture;

    /// Interrupts coasting even when a child consumes the press.
    private void interrupt(RoutedEventContext<PointerEvent> cx) {
        if (cx.event().action() == PointerAction.DOWN) cancelMotion();
    }

    /// Lets inner viewports claim drags first and preserves taps below slop.
    private void drag(RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        if (e.action() == PointerAction.DOWN) {
            if (cx.isDefaultPrevented() || e.button() > 1 || gesture != null && gesture.captured
                    || !(e.kind() == PointerKind.TOUCH ? touchDragEnabled : pointerDragEnabled)) return;
            gesture = new Gesture(e);
            return;
        }
        @Nullable var g = gesture;
        if (g == null || g.id != e.pointerId()) return;
        if (e.action() == PointerAction.CANCEL) {
            if (!g.captured || cx.target() == this) gesture = null;
            return;
        }
        if (e.action() == PointerAction.UP) {
            gesture = null;
            if (!g.captured) return;
            if (g.x != e.x() || g.y != e.y()) g.move(e);
            if (e.timestampNanos() - g.time > 100_000_000L) g.vx = g.vy = 0;
            settle(snapTarget(true, g.startX, scrollX + g.vx / 4.5, maxX()),
                    snapTarget(false, g.startY, scrollY + g.vy / 4.5, maxY()), Math.hypot(g.vx, g.vy));
        } else if (e.action() == PointerAction.MOVE) {
            if (!g.captured) {
                if (cx.isDefaultPrevented() || (maxX() == 0 || Math.abs(g.x - e.x()) <= 6)
                        && (maxY() == 0 || Math.abs(g.y - e.y()) <= 6)) return;
                if (!runtime().inputDispatcher().tryClaimPointerDrag(this)) return;
                g.captured = true;
            }
            g.move(e);
        } else return;
        cx.preventDefault();
        cx.stopPropagation();
    }

    /// Pointer history in logical pixels and monotonic nanoseconds.
    @NotNullByDefault
    private final class Gesture {
        /// Owning contact.
        final int id;
        /// Origin for one-stop limits.
        final double startX = scrollX, startY = scrollY;
        /// Last pointer coordinates.
        float x, y;
        /// Last velocity sample time.
        long time;
        /// Filtered scroll velocity in pixels per second.
        double vx, vy;
        /// Whether this contact crossed the slop threshold.
        boolean captured;

        /// Records a possible drag without capturing the press.
        Gesture(PointerEvent e) {
            id = e.pointerId();
            x = e.x();
            y = e.y();
            time = e.timestampNanos();
        }

        /// Filters only the distance that the viewport actually travelled.
        void move(PointerEvent e) {
            double nextX = Math.clamp(scrollX + x - e.x(), 0d, maxX());
            double nextY = Math.clamp(scrollY + y - e.y(), 0d, maxY());
            double dt = (e.timestampNanos() - time) * 1e-9;
            if (dt > 0) {
                vx += 0.4 * ((nextX - scrollX) / dt - vx);
                vy += 0.4 * ((nextY - scrollY) / dt - vy);
                time = e.timestampNanos();
            }
            x = e.x();
            y = e.y();
            position(nextX, nextY);
        }
    }

    /// Lazily registered for the current mount.
    private @Nullable Motion motion;

    /// Stops the ticker without changing the current position.
    private void cancelMotion() {
        if (motion != null) motion.active = false;
    }

    /// Coasts to a bounded landing point or honors reduced motion immediately.
    private void settle(double x, double y, double speed) {
        double distance = Math.hypot(x - scrollX, y - scrollY);
        if (!isMounted() || distance < 0.5 || environment().get(Environment.REDUCED_MOTION)) {
            scrollTo(x, y);
            return;
        }
        if (motion == null) {
            motion = new Motion();
            runtime().addTicker(mountScope(), motion);
        }
        motion.start(x, y, Math.clamp(3 * distance / Math.max(1, speed), 0.2, 0.5));
        runtime().notifyTickerActive();
    }

    /// Cubic ease-out with a finite final frame.
    @NotNullByDefault
    private final class Motion implements FrameTicker {
        /// Start and target offsets.
        double fromX, fromY, toX, toY;
        /// Time origin and duration in nanoseconds.
        long start, duration;
        /// Whether the host needs another frame.
        boolean active;

        /// Begins a new trajectory from the visible position.
        void start(double x, double y, double seconds) {
            fromX = scrollX;
            fromY = scrollY;
            toX = x;
            toY = y;
            start = Long.MIN_VALUE;
            duration = Math.round(seconds * 1e9);
            active = true;
        }

        /// Requests frames only during motion.
        @Override public boolean isActive() { return active; }

        /// Clamps against the current extent even if content shrinks.
        @Override public void tick(long now) {
            if (start == Long.MIN_VALUE) start = now;
            double t = Math.clamp((double) (now - start) / duration, 0d, 1d);
            active = t < 1;
            double remaining = (1 - t) * (1 - t) * (1 - t);
            scrollX = Math.clamp(toX + (fromX - toX) * remaining, 0d, maxX());
            scrollY = Math.clamp(toY + (fromY - toY) * remaining, 0d, maxY());
            horizontalPosition.notifyMetricsChanged();
            verticalPosition.notifyMetricsChanged();
            runtime().scheduleAfterCommit(() -> {
                if (motion == this) markDirty(DirtyDomain.PAINT);
            });
        }
    }

    /// Constrains the child's width to the viewport width when enabled for vertical scrolling.
    public ScrollView fitWidth(boolean value) {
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
    public ScrollView fitHeight(boolean value) {
        checkMutation();
        if (fitHeight != value || value && fitWidth) {
            if (value) fitWidth = false;
            fitHeight = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Creates a viewport for a single content subtree.
    public static ScrollView of(Widget child) {
        return new ScrollView(child);
    }

    /// Replaces the scrollable content.
    public ScrollView child(Widget child) {
        children(child);
        return this;
    }

    /// Accepts one content subtree or clears the existing one.
    @Override
    public ScrollView children(Widget... widgets) {
        if (widgets.length > 1) throw new IllegalArgumentException("Only one scroll child is supported");
        super.children(widgets);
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
    public ScrollView scrollTo(double x, double y) {
        checkMutation();
        if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("Nonfinite scroll");
        cancelMotion();
        position(x, y);
        return this;
    }

    /// Paint-only update shared by explicit scrolling and frame ticks.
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
    public ScrollView scrollBy(double dx, double dy) {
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
    public ScrollView scrollToStart() {
        return scrollTo(fitHeight && environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                ? previousMaxScrollX : 0, 0);
    }


    /// Scroll chrome stays in viewport coordinates.
    private final OverlayBars bars = new OverlayBars(this, this::runtime);

    /// Changes visual and pointer availability without affecting wheel scrolling.
    public ScrollView scrollBarPolicy(ScrollBarPolicy policy) {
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
        gesture = null;
        motion = null;
    }
}
