package org.glavo.oruto.core.scroll;

import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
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

    /// Whether this axis accepts logical movement or boundary stretch.
    private boolean scrollable(@Nullable ScrollPosition position) {
        return position != null && (position.maxScrollExtent() > position.minScrollExtent()
                || behavior.physics().allowOverscroll());
    }

    /// Yields orthogonal gestures and lets an ancestor own a drag starting at a hard limit.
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
        return !canChain(axis, delta);
    }

    /// An accepting ancestor takes precedence over local boundary stretch.
    private boolean canChain(ScrollAxis axis, double delta) {
        if (!behavior.scrollChaining()) return false;
        for (@Nullable Widget p = owner.parent(); p != null; p = p.parent()) {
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

    /// Passes the entire orthogonal delta through an unsupported axis.
    private void dragBy(double dx, double dy) {
        if (dx != 0) {
            if (horizontal == null) chain(ScrollAxis.HORIZONTAL, dx);
            else dragAxis(horizontal, dx, overX);
        }
        if (dy != 0) {
            if (vertical == null) chain(ScrollAxis.VERTICAL, dy);
            else dragAxis(vertical, dy, overY);
        }
    }

    /// Offers unused travel to enclosing viewports up to the first chaining barrier.
    private double chain(ScrollAxis axis, double rest) {
        if (!behavior.scrollChaining() || rest == 0) return rest;
        for (@Nullable Widget p = owner.parent(); p != null; p = p.parent()) {
            if (p instanceof ScrollableViewport ancestor) {
                rest = ancestor.consumeChainedScroll(axis, rest);
                if (rest == 0 || !ancestor.scrollChaining()) break;
            }
        }
        return rest;
    }

    /// Unwinds stretch, consumes local travel, chains the remainder, then stretches at the boundary.
    private void dragAxis(ScrollPosition position, double delta, double stretch) {
        if (stretch * delta < 0) {
            double unwind = Math.copySign(Math.min(Math.abs(stretch), Math.abs(delta)), delta);
            stretch += unwind;
            delta -= unwind;
        }
        boolean x = position == horizontal;
        double current = position.offset();
        double next = clamp(position, current + delta);
        double rest = delta - (next - current);
        apply(x ? next : offset(horizontal), x ? offset(vertical) : next,
                x ? stretch : overX, x ? overY : stretch, false);
        rest = chain(position.axis(), rest);
        if (rest != 0 && behavior.physics().allowOverscroll()) {
            double value = behavior.physics().applyBoundaryOffset(position.metrics(), stretch, rest);
            apply(offset(horizontal), offset(vertical), x ? value : overX, x ? overY : value, false);
        }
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

    /// Releases capture and returns any stretch even when the gesture was cancelled.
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
        double vx = horizontal == null || horizontal.minScrollExtent() == horizontal.maxScrollExtent()
                ? 0 : -event.velocityX();
        double vy = vertical == null || vertical.minScrollExtent() == vertical.maxScrollExtent()
                ? 0 : -event.velocityY();
        double targetX = landing(horizontal, snapX.get(), startX, overX, vx);
        double targetY = landing(vertical, snapY.get(), startY, overY, vy);
        @Nullable SpringSpec springX = null;
        @Nullable SpringSpec springY = null;
        if (horizontal != null && inertiaX != null && overX == 0) {
            @Nullable InertiaOutcome mod = inertiaX.modify(horizontal.metrics(), startX, targetX, vx);
            if (mod != null) {
                targetX = clamp(horizontal, mod.targetOffset());
                springX = mod.spring();
            }
        }
        if (vertical != null && inertiaY != null && overY == 0) {
            @Nullable InertiaOutcome mod = inertiaY.modify(vertical.metrics(), startY, targetY, vy);
            if (mod != null) {
                targetY = clamp(vertical, mod.targetOffset());
                springY = mod.spring();
            }
        }
        if (springX != null || springY != null) {
            settleWithSpring(targetX, targetY, vx, vy, springX, springY);
        } else {
            settle(targetX, targetY, Math.hypot(vx, vy));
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
            if (momentum || phased) {
                double usedX = continuousAxis(horizontal, sign == 0 ? dx : sign * dy, overX, phased);
                double usedY = continuousAxis(vertical, sign == 0 ? dy : 0, overY, phased);
                if (momentum && phase == ScrollPhase.NONE && (usedX != 0 || usedY != 0)) wheelMoved();
                if (sign != 0) cx.consumeScrollDelta(0, sign * usedX);
                else cx.consumeScrollDelta(usedX, usedY);
            } else {
                boolean scaleWheel = event.scrollSource() == ScrollSource.WHEEL && !event.preciseScroll();
                discreteWheel(cx, dx, dy, sign, scaleWheel);
            }
        }
        // A frame can carry both the last movement and the finger lift.
        if (terminal) {
            finishTrackpad();
            rest();
            // Ancestors that consumed earlier samples also need the lift.
            if (behavior.scrollChaining()) return;
        }
        if (travel && (!cx.hasRemainingScroll() || !behavior.scrollChaining())) {
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    /// Consumes local stretch and travel, leaving chainable deltas for the bubbling route.
    private double continuousAxis(@Nullable ScrollPosition position, double delta, double stretch, boolean phased) {
        if (position == null || delta == 0) return 0;
        double unwind = stretch * delta < 0 ? Math.copySign(Math.min(Math.abs(stretch), Math.abs(delta)), delta) : 0;
        stretch += unwind;
        double current = position.offset();
        double next = clamp(position, current + (delta - unwind));
        double used = unwind + (next - current);
        double rest = delta - used;
        boolean x = position == horizontal;
        apply(x ? next : offset(horizontal), x ? offset(vertical) : next,
                x ? stretch : overX, x ? overY : stretch, false);
        if (phased && rest != 0 && behavior.physics().allowOverscroll() && !canChain(position.axis(), rest)) {
            double value = behavior.physics().applyBoundaryOffset(position.metrics(), stretch, rest);
            apply(offset(horizontal), offset(vertical), x ? value : overX, x ? overY : value, false);
            return delta;
        }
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
        double x = wheelTarget(horizontal, px, effX);
        double y = wheelTarget(vertical, py, effY);
        double movedX = x - offset(horizontal), movedY = y - offset(vertical);
        if (movedX != 0 || movedY != 0) {
            wheelMoved();
            boolean discreteX = movedX != 0 && px.isSnapping();
            boolean discreteY = movedY != 0 && py.isSnapping();
            if (motion != null) motion.active = false;
            if (discreteX || discreteY) {
                apply(offset(horizontal), offset(vertical), 0, 0, false);
                settle(x, y, 0);
            } else {
                apply(x, y, 0, 0, false);
            }
            double consumedX = discreteX ? rawX : clampConsumed(movedX / scaleX, rawX);
            double consumedY = discreteY ? rawY : clampConsumed(movedY / scaleY, rawY);
            if (sign != 0) cx.consumeScrollDelta(0, discreteX ? dy : sign * consumedX);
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

    /// Drives one or both axes with an analytical spring preserving release velocity.
    private void settleWithSpring(double x, double y, double vx, double vy,
                                  @Nullable SpringSpec sx, @Nullable SpringSpec sy) {
        x = clamp(horizontal, x);
        y = clamp(vertical, y);
        if (!owner.isMounted() || owner.environment().get(Environment.REDUCED_MOTION)) {
            if (motion != null) motion.active = false;
            apply(x, y, 0, 0, false);
            rest();
            return;
        }
        if (motion == null) {
            motion = new Motion();
            owner.runtime().addTicker(owner.mountScope(), motion);
        }
        motion.startSpring(x, y, vx, vy, sx, sy);
        activity(true);
        owner.runtime().notifyTickerActive();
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
        if (duration <= 0 || !owner.isMounted() || owner.environment().get(Environment.REDUCED_MOTION)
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
        if (motion != null) motion.active = false;
        if (overX != 0 || overY != 0) apply(offset(horizontal), offset(vertical), 0, 0, false);
    }

    /// Forgets all transient state when the mount scope retires its ticker.
    public void onUnmount() {
        cancelWheelIdle();
        scrollActive = false;
        trackpadGestureActive = false;
        if (motion != null) motion.active = false;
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
        /// Whether another sample is needed.
        private boolean active;

        /// Replaces any previous trajectory at the current visible position.
        void start(double x, double y, long nanos) {
            springX = springY = null;
            fromX = offset(horizontal);
            fromY = offset(vertical);
            stretchX = overX;
            stretchY = overY;
            toX = x;
            toY = y;
            start = owner.runtime().frameTimeNanos();
            duration = nanos;
            active = true;
        }

        /// Replaces any previous trajectory with spring settling preserving initial velocities.
        void startSpring(double x, double y, double vx, double vy,
                         @Nullable SpringSpec sx, @Nullable SpringSpec sy) {
            fromX = offset(horizontal);
            fromY = offset(vertical);
            stretchX = overX;
            stretchY = overY;
            toX = x;
            toY = y;
            springX = new SpringState(sx != null ? sx : SpringSpec.SMOOTH, (float) fromX, (float) vx, (float) x);
            springY = new SpringState(sy != null ? sy : SpringSpec.SMOOTH, (float) fromY, (float) vy, (float) y);
            lastSpringNanos = owner.runtime().frameTimeNanos();
            active = !springX.isAtRest() || !springY.isAtRest();
        }

        /// Requests frames only until the final sample.
        @Override public boolean isActive() { return active; }

        /// Rechecks live bounds and projects the new geometry in this commit.
        @Override public void tick(long now) {
            if (springX != null && springY != null) {
                float dt = Math.clamp((now - lastSpringNanos) / 1_000_000_000f, 0f, 0.05f);
                lastSpringNanos = now;
                if (owner.environment().get(Environment.REDUCED_MOTION)) {
                    springX = springY = null;
                    active = false;
                    apply(clamp(horizontal, toX), clamp(vertical, toY), 0, 0, true);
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
                if (!active) rest();
                return;
            }
            double t = Math.clamp((double) (now - start) / duration, 0d, 1d);
            active = t < 1 && !owner.environment().get(Environment.REDUCED_MOTION);
            if (!active) {
                apply(clamp(horizontal, toX), clamp(vertical, toY), 0, 0, true);
                rest();
                return;
            }
            double rest = 1 - behavior.physics().sampleProgress(t);
            apply(clamp(horizontal, toX + (fromX - toX) * rest),
                    clamp(vertical, toY + (fromY - toY) * rest), stretchX * rest, stretchY * rest, true);
        }
    }
}
