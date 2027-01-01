package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Borrowed for synchronous delivery only. Retain the event snapshot, never this cursor.
@NotNullByDefault
public final class RoutedEventContext<E> {
    /// Writer that may borrow the cursor.
    private final Thread writer = Thread.currentThread();
    /// Current event, cleared on completion.
    private @Nullable E event;
    /// Original target for the complete route.
    private @Nullable Widget target;
    /// Handler currently executing.
    private @Nullable Widget current;
    /// Logical subpart under the pointer or keyboard focus.
    private @Nullable PartId part;
    /// Direction of the current visit.
    private EventPhase phase = EventPhase.AT_TARGET;
    /// Whether to skip subsequent listeners.
    private boolean stopped;
    /// Whether to suppress target behavior.
    private boolean prevented;
    /// Whether this cursor is in read-only post-route observation mode.
    private boolean observing;

    /// Consecutive presses on the primary hit target.
    private int clickCount;
    /// Time span of the current press sequence.
    private long clickFirstNanos, clickLastNanos;

    /// Unconsumed wheel displacement on the current route.
    private double remainingScrollX, remainingScrollY;
    /// Only scroll routes accept partial consumption.
    private boolean scrollRemainderActive;

    /// Owned by one dispatcher.
    RoutedEventContext() {}

    /// Starts a new route at the resolved target.
    void begin(E event, Widget target, @Nullable PartId part) {
        begin(event, target, part, 0, 0, 0);
    }

    /// Starts a route with the primary target's press history.
    void begin(E event, Widget target, @Nullable PartId part, int count, long first, long last) {
        clickCount = count;
        clickFirstNanos = first;
        clickLastNanos = last;
        this.event = event;
        this.target = target;
        this.part = part;
        stopped = prevented = observing = false;
        if (event instanceof PointerEvent pointer && pointer.action() == PointerAction.SCROLL) {
            remainingScrollX = pointer.scrollDeltaX();
            remainingScrollY = pointer.scrollDeltaY();
            scrollRemainderActive = true;
        } else {
            resetScroll();
        }
        visit(target, EventPhase.AT_TARGET);
    }

    /// Advances between handlers without changing the event.
    void visit(Widget widget, EventPhase phase) {
        current = widget;
        this.phase = phase;
    }

    /// Releases all references even if a handler throws.
    void end() {
        clickCount = 0;
        clickFirstNanos = clickLastNanos = 0;
        event = null;
        target = current = null;
        part = null;
        observing = false;
        resetScroll();
    }

    /// Enters read-only post-route observation mode.
    void beginObserve() {
        check();
        observing = true;
    }

    /// Leaves read-only post-route observation mode.
    void endObserve() {
        observing = false;
    }

    /// Restores the original event and flags after a synthetic cancellation call to a control.
    void restoreRouteState(E originalEvent, boolean originalStopped, boolean originalPrevented) {
        event = originalEvent;
        stopped = originalStopped;
        prevented = originalPrevented;
    }

    /// Whether this cursor is currently executing a read-only post-route observer.
    public boolean isObserving() {
        check();
        return observing;
    }

    /// Counts consecutive presses, or zero outside a DOWN route.
    public int clickCount() {
        check();
        return clickCount;
    }

    /// Returns a retainable summary, empty outside a DOWN route.
    public ClickSequence clickSequence() {
        check();
        return clickCount == 0 ? ClickSequence.NONE : new ClickSequence(clickCount, clickFirstNanos, clickLastNanos);
    }

    /// Clears both axes before reusing this cursor.
    private void resetScroll() {
        remainingScrollX = remainingScrollY = 0;
        scrollRemainderActive = false;
    }

    /// Horizontal wheel displacement available to the current listener.
    public double remainingScrollX() {
        check();
        return remainingScrollX;
    }

    /// Vertical wheel displacement available to the current listener.
    public double remainingScrollY() {
        check();
        return remainingScrollY;
    }

    /// Whether either axis still has unconsumed scroll motion.
    public boolean hasRemainingScroll() {
        check();
        return scrollRemainderActive && (remainingScrollX != 0 || remainingScrollY != 0);
    }

    /// Subtracts finite travel in the original direction without crossing zero.
    public void consumeScrollDelta(double consumedX, double consumedY) {
        check();
        if (observing) throw new IllegalStateException("Cannot modify routed event during observation");
        if (!scrollRemainderActive) throw new IllegalStateException("Not a scroll event");
        if (!Double.isFinite(consumedX) || !Double.isFinite(consumedY)) {
            throw new IllegalArgumentException("Nonfinite scroll consumption");
        }
        remainingScrollX = remainder(remainingScrollX, consumedX);
        remainingScrollY = remainder(remainingScrollY, consumedY);
    }

    /// Discards subtraction noise so exhausted axes stop bubbling.
    private static double remainder(double remaining, double consumed) {
        double next = remaining > 0 ? Math.max(0, remaining - Math.max(0, consumed))
                : Math.min(0, remaining - Math.min(0, consumed));
        return Math.abs(next) < 1e-6 ? 0 : next;
    }

    /// Rejects callers outside the synchronous route.
    private void check() {
        if (event == null || Thread.currentThread() != writer) throw new IllegalStateException("Inactive event cursor");
    }

    /// Listener owner.
    public Widget currentTarget() {
        check();
        return Objects.requireNonNull(current);
    }

    /// Pointer X relative to the current widget's untransformed left edge.
    public float localX() { return coordinate(true, true); }

    /// Pointer Y relative to the current widget's untransformed top edge.
    public float localY() { return coordinate(false, true); }

    /// Viewport X with the current widget's visual transforms undone.
    public float logicalX() { return coordinate(true, false); }

    /// Viewport Y with the current widget's visual transforms undone.
    public float logicalY() { return coordinate(false, false); }

    /// Resolves each listener in its own space without replacing the viewport event.
    private float coordinate(boolean horizontal, boolean local) {
        var widget = currentTarget();
        if (!(event instanceof PointerEvent pointer)) throw new IllegalStateException("Not a pointer event");
        var runtime = widget.runtime();
        var frame = Objects.requireNonNull(runtime.lastHitTestSnapshot());
        float x = pointer.x(), y = pointer.y();
        if (!local && !frame.hasVisualTransforms()) return horizontal ? x : y;
        var pose = runtime.visualPose();
        if (local) return horizontal ? frame.visualLocalX(widget, null, x, y, pose)
                : frame.visualLocalY(widget, null, x, y, pose);
        return horizontal ? frame.logicalX(widget, null, x, y, pose) : frame.logicalY(widget, null, x, y, pose);
    }

    /// Original target.
    public Widget target() {
        check();
        return Objects.requireNonNull(target);
    }

    /// Original logical part, if any.
    public @Nullable PartId targetPartId() {
        check();
        return part;
    }

    /// Current routing phase.
    public EventPhase phase() {
        check();
        return phase;
    }

    /// Unmodified device event.
    public E event() {
        check();
        return Objects.requireNonNull(event);
    }

    /// Ends listener traversal without suppressing the default behavior.
    public void stopPropagation() {
        check();
        if (observing) throw new IllegalStateException("Cannot modify routed event during observation");
        stopped = true;
    }

    /// Suppresses the default behavior without affecting listener traversal.
    public void preventDefault() {
        check();
        if (observing) throw new IllegalStateException("Cannot modify routed event during observation");
        prevented = true;
    }

    /// Whether traversal has been stopped.
    public boolean isPropagationStopped() {
        check();
        return stopped;
    }

    /// Whether target behavior was suppressed.
    public boolean isDefaultPrevented() {
        check();
        return prevented;
    }
}
