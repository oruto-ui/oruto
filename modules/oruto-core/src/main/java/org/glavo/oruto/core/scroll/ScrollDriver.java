package org.glavo.oruto.core.scroll;

import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.DirectionalDragGestureRecognizer;
import org.glavo.oruto.core.input.DragEndEvent;
import org.glavo.oruto.core.input.DragStartEvent;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.ScrollPhase;
import org.glavo.oruto.core.input.ScrollSource;
import org.glavo.oruto.spi.host.InteractionHints;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

/// Coordinates wheel travel, arena drags and finite motion for a single viewport.
@NotNullByDefault
public final class ScrollDriver {
    /// Observes the lifetime of a gesture and its subsequent settling motion.
    @FunctionalInterface
    @NotNullByDefault
    public interface ScrollActivityListener {
        /// Reports the transition into motion or back to rest.
        void onScrollActivity(boolean active);
    }

    /// Optional consumer of scroll lifetime transitions.
    private @Nullable ScrollActivityListener activityListener;
    /// Last delivered state across drag, coast and return.
    private boolean scrollActive;
    /// Unphased wheel input settles after a short silence without requesting frames.
    private @Nullable DeadlineHandle wheelIdle;

    /// Installs a listener or releases any pending wheel alarm when observation stops.
    public void scrollActivityListener(@Nullable ScrollActivityListener listener) {
        activityListener = listener;
        if (listener == null) {
            cancelWheelIdle();
            scrollActive = false;
        }
    }

    /// Emits each transition once, including when a coast replaces a drag.
    private void activity(boolean value) {
        if (activityListener == null || scrollActive == value) return;
        scrollActive = value;
        activityListener.onScrollActivity(value);
    }

    /// Ends an observed gesture only after all motion sources have stopped.
    private void rest() {
        if (activityListener != null && !dragging && !trackpadGestureActive && wheelIdle == null
                && (motion == null || !motion.active)) activity(false);
    }

    /// Disarms a wheel deadline before another input source takes over.
    private void cancelWheelIdle() {
        if (wheelIdle != null) {
            wheelIdle.cancel();
            wheelIdle = null;
        }
    }

    /// Groups consecutive unphased wheel samples without polling during the idle interval.
    private void wheelMoved() {
        if (activityListener == null) return;
        cancelWheelIdle();
        activity(true);
        wheelIdle = owner.runtime().deadlines().scheduleAfter(owner.mountScope(), Duration.ofMillis(180), () -> {
            wheelIdle = null;
            rest();
        });
    }

    /// Writes logical offsets without issuing a separate seek or invalidation.
    @FunctionalInterface
    @NotNullByDefault
    public interface OffsetWriter {
        /// Updates both coordinates atomically.
        void write(double x, double y);
    }

    /// Receives visual changes after both offsets and boundary stretch have been written.
    @FunctionalInterface
    @NotNullByDefault
    public interface AxisChangeListener {
        /// Identifies the axes requiring new placement.
        void changed(boolean horizontal, boolean vertical);
    }

    /// Widget owning the recognizer and frame lifetime.
    private final Widget owner;
    /// Dispatcher routing four-phase nested scroll events along logical ancestors.
    private final NestedScrollDispatcher nested;
    /// Logical horizontal and vertical axes, absent when unsupported.
    private final @Nullable ScrollPosition horizontal, vertical;
    /// Required work for a logical offset change.
    private final DirtyDomain domain;
    /// Required work when only boundary stretch changes.
    private final DirtyDomain overscrollDomain;
    /// Optional invalidation of children with viewport-dependent placement.
    private final @Nullable AxisChangeListener onAxisChanged;
    /// Signed multiplier for vertical wheel remapping, zero when disabled.
    private final DoubleSupplier horizontalWheelSign;
    /// Whether viewport chrome owns the contact.
    private final IntPredicate dragSuppressed;
    /// Current stop policies.
    private final Supplier<ScrollSnapPolicy> snapX, snapY;
    /// Whether gestures may move at most one stop.
    private final BooleanSupplier scrollOne;
    /// Viewport-specific offset storage.
    private final OffsetWriter writer;
    /// Current user input and boundary policy.
    private ScrollBehavior behavior = ScrollBehavior.DEFAULT;
    /// Signed visual boundary displacement.
    private double overX, overY;
    /// A phased scroll defers snapping until the terminal sample.
    private boolean trackpadGestureActive;
    /// Origin for single-stop snapping across an entire trackpad gesture.
    private double trackpadStartX, trackpadStartY;
    /// Logical origins for single-stop limits.
    private double startX, startY;
    /// Whether a contact currently owns the viewport.
    private boolean dragging;
    /// Pointer controlling the current drag.
    private int pointer;
    /// Lazily registered for the lifetime of one mount.
    private @Nullable Motion motion;
    /// Optional inertia modifiers intercepting natural ballistic resting targets per axis.
    private @Nullable InertiaModifier inertiaX, inertiaY;

    /// Installs or clears the horizontal inertia modifier.
    public void inertiaModifierX(@Nullable InertiaModifier modifier) {
        inertiaX = modifier;
    }

    /// Installs or clears the vertical inertia modifier.
    public void inertiaModifierY(@Nullable InertiaModifier modifier) {
        inertiaY = modifier;
    }

    /// Installs one recognizer and routed wheel handling on a viewport with stable axes.
    public <V extends Widget & ScrollableViewport> ScrollDriver(V owner, DirtyDomain domain,
            DoubleSupplier horizontalWheelSign, IntPredicate dragSuppressed,
            Supplier<ScrollSnapPolicy> snapX, Supplier<ScrollSnapPolicy> snapY,
            BooleanSupplier scrollOne, OffsetWriter writer) {
        this(owner, domain, DirtyDomain.PAINT, horizontalWheelSign, dragSuppressed, snapX, snapY, scrollOne, writer, null);
    }

    /// Configures how boundary stretch and viewport-dependent child placement are invalidated.
    public <V extends Widget & ScrollableViewport> ScrollDriver(V owner, DirtyDomain domain, DirtyDomain overscrollDomain,
            DoubleSupplier horizontalWheelSign, IntPredicate dragSuppressed,
            Supplier<ScrollSnapPolicy> snapX, Supplier<ScrollSnapPolicy> snapY,
            BooleanSupplier scrollOne, OffsetWriter writer, @Nullable AxisChangeListener onAxisChanged) {
        this.owner = owner;
        this.nested = new NestedScrollDispatcher(owner);
        this.domain = domain;
        this.overscrollDomain = overscrollDomain;
        this.onAxisChanged = onAxisChanged;
        this.horizontalWheelSign = horizontalWheelSign;
        this.dragSuppressed = dragSuppressed;
        this.snapX = snapX;
        this.snapY = snapY;
        this.scrollOne = scrollOne;
        this.writer = writer;
        horizontal = owner.horizontalScrollPosition();
        vertical = owner.verticalScrollPosition();
        owner.onPointer(EventPhase.CAPTURING, this::interrupt);
        owner.onPointer(EventPhase.AT_TARGET, this::interrupt);
        owner.onPointer(EventPhase.AT_TARGET, this::onWheel);
        owner.onPointer(EventPhase.BUBBLING, this::onWheel);
        var drag = horizontal == null ? DirectionalDragGestureRecognizer.vertical()
                : vertical == null ? DirectionalDragGestureRecognizer.horizontal()
                : DirectionalDragGestureRecognizer.free();
        owner.addGestureRecognizer(drag.pointerFilter(e -> allowed(e.kind()))
                .canStart(this::canStart).onStart(this::start)
                .onUpdate(e -> dragBy(-e.deltaX(), -e.deltaY())).onEnd(this::end).build());
    }

    /// Current input and physics configuration.
    public ScrollBehavior behavior() { return behavior; }

    /// Replaces the input and physics configuration.
    public void behavior(ScrollBehavior value) {
        behavior = Objects.requireNonNull(value);
        if (!behavior.userScrollEnabled() || !behavior.physics().allowOverscroll() && (overX != 0 || overY != 0)) cancelMotion();
    }

    /// Signed horizontal boundary displacement.
    public double overscrollX() { return overX; }

    /// Signed vertical boundary displacement.
    public double overscrollY() { return overY; }

    /// Current logical coordinate, zero on an absent axis.
    private static double offset(@Nullable ScrollPosition position) {
        return position == null ? 0 : position.offset();
    }

    /// Restricts a coordinate to current bounds.
    private static double clamp(@Nullable ScrollPosition position, double value) {
        return position == null ? 0 : Math.clamp(value, position.minScrollExtent(), position.maxScrollExtent());
    }

    /// Publishes a single logical or purely visual change in the appropriate frame.
    private void apply(double x, double y, double stretchX, double stretchY, boolean ticking) {
        boolean movedX = x != offset(horizontal), movedY = y != offset(vertical);
        boolean moved = movedX || movedY;
        boolean changedX = movedX || stretchX != overX, changedY = movedY || stretchY != overY;
        if (!changedX && !changedY) return;
        overX = stretchX;
        overY = stretchY;
        if (moved) writer.write(x, y);
        if (onAxisChanged != null) onAxisChanged.changed(changedX, changedY);
        if (movedX && horizontal instanceof AxisScrollPosition axis) axis.notifyMetricsChanged();
        if (movedY && vertical instanceof AxisScrollPosition axis) axis.notifyMetricsChanged();
        var dirty = moved ? domain : overscrollDomain;
        if (ticking) owner.runtime().invalidateTickerOwner(owner, dirty);
        else owner.markDirty(dirty);
    }

    /// Stops motion before even a consuming descendant sees a press.
    private void interrupt(RoutedEventContext<PointerEvent> cx) {
        if (cx.event().action() == PointerAction.DOWN && !dragging) cancelMotion();
    }

    /// Filters input kinds before allocating a drag contact.
    private boolean allowed(PointerKind kind) {
        return !dragging && behavior.userScrollEnabled()
                && (kind == PointerKind.TOUCH ? behavior.touchDragEnabled() : behavior.pointerDragEnabled());
    }

    /// Whether this axis accepts logical movement, boundary stretch, or ancestor nested scroll.
    private boolean scrollable(@Nullable ScrollPosition position) {
        return position != null && (position.maxScrollExtent() > position.minScrollExtent()
                || behavior.physics().allowOverscroll()
                || (behavior.scrollChaining() && nested.hasAncestorConnections()));
    }

    /// Yields orthogonal gestures and lets an ancestor viewport own a drag when no nested connection exists.
    private boolean canStart(DragStartEvent event) {
        if (!allowed(event.kind()) || dragSuppressed.test(event.pointerId())) return false;
        boolean canX = scrollable(horizontal), canY = scrollable(vertical);
        double ax = Math.abs(event.deltaX()), ay = Math.abs(event.deltaY());
        if (!canX && !canY || !canX && ax > ay || !canY && ay > ax) return false;
        boolean useX = canX && (!canY || ax > ay);
        var axis = useX ? ScrollAxis.HORIZONTAL : ScrollAxis.VERTICAL;
        double delta = useX ? -event.deltaX() : -event.deltaY();
        var pos = Objects.requireNonNull(useX ? horizontal : vertical);
        if (!behavior.scrollChaining() || (delta > 0 ? pos.offset() < pos.maxScrollExtent()
                : pos.offset() > pos.minScrollExtent())) return true;
        // Retain the drag when an ancestor installs a NestedScrollConnection so it receives all four phases.
        return nested.hasAncestorConnections() || !canChain(axis, delta);
    }

    /// An accepting ancestor takes precedence over local boundary stretch.
    private boolean canChain(ScrollAxis axis, double delta) {
        if (!behavior.scrollChaining()) return false;
        for (@Nullable Widget p = owner.logicalParent(); p != null; p = p.logicalParent()) {
            if (p instanceof ScrollableViewport ancestor) {
                if (ancestor.canAcceptChainedScroll(axis, delta)) return true;
                if (!ancestor.scrollChaining()) break;
            }
        }
        return false;
    }

    /// Captures after arbitration and includes the threshold-crossing movement.
    private void start(DragStartEvent event) {
        cancelMotion();
        startX = offset(horizontal);
        startY = offset(vertical);
        pointer = event.pointerId();
        dragging = true;
        activity(true);
        owner.runtime().inputDispatcher().setPointerCapture(pointer, owner, null, PointerCaptureMode.EXCLUSIVE);
        dragBy(-event.deltaX(), -event.deltaY());
    }

    /// Runs pre-scroll, local scroll/unwind, post-scroll, legacy viewport chaining, and boundary stretch.
    private void dragBy(double dx, double dy) {
        if (dx == 0 && dy == 0) return;
        double remX = dx;
        double remY = dy;
        if (behavior.scrollChaining()) {
            var pre = nested.dispatchPreScroll(new NestedScrollDelta(remX, remY), NestedScrollSource.DRAG);
            remX -= pre.dx();
            remY -= pre.dy();
        }
        double nextX = offset(horizontal);
        double nextY = offset(vertical);
        double stretchX = overX;
        double stretchY = overY;
        double usedX = 0;
        double usedY = 0;
        double restX = remX;
        double restY = remY;
        if (horizontal != null && remX != 0) {
            double delta = remX;
            if (stretchX * delta < 0) {
                double unwind = Math.copySign(Math.min(Math.abs(stretchX), Math.abs(delta)), delta);
                stretchX += unwind;
                delta -= unwind;
                usedX += unwind;
            }
            double cur = nextX;
            nextX = clamp(horizontal, cur + delta);
            double moved = nextX - cur;
            usedX += moved;
            restX = delta - moved;
        }
        if (vertical != null && remY != 0) {
            double delta = remY;
            if (stretchY * delta < 0) {
                double unwind = Math.copySign(Math.min(Math.abs(stretchY), Math.abs(delta)), delta);
                stretchY += unwind;
                delta -= unwind;
                usedY += unwind;
            }
            double cur = nextY;
            nextY = clamp(vertical, cur + delta);
            double moved = nextY - cur;
            usedY += moved;
            restY = delta - moved;
        }
        apply(nextX, nextY, stretchX, stretchY, false);
        if (behavior.scrollChaining()) {
            var post = nested.dispatchPostScroll(
                    new NestedScrollDelta(usedX, usedY),
                    new NestedScrollDelta(restX, restY),
                    NestedScrollSource.DRAG);
            restX -= post.dx();
            restY -= post.dy();
        }
        if (restX != 0) restX = chain(ScrollAxis.HORIZONTAL, restX);
        if (restY != 0) restY = chain(ScrollAxis.VERTICAL, restY);
        if (behavior.physics().allowOverscroll()) {
            double nextStretchX = overX;
            double nextStretchY = overY;
            if (horizontal != null && restX != 0) {
                nextStretchX = behavior.physics().applyBoundaryOffset(horizontal.metrics(), nextStretchX, restX);
            }
            if (vertical != null && restY != 0) {
                nextStretchY = behavior.physics().applyBoundaryOffset(vertical.metrics(), nextStretchY, restY);
            }
            if (nextStretchX != overX || nextStretchY != overY) {
                apply(offset(horizontal), offset(vertical), nextStretchX, nextStretchY, false);
            }
        }
    }

    /// Offers unused travel to enclosing viewports up to the first chaining barrier.
    private double chain(ScrollAxis axis, double rest) {
        if (!behavior.scrollChaining() || rest == 0) return rest;
        for (@Nullable Widget p = owner.logicalParent(); p != null; p = p.logicalParent()) {
            if (p instanceof ScrollableViewport ancestor) {
                rest = ancestor.consumeChainedScroll(axis, rest);
                if (rest == 0 || !ancestor.scrollChaining()) break;
            }
        }
        return rest;
    }

    /// Projects a release velocity before applying the axis's stop policy.
    private double landing(@Nullable ScrollPosition position, ScrollSnapPolicy policy, double origin,
                           double stretch, double velocity) {
        if (position == null) return 0;
        if (stretch != 0) return position.offset();
        var metrics = position.metrics();
        double projected = behavior.physics().projectLanding(metrics, metrics.offset(), velocity);
        return metrics.clamp(policy.snapTarget(metrics, origin, projected, scrollOne.getAsBoolean()));
    }

    /// Releases capture, dispatches pre-fling/post-fling velocity, and returns any boundary stretch.
    private void end(DragEndEvent event) {
        if (!dragging || pointer != event.pointerId()) return;
        dragging = false;
        var input = owner.runtime().inputDispatcher();
        @Nullable var captured = input.capturedTarget(pointer);
        if (captured != null && captured.widget() == owner) input.releasePointerCapture(pointer);
        if (event.cancelled()) {
            if (overX == 0 && overY == 0) {
                rest();
                return;
            }
            if (AxisScrollPosition.defer(owner.runtime())) {
                // Structural teardown cannot issue a mounted mutation.
                overX = overY = 0;
                rest();
            } else {
                settle(offset(horizontal), offset(vertical), 0);
            }
            return;
        }
        boolean allowChain = behavior.scrollChaining();
        boolean hasNested = allowChain && nested.hasAncestorConnections();
        double rawVx = horizontal == null || (!hasNested && horizontal.minScrollExtent() == horizontal.maxScrollExtent())
                ? 0 : -event.velocityX();
        double rawVy = vertical == null || (!hasNested && vertical.minScrollExtent() == vertical.maxScrollExtent())
                ? 0 : -event.velocityY();
        var preV = allowChain
                ? nested.dispatchPreFling(new NestedScrollVelocity(rawVx, rawVy))
                : NestedScrollVelocity.ZERO;
        double remVx = rawVx - preV.vx();
        double remVy = rawVy - preV.vy();
        boolean canMoveX = horizontal != null && (overX != 0
                || (remVx > 0 ? horizontal.offset() < horizontal.maxScrollExtent()
                : remVx < 0 && horizontal.offset() > horizontal.minScrollExtent()));
        boolean canMoveY = vertical != null && (overY != 0
                || (remVy > 0 ? vertical.offset() < vertical.maxScrollExtent()
                : remVy < 0 && vertical.offset() > vertical.minScrollExtent()));
        double localVx = canMoveX ? remVx : 0;
        double localVy = canMoveY ? remVy : 0;
        double immResX = canMoveX ? 0 : remVx;
        double immResY = canMoveY ? 0 : remVy;
        if (localVx == 0 && localVy == 0 && overX == 0 && overY == 0) {
            if (allowChain) {
                nested.dispatchPostFling(preV, new NestedScrollVelocity(immResX, immResY));
            }
            rest();
            return;
        }
        double rawProjX = horizontal == null || overX != 0 ? offset(horizontal)
                : behavior.physics().projectLanding(horizontal.metrics(), horizontal.offset(), localVx);
        double rawProjY = vertical == null || overY != 0 ? offset(vertical)
                : behavior.physics().projectLanding(vertical.metrics(), vertical.offset(), localVy);
        double targetX = landing(horizontal, snapX.get(), startX, overX, localVx);
        double targetY = landing(vertical, snapY.get(), startY, overY, localVy);
        @Nullable SpringSpec springX = null;
        @Nullable SpringSpec springY = null;
        if (horizontal != null && inertiaX != null && overX == 0) {
            @Nullable InertiaOutcome mod = inertiaX.modify(horizontal.metrics(), startX, targetX, localVx);
            if (mod != null) {
                targetX = clamp(horizontal, mod.targetOffset());
                springX = mod.spring();
            }
        }
        if (vertical != null && inertiaY != null && overY == 0) {
            @Nullable InertiaOutcome mod = inertiaY.modify(vertical.metrics(), startY, targetY, localVy);
            if (mod != null) {
                targetY = clamp(vertical, mod.targetOffset());
                springY = mod.spring();
            }
        }
        if (springX != null || springY != null) {
            settleWithSpring(targetX, targetY, localVx, localVy, springX, springY,
                    allowChain, preV.vx(), preV.vy(), immResX, immResY, rawProjX, rawProjY);
        } else {
            settleWithFling(targetX, targetY, Math.hypot(localVx, localVy),
                    allowChain, preV.vx(), preV.vy(), localVx, localVy, immResX, immResY, rawProjX, rawProjY);
        }
    }

    /// Avoids a metrics snapshot on the ordinary continuous wheel path.
    private double wheelTarget(@Nullable ScrollPosition position, ScrollSnapPolicy policy, double delta) {
        if (position == null || delta == 0) return offset(position);
        double current = position.offset();
        if (policy == ScrollSnapPolicy.NONE) return clamp(position, current + delta);
        return clamp(position, policy.wheelTarget(position.metrics(), current, delta, scrollOne.getAsBoolean()));
    }

    /// Handles phase transitions even when the platform sends no remaining travel.
    private void onWheel(RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        if (event.action() != PointerAction.SCROLL || cx.isDefaultPrevented() || !behavior.userScrollEnabled()) return;
        var phase = event.scrollPhase();
        boolean terminal = phase == ScrollPhase.ENDED || phase == ScrollPhase.CANCELLED;
        boolean momentum = event.momentumScroll();
        if (phase == ScrollPhase.MAY_BEGIN) cancelMotion();
        if (momentum) {
            stopMotion();
            if (phase != ScrollPhase.NONE && (!terminal || cx.hasRemainingScroll())) activity(true);
        }
        boolean phased = !momentum && switch (phase) {
            case BEGAN, CHANGED -> event.preciseScroll();
            case ENDED, CANCELLED -> trackpadGestureActive || event.preciseScroll();
            default -> false;
        };
        boolean travel = cx.hasRemainingScroll();
        if (phased && (!trackpadGestureActive || phase == ScrollPhase.BEGAN) && (!terminal || travel)) {
            stopMotion();
            trackpadGestureActive = true;
            activity(true);
            trackpadStartX = offset(horizontal);
            trackpadStartY = offset(vertical);
        }
        if (travel) {
            double dx = cx.remainingScrollX(), dy = cx.remainingScrollY();
            double sign = dx == 0 ? horizontalWheelSign.getAsDouble() : 0;
            NestedScrollSource source = momentum ? NestedScrollSource.FLING
                    : (phased ? NestedScrollSource.TRACKPAD : NestedScrollSource.WHEEL);
            if (momentum || phased) {
                double rawX = sign == 0 ? dx : sign * dy;
                double rawY = sign == 0 ? dy : 0;
                var pre = behavior.scrollChaining()
                        ? nested.dispatchPreScroll(new NestedScrollDelta(rawX, rawY), source)
                        : NestedScrollDelta.ZERO;
                double availX = rawX - pre.dx();
                double availY = rawY - pre.dy();
                double usedX = continuousAxis(horizontal, availX, overX, phased);
                double usedY = continuousAxis(vertical, availY, overY, phased);
                double restX = availX - usedX;
                double restY = availY - usedY;
                var post = behavior.scrollChaining()
                        ? nested.dispatchPostScroll(new NestedScrollDelta(usedX, usedY),
                                new NestedScrollDelta(restX, restY), source)
                        : NestedScrollDelta.ZERO;
                double stretchUsedX = 0;
                double stretchUsedY = 0;
                if (phased && behavior.physics().allowOverscroll()) {
                    double remX = restX - post.dx();
                    double remY = restY - post.dy();
                    if (horizontal != null && remX != 0 && !canChain(ScrollAxis.HORIZONTAL, remX)) {
                        double value = behavior.physics().applyBoundaryOffset(horizontal.metrics(), overX, remX);
                        apply(offset(horizontal), offset(vertical), value, overY, false);
                        stretchUsedX = remX;
                    }
                    if (vertical != null && remY != 0 && !canChain(ScrollAxis.VERTICAL, remY)) {
                        double value = behavior.physics().applyBoundaryOffset(vertical.metrics(), overY, remY);
                        apply(offset(horizontal), offset(vertical), overX, value, false);
                        stretchUsedY = remY;
                    }
                }
                double totalX = pre.dx() + usedX + post.dx() + stretchUsedX;
                double totalY = pre.dy() + usedY + post.dy() + stretchUsedY;
                if (momentum && phase == ScrollPhase.NONE && (usedX != 0 || usedY != 0)) wheelMoved();
                if (sign != 0) cx.consumeScrollDelta(0, sign * totalX);
                else cx.consumeScrollDelta(totalX, totalY);
            } else {
                boolean scaleWheel = event.scrollSource() == ScrollSource.WHEEL && !event.preciseScroll();
                discreteWheel(cx, dx, dy, sign, scaleWheel);
            }
        }
        // A frame can carry both the last movement and the finger lift.
        if (terminal) {
            finishTrackpad();
            if (behavior.scrollChaining() && nested.hasAncestorConnections()
                    && (motion == null || !motion.active)) {
                nested.dispatchPostFling(NestedScrollVelocity.ZERO, NestedScrollVelocity.ZERO);
            }
            rest();
            // Ancestors that consumed earlier samples also need the lift.
            if (behavior.scrollChaining()) return;
        }
        if (travel && (!cx.hasRemainingScroll() || !behavior.scrollChaining())) {
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    /// Consumes local stretch and travel without applying new boundary stretch until after post-scroll.
    private double continuousAxis(@Nullable ScrollPosition position, double delta, double stretch, boolean phased) {
        if (position == null || delta == 0) return 0;
        double unwind = stretch * delta < 0 ? Math.copySign(Math.min(Math.abs(stretch), Math.abs(delta)), delta) : 0;
        stretch += unwind;
        double current = position.offset();
        double next = clamp(position, current + (delta - unwind));
        double used = unwind + (next - current);
        boolean x = position == horizontal;
        apply(x ? next : offset(horizontal), x ? offset(vertical) : next,
                x ? stretch : overX, x ? overY : stretch, false);
        return used;
    }

    /// Returns stretch first, otherwise snaps relative to the original finger contact.
    private void finishTrackpad() {
        boolean active = trackpadGestureActive;
        trackpadGestureActive = false;
        if (overX != 0 || overY != 0) {
            settle(offset(horizontal), offset(vertical), 0);
        } else if (active && (snapX.get().isSnapping() || snapY.get().isSnapping())) {
            snapFrom(trackpadStartX, trackpadStartY);
        }
    }

    /// Clamps consumed travel back into the original signed delta domain.
    private static double clampConsumed(double consumed, double raw) {
        if (raw == 0 || !Double.isFinite(consumed)) return 0;
        return raw > 0 ? Math.clamp(consumed, 0, raw) : Math.clamp(consumed, raw, 0);
    }

    /// Consumes only actual travel, except that each discrete stop owns its wheel notch.
    private void discreteWheel(RoutedEventContext<PointerEvent> cx, double dx, double dy, double sign,
                               boolean scaleWheel) {
        var px = snapX.get();
        var py = snapY.get();
        double rawX = sign == 0 ? dx : sign * dy;
        double rawY = sign == 0 ? dy : 0;
        double effX = rawX, effY = rawY;
        double scaleX = 1.0, scaleY = 1.0;
        if (scaleWheel) {
            var hints = owner.environment().get(Environment.INTERACTION_HINTS);
            int lines = hints.wheelScrollLines();
            if (lines == InteractionHints.WHEEL_SCROLL_PAGE) {
                if (horizontal != null && rawX != 0 && horizontal.viewportExtent() > 0) {
                    effX = Math.copySign(horizontal.viewportExtent() * 0.9, rawX);
                    scaleX = effX / rawX;
                }
                if (vertical != null && rawY != 0 && vertical.viewportExtent() > 0) {
                    effY = Math.copySign(vertical.viewportExtent() * 0.9, rawY);
                    scaleY = effY / rawY;
                }
            } else if (lines != 3) {
                double factor = lines / 3.0;
                effX = rawX * factor;
                effY = rawY * factor;
                scaleX = factor;
                scaleY = factor;
            }
        }
        var pre = behavior.scrollChaining()
                ? nested.dispatchPreScroll(new NestedScrollDelta(effX, effY), NestedScrollSource.WHEEL)
                : NestedScrollDelta.ZERO;
        double availX = effX - pre.dx();
        double availY = effY - pre.dy();
        double x = wheelTarget(horizontal, px, availX);
        double y = wheelTarget(vertical, py, availY);
        double movedX = x - offset(horizontal), movedY = y - offset(vertical);
        if (movedX != 0 || movedY != 0) {
            wheelMoved();
            boolean discreteX = movedX != 0 && px.isSnapping();
            boolean discreteY = movedY != 0 && py.isSnapping();
            if (motion != null) {
                motion.active = false;
                motion.postFlingDispatched = true;
            }
            if (discreteX || discreteY) {
                apply(offset(horizontal), offset(vertical), 0, 0, false);
                settle(x, y, 0);
            } else {
                apply(x, y, 0, 0, false);
            }
        }
        double localUsedX = movedX != 0 && px.isSnapping() ? availX : movedX;
        double localUsedY = movedY != 0 && py.isSnapping() ? availY : movedY;
        var post = behavior.scrollChaining()
                ? nested.dispatchPostScroll(
                        new NestedScrollDelta(localUsedX, localUsedY),
                        new NestedScrollDelta(availX - localUsedX, availY - localUsedY),
                        NestedScrollSource.WHEEL)
                : NestedScrollDelta.ZERO;
        double totalX = pre.dx() + localUsedX + post.dx();
        double totalY = pre.dy() + localUsedY + post.dy();
        if (totalX != 0 || totalY != 0) {
            double consumedX = clampConsumed(totalX / scaleX, rawX);
            double consumedY = clampConsumed(totalY / scaleY, rawY);
            if (sign != 0) cx.consumeScrollDelta(0, sign * consumedX);
            else cx.consumeScrollDelta(consumedX, consumedY);
        }
    }

    /// Aligns each axis to its nearest configured stop.
    public void snapToNearest() {
        snapFrom(offset(horizontal), offset(vertical));
    }

    /// Limits single-stop travel relative to the supplied gesture origin.
    private void snapFrom(double x, double y) {
        settle(horizontal == null ? 0 : snapX.get().snapTarget(horizontal.metrics(), x, horizontal.offset(), scrollOne.getAsBoolean()),
                vertical == null ? 0 : snapY.get().snapTarget(vertical.metrics(), y, vertical.offset(), scrollOne.getAsBoolean()), 0);
    }

    /// Uses the configured ballistic duration or a short return from overscroll.
    private void settle(double x, double y, double speed) {
        double distance = Math.hypot(x - offset(horizontal), y - offset(vertical));
        double stretch = Math.hypot(overX, overY);
        double seconds = stretch > 0 ? behavior.physics().bounceBackDurationSeconds(stretch)
                : behavior.physics().ballisticDurationSeconds(distance, speed);
        move(x, y, Math.round(seconds * 1e9));
    }

    /// Starts a ballistic settle while preserving nested post-fling residual velocity accounting.
    private void settleWithFling(double x, double y, double speed,
                                 boolean trackFling, double preVx, double preVy,
                                 double localVx, double localVy, double pendingPostVx, double pendingPostVy,
                                 double rawProjX, double rawProjY) {
        x = clamp(horizontal, x);
        y = clamp(vertical, y);
        double fromX = offset(horizontal);
        double fromY = offset(vertical);
        double distance = Math.hypot(x - fromX, y - fromY);
        double stretch = Math.hypot(overX, overY);
        double seconds = stretch > 0 ? behavior.physics().bounceBackDurationSeconds(stretch)
                : behavior.physics().ballisticDurationSeconds(distance, speed);
        long nanos = Math.round(seconds * 1e9);
        if (nanos <= 0 || !owner.isMounted() || !owner.animationsEnabled()
                || distance < 0.5 && Math.hypot(overX, overY) < 0.5) {
            if (motion != null) {
                motion.active = false;
                motion.postFlingDispatched = true;
            }
            apply(x, y, 0, 0, false);
            if (trackFling) {
                dispatchResidualPostFling(fromX, fromY, x, y, rawProjX, rawProjY,
                        preVx, preVy, localVx, localVy, pendingPostVx, pendingPostVy);
            }
            rest();
            return;
        }
        if (motion == null) {
            motion = new Motion();
            owner.runtime().addTicker(owner.mountScope(), motion);
        }
        motion.start(x, y, nanos);
        motion.configureFling(trackFling, preVx, preVy, localVx, localVy,
                pendingPostVx, pendingPostVy, rawProjX, rawProjY);
        activity(true);
        owner.runtime().notifyTickerActive();
    }

    /// Drives one or both axes with an analytical spring preserving release velocity.
    private void settleWithSpring(double x, double y, double vx, double vy,
                                  @Nullable SpringSpec sx, @Nullable SpringSpec sy,
                                  boolean trackFling, double preVx, double preVy,
                                  double pendingPostVx, double pendingPostVy,
                                  double rawProjX, double rawProjY) {
        x = clamp(horizontal, x);
        y = clamp(vertical, y);
        double fromX = offset(horizontal);
        double fromY = offset(vertical);
        if (!owner.isMounted() || !owner.animationsEnabled()) {
            if (motion != null) {
                motion.active = false;
                motion.postFlingDispatched = true;
            }
            apply(x, y, 0, 0, false);
            if (trackFling) {
                dispatchResidualPostFling(fromX, fromY, x, y, rawProjX, rawProjY,
                        preVx, preVy, vx, vy, pendingPostVx, pendingPostVy);
            }
            rest();
            return;
        }
        if (motion == null) {
            motion = new Motion();
            owner.runtime().addTicker(owner.mountScope(), motion);
        }
        motion.startSpring(x, y, vx, vy, sx, sy);
        if (!motion.active) {
            apply(x, y, 0, 0, false);
            if (trackFling) {
                dispatchResidualPostFling(fromX, fromY, x, y, rawProjX, rawProjY,
                        preVx, preVy, vx, vy, pendingPostVx, pendingPostVy);
            }
            rest();
            return;
        }
        motion.configureFling(trackFling, preVx, preVy, vx, vy,
                pendingPostVx, pendingPostVy, rawProjX, rawProjY);
        activity(true);
        owner.runtime().notifyTickerActive();
    }

    /// Dispatches boundary-impact residual velocity once when a fling ends or reaches a viewport limit.
    private void dispatchResidualPostFling(double fromX, double fromY, double toX, double toY,
                                           double rawProjX, double rawProjY,
                                           double preVx, double preVy,
                                           double localVx, double localVy,
                                           double pendingPostVx, double pendingPostVy) {
        double resX = residualVelocity(horizontal, fromX, toX, rawProjX, localVx);
        double resY = residualVelocity(vertical, fromY, toY, rawProjY, localVy);
        double consumedVx = preVx + (localVx - resX);
        double consumedVy = preVy + (localVy - resY);
        nested.dispatchPostFling(
                new NestedScrollVelocity(consumedVx, consumedVy),
                new NestedScrollVelocity(pendingPostVx + resX, pendingPostVy + resY));
    }

    /// Computes remaining velocity at boundary impact under constant-deceleration conservation.
    private static double residualVelocity(@Nullable ScrollPosition pos, double from, double to,
                                           double rawProjected, double initialVelocity) {
        if (pos == null || initialVelocity == 0) return 0;
        boolean exceeded = rawProjected < pos.minScrollExtent() - 0.5
                || rawProjected > pos.maxScrollExtent() + 0.5;
        if (!exceeded) return 0;
        double unclamped = Math.abs(rawProjected - from);
        double traveled = Math.abs(to - from);
        if (unclamped <= 0.5) return initialVelocity;
        double ratio = Math.max(0.0, 1.0 - traveled / unclamped);
        return initialVelocity * Math.sqrt(ratio);
    }

    /// Animates one axis while preserving the other coordinate.
    public void animateTo(ScrollAxis axis, double target, Duration duration) {
        Objects.requireNonNull(axis);
        animateTo(axis == ScrollAxis.HORIZONTAL ? target : offset(horizontal),
                axis == ScrollAxis.VERTICAL ? target : offset(vertical), duration);
    }

    /// Animates both axes to bounded coordinates over a nonnegative duration.
    public void animateTo(double x, double y, Duration duration) {
        AxisScrollPosition.checkAnimation(x, duration);
        AxisScrollPosition.checkAnimation(y, duration);
        cancelMotion();
        move(x, y, Math.round(duration.toSeconds() * 1e9 + duration.getNano()));
    }

    /// Starts a finite trajectory or applies the final state without requesting frames.
    private void move(double x, double y, long duration) {
        x = clamp(horizontal, x);
        y = clamp(vertical, y);
        double distance = Math.hypot(x - offset(horizontal), y - offset(vertical));
        if (duration <= 0 || !owner.isMounted() || !owner.animationsEnabled()
                || distance < 0.5 && Math.hypot(overX, overY) < 0.5) {
            if (motion != null) motion.active = false;
            apply(x, y, 0, 0, false);
            rest();
            return;
        }
        if (motion == null) {
            motion = new Motion();
            owner.runtime().addTicker(owner.mountScope(), motion);
        }
        motion.start(x, y, duration);
        activity(true);
        owner.runtime().notifyTickerActive();
    }

    /// Interrupts any motion and clears visual stretch before a programmatic seek.
    public void cancelMotion() {
        stopMotion();
        rest();
    }

    /// Transfers motion to a new gesture without a spurious intermediate idle transition.
    private void stopMotion() {
        cancelWheelIdle();
        trackpadGestureActive = false;
        if (motion != null) {
            motion.active = false;
            motion.postFlingDispatched = true;
        }
        if (overX != 0 || overY != 0) apply(offset(horizontal), offset(vertical), 0, 0, false);
    }

    /// Forgets all transient state when the mount scope retires its ticker.
    public void onUnmount() {
        cancelWheelIdle();
        scrollActive = false;
        trackpadGestureActive = false;
        if (motion != null) {
            motion.active = false;
            motion.postFlingDispatched = true;
        }
        motion = null;
        overX = overY = 0;
        dragging = false;
    }

    /// A single reusable trajectory for logical offsets and boundary stretch.
    @NotNullByDefault
    private final class Motion implements FrameTicker {
        /// Logical endpoints and initial visual stretch.
        private double fromX, fromY, toX, toY, stretchX, stretchY;
        /// Animation clock origin and length in nanoseconds.
        private long start, duration;
        /// Optional per-axis analytical springs overriding easing when supplied by an InertiaModifier.
        private @Nullable SpringState springX, springY;
        /// Timestamp of the previous spring tick.
        private long lastSpringNanos;
        /// Whether this trajectory emits nested post-fling velocity on completion.
        private boolean trackFling;
        /// Guards against double post-fling emission or stale emission after cancellation.
        private boolean postFlingDispatched = true;
        /// Pre-consumed, local, immediate-residual, and unclamped landing values for post-fling accounting.
        private double preVx, preVy, localVx, localVy, pendingPostVx, pendingPostVy, rawProjX, rawProjY;
        /// Whether another sample is needed.
        private boolean active;

        /// Replaces any previous trajectory at the current visible position.
        void start(double x, double y, long nanos) {
            springX = springY = null;
            trackFling = false;
            postFlingDispatched = true;
            fromX = offset(horizontal);
            fromY = offset(vertical);
            stretchX = overX;
            stretchY = overY;
            toX = x;
            toY = y;
            start = Long.MIN_VALUE;
            duration = nanos;
            active = true;
        }

        /// Replaces any previous trajectory with spring settling preserving initial velocities.
        void startSpring(double x, double y, double vx, double vy,
                         @Nullable SpringSpec sx, @Nullable SpringSpec sy) {
            trackFling = false;
            postFlingDispatched = true;
            fromX = offset(horizontal);
            fromY = offset(vertical);
            stretchX = overX;
            stretchY = overY;
            toX = x;
            toY = y;
            springX = new SpringState(sx != null ? sx : SpringSpec.SMOOTH, (float) fromX, (float) vx, (float) x);
            springY = new SpringState(sy != null ? sy : SpringSpec.SMOOTH, (float) fromY, (float) vy, (float) y);
            lastSpringNanos = Long.MIN_VALUE;
            active = !springX.isAtRest() || !springY.isAtRest();
        }

        /// Records nested post-fling parameters for this trajectory.
        void configureFling(boolean enabled, double preVx, double preVy,
                            double localVx, double localVy, double pendingPostVx, double pendingPostVy,
                            double rawProjX, double rawProjY) {
            this.trackFling = enabled;
            this.postFlingDispatched = !enabled;
            this.preVx = preVx;
            this.preVy = preVy;
            this.localVx = localVx;
            this.localVy = localVy;
            this.pendingPostVx = pendingPostVx;
            this.pendingPostVy = pendingPostVy;
            this.rawProjX = rawProjX;
            this.rawProjY = rawProjY;
        }

        /// Emits post-fling once when finishing a tracked fling trajectory.
        private void finishPostFling() {
            if (!trackFling || postFlingDispatched) return;
            postFlingDispatched = true;
            double fX = fromX, fY = fromY, tX = toX, tY = toY;
            double rpX = rawProjX, rpY = rawProjY;
            double pVx = preVx, pVy = preVy, lVx = localVx, lVy = localVy;
            double ppVx = pendingPostVx, ppVy = pendingPostVy;
            var phase = owner.runtime().currentPhase();
            if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                    || phase == CommitPhase.POST_COMMIT_EFFECTS) {
                dispatchResidualPostFling(fX, fY, tX, tY, rpX, rpY, pVx, pVy, lVx, lVy, ppVx, ppVy);
            } else {
                // FrameTicker runs during REACTIVE_PROPAGATION; defer so post-fling callbacks can update signals.
                var guard = owner.mountGuard();
                owner.runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) {
                        dispatchResidualPostFling(fX, fY, tX, tY, rpX, rpY, pVx, pVy, lVx, lVy, ppVx, ppVy);
                    }
                });
            }
        }

        /// Requests frames only until the final sample.
        @Override public boolean isActive() { return active; }

        /// Rechecks live bounds and projects the new geometry in this commit.
        @Override public void tick(long now) {
            if (springX != null && springY != null) {
                if (lastSpringNanos == Long.MIN_VALUE) lastSpringNanos = now;
                float dt = Math.clamp((now - lastSpringNanos) / 1_000_000_000f, 0f, 0.05f);
                lastSpringNanos = now;
                if (!owner.animationsEnabled()) {
                    springX = springY = null;
                    active = false;
                    apply(clamp(horizontal, toX), clamp(vertical, toY), 0, 0, true);
                    finishPostFling();
                    rest();
                    return;
                }
                if (!springX.isAtRest()) springX.advance(dt);
                if (!springY.isAtRest()) springY.advance(dt);
                active = !springX.isAtRest() || !springY.isAtRest();
                double nx = clamp(horizontal, active ? springX.position() : toX);
                double ny = clamp(vertical, active ? springY.position() : toY);
                if (!active) springX = springY = null;
                apply(nx, ny, 0, 0, true);
                if (!active) {
                    finishPostFling();
                    rest();
                }
                return;
            }
            if (start == Long.MIN_VALUE) start = now;
            double t = Math.clamp((double) (now - start) / duration, 0d, 1d);
            active = t < 1 && owner.animationsEnabled();
            if (!active) {
                apply(clamp(horizontal, toX), clamp(vertical, toY), 0, 0, true);
                finishPostFling();
                rest();
                return;
            }
            double rest = 1 - behavior.physics().sampleProgress(t);
            apply(clamp(horizontal, toX + (fromX - toX) * rest),
                    clamp(vertical, toY + (fromY - toY) * rest), stretchX * rest, stretchY * rest, true);
        }
    }
}
