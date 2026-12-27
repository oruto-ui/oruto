package org.glavo.oruto.core.animation;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.internal.CompositionAttachment;
import org.glavo.oruto.scene.composition.*;
import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Interruptible visual motion independent of layout, hit testing and UI frame ticks.
/// Target transitions configured before mounting start on mount. Explicit scalar motions
/// use their own absolute timestamps. A mount's animations are discarded on disposal.
@NotNullByDefault
@SuppressWarnings("exports")
public final class CompositionAnimator {
    /// One component of the visual pose, including its neutral value for reset.
    @NotNullByDefault
    private static final class Channel {
        /// Value before any animation.
        private final ScalarMotion identity;
        /// Current absolute or pending motion.
        private ScalarMotion motion;
        /// Only target transitions created before mounting need a new time origin.
        private boolean relative;

        /// Creates an inactive channel.
        Channel(float value) {
            identity = motion = new ScalarMotion.Constant(value);
        }

        /// Publishes a validated descriptor.
        void set(ScalarMotion value, boolean relative) {
            motion = value;
            this.relative = relative;
        }

        /// Preserves the requested easing on a fresh transition and momentum on interruption.
        ScalarMotion tween(float target, long now, long duration, CompositionCurve curve) {
            if (duration > 0 && !motion.isActiveAt(now) && motion.sample(now) != target) {
                return new ScalarMotion.Tween(motion.sample(now), target, now, duration, curve, CompositionRepeat.ONCE);
            }
            return motion.redirectToTween(target, now, duration, curve);
        }

        /// Moves a deferred transition onto the host clock without recomputing its cutoff.
        void mount(long now) {
            if (!relative) return;
            if (motion instanceof ScalarMotion.Tween t) {
                motion = new ScalarMotion.Tween(t.from(), t.to(), now, t.durationNanos(),
                        t.curve(), t.repeat(), t.initialTangent());
            } else if (motion instanceof ScalarMotion.Spring s) {
                motion = new ScalarMotion.Spring(s.from(), s.to(), s.initialVelocity(), now,
                        s.physics(), s.settlingDurationNanos());
            }
            relative = false;
        }

        /// Resolves a finite motion to its target and a loop to its origin.
        void snap() {
            if (!motion.isConstant()) set(new ScalarMotion.Constant(motion.endpointValue()), false);
        }
    }

    /// Owner of all visual overrides.
    private final Widget widget;
    /// Outer opacity multiplier.
    private final Channel opacity = new Channel(1);
    /// Horizontal offset in logical units.
    private final Channel tx = new Channel(0);
    /// Vertical offset in logical units.
    private final Channel ty = new Channel(0);
    /// Horizontal scale.
    private final Channel sx = new Channel(1);
    /// Vertical scale.
    private final Channel sy = new Channel(1);
    /// Rotation in radians.
    private final Channel rotation = new Channel(0);
    /// Stable order for mount and cancellation.
    private final Channel @Unmodifiable [] channels = {opacity, tx, ty, sx, sy, rotation};
    /// Opacity decorator, zero until used.
    private long opacitySlot;
    /// Shared transform decorator, zero until used.
    private long transformSlot;
    /// Horizontal fraction of the latest widget bounds.
    private float pivotX = .5f;
    /// Vertical fraction of the latest widget bounds.
    private float pivotY = .5f;

    /// Creates a controller without a frame subscription.
    private CompositionAnimator(Widget widget) { this.widget = widget; }

    /// Gets the widget's controller, installing it once. Only assigned decorators override the skin.
    public static CompositionAnimator attach(Widget widget) {
        @Nullable var installed = widget.property(CompositionAttachment.KEY);
        if (installed != null) return installed.animator();
        var animator = new CompositionAnimator(widget);
        widget.setProperty(CompositionAttachment.KEY, new CompositionAttachment(animator, animator::mount, animator::project));
        if (widget.isMounted()) animator.mount();
        return animator;
    }

    /// Starts pending target transitions together and binds cleanup to this generation.
    private void mount() {
        long now = now();
        for (var channel : channels) channel.mount(now);
        widget.mountScope().onDispose(this::clear);
    }

    /// Reads the unscaled presentation clock once per transition.
    private long now() {
        return widget.isMounted() ? widget.runtime().monotonicClock().getAsLong() : 0L;
    }

    /// Resolves the pivot from current parent-space geometry, including after a resize.
    private @Nullable CompositionBinding project(Rect bounds) {
        if (transformSlot == 0 && opacitySlot == 0) return null;
        if (widget.environment().get(Environment.REDUCED_MOTION)) snap();
        return new CompositionBinding(transformSlot == 0 ? null : new MotionTransformTrack(transformSlot,
                tx.motion, ty.motion, sx.motion, sy.motion, rotation.motion,
                bounds.x() + bounds.width() * pivotX, bounds.y() + bounds.height() * pivotY),
                opacitySlot == 0 ? null : new MotionOpacityTrack(opacitySlot, opacity.motion));
    }

    /// Checks the mutation phase before publishing either component of an update.
    private void change(Channel channel) {
        widget.markDirty(DirtyDomain.PAINT);
        if (channel == opacity) {
            if (opacitySlot == 0) opacitySlot = CompositionSlot.allocate().id();
        } else if (transformSlot == 0) transformSlot = CompositionSlot.allocate().id();
    }

    /// Replaces one channel while preserving all other time origins.
    private CompositionAnimator set(Channel channel, ScalarMotion motion, boolean relative) {
        Objects.requireNonNull(motion);
        change(channel);
        channel.set(motion, relative);
        return this;
    }

    /// Publishes a pair with one paint invalidation.
    private CompositionAnimator set(Channel x, ScalarMotion a, Channel y, ScalarMotion b, boolean relative) {
        Objects.requireNonNull(a);
        Objects.requireNonNull(b);
        change(x);
        x.set(a, relative);
        y.set(b, relative);
        return this;
    }

    /// Sets the pivot as fractions of the widget bounds, initially the center.
    public CompositionAnimator pivot(float normalizedX, float normalizedY) {
        if (!Float.isFinite(normalizedX) || !Float.isFinite(normalizedY)) {
            throw new IllegalArgumentException("Non-finite pivot");
        }
        widget.markDirty(DirtyDomain.PAINT);
        pivotX = normalizedX;
        pivotY = normalizedY;
        return this;
    }

    /// Redirects the outer opacity multiplier with the current velocity.
    public CompositionAnimator opacityTo(float target, CompositionSpring spring) {
        return set(opacity, opacity.motion.redirectToSpring(target, now(), spring), !widget.isMounted());
    }

    /// Tweens the outer opacity multiplier, snapping for a nonpositive duration.
    public CompositionAnimator opacityTo(float target, Duration duration, CompositionCurve curve) {
        return set(opacity, opacity.tween(target, now(), duration.toNanos(), curve), !widget.isMounted());
    }

    /// Redirects both translation axes at the same instant.
    public CompositionAnimator translateTo(float x, float y, CompositionSpring spring) {
        long now = now();
        return set(tx, tx.motion.redirectToSpring(x, now, spring),
                ty, ty.motion.redirectToSpring(y, now, spring), !widget.isMounted());
    }

    /// Tweens the logical offset without changing the widget's layout.
    public CompositionAnimator translateTo(float x, float y, Duration duration, CompositionCurve curve) {
        long now = now(), nanos = duration.toNanos();
        return set(tx, tx.tween(x, now, nanos, curve), ty, ty.tween(y, now, nanos, curve), !widget.isMounted());
    }

    /// Redirects both scale factors about the current pivot.
    public CompositionAnimator scaleTo(float x, float y, CompositionSpring spring) {
        long now = now();
        return set(sx, sx.motion.redirectToSpring(x, now, spring),
                sy, sy.motion.redirectToSpring(y, now, spring), !widget.isMounted());
    }

    /// Tweens both scale factors about the current pivot.
    public CompositionAnimator scaleTo(float x, float y, Duration duration, CompositionCurve curve) {
        long now = now(), nanos = duration.toNanos();
        return set(sx, sx.tween(x, now, nanos, curve), sy, sy.tween(y, now, nanos, curve), !widget.isMounted());
    }

    /// Redirects rotation while retaining angular velocity.
    public CompositionAnimator rotateTo(float radians, CompositionSpring spring) {
        return set(rotation, rotation.motion.redirectToSpring(radians, now(), spring), !widget.isMounted());
    }

    /// Tweens an absolute angle in radians.
    public CompositionAnimator rotateTo(float radians, Duration duration, CompositionCurve curve) {
        return set(rotation, rotation.tween(radians, now(), duration.toNanos(), curve), !widget.isMounted());
    }

    /// Plays an explicit opacity timeline.
    public CompositionAnimator animateOpacity(ScalarMotion motion) { return set(opacity, motion, false); }

    /// Plays independent logical offsets.
    public CompositionAnimator animateTranslate(ScalarMotion x, ScalarMotion y) {
        return set(tx, x, ty, y, false);
    }

    /// Plays independent scale factors.
    public CompositionAnimator animateScale(ScalarMotion x, ScalarMotion y) {
        return set(sx, x, sy, y, false);
    }

    /// Plays an explicit angle timeline in radians.
    public CompositionAnimator animateRotation(ScalarMotion radians) { return set(rotation, radians, false); }

    /// Resolves every channel without scheduling another UI update.
    private void snap() {
        for (var channel : channels) channel.snap();
    }

    /// Replaces running motion with its static reduced-motion pose.
    public CompositionAnimator snapToTargets() {
        widget.markDirty(DirtyDomain.PAINT);
        snap();
        return this;
    }

    /// Discards motion and restores any underlying widget or skin decorators.
    public CompositionAnimator reset() {
        widget.markDirty(DirtyDomain.PAINT);
        clear();
        return this;
    }

    /// Retires the current slot identities without touching a disposing widget.
    private void clear() {
        opacitySlot = transformSlot = 0;
        pivotX = pivotY = .5f;
        for (var channel : channels) channel.set(channel.identity, false);
    }
}
