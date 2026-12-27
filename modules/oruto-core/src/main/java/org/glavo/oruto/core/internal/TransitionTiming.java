package org.glavo.oruto.core.internal;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.animation.Edge;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.TransitionSpec;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.scene.composition.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One monotonic origin and compositor-safe timing for a group of independent channels.
@NotNullByDefault
public record TransitionTiming(long now, @Nullable CompositionSpring spring, long durationNanos,
                               @Nullable CompositionCurve curve) {
    /// Neutral offset, angle or corner radius.
    private static final ScalarMotion ZERO = new ScalarMotion.Constant(0);

    /// Defaults to a smooth spring. UI-only curves and undamped springs snap immediately.
    public static TransitionTiming of(@Nullable TransitionSpec spec, long now) {
        if (spec == null) return new TransitionTiming(now, CompositionSpring.SMOOTH, 0, null);
        if (spec instanceof SpringTransition transition) {
            var physics = transition.spec();
            @Nullable var spring = physics.damping() == 0 ? null : new CompositionSpring(
                    physics.stiffness(), physics.damping(), physics.mass(), physics.restThreshold());
            return new TransitionTiming(now, spring, 0, null);
        }
        var tween = (TweenTransition) spec;
        return new TransitionTiming(now, null, tween.durationNanos(), tween.easing().toCompositionCurve());
    }

    /// Whether the timing can run on the compositor.
    boolean canAnimate() { return spring != null || curve != null && durationNanos > 0; }

    /// Redirects a layout channel in a new coordinate space, scaling its velocity by the same factor.
    ScalarMotion move(ScalarMotion old, float factor, float offset, float target) {
        float from = old.sample(now) * factor + offset;
        return old.isActiveAt(now) ? motion(from, target, old.velocityAt(now) * factor) : motion(from, target);
    }

    /// Starts from rest for a spring or follows the authored tween curve.
    public ScalarMotion motion(float from, float to) {
        if (from == to) return new ScalarMotion.Constant(to);
        if (spring != null) return motion(from, to, 0);
        return curve == null || durationNanos == 0 ? new ScalarMotion.Constant(to)
                : new ScalarMotion.Tween(from, to, now, durationNanos, curve, CompositionRepeat.ONCE);
    }

    /// Redirects an interrupted trajectory, preserving its signed velocity in units per second.
    public ScalarMotion motion(float from, float to, float velocity) {
        if (from == to && velocity == 0) return new ScalarMotion.Constant(to);
        if (spring != null) {
            var channel = new ScalarMotion.Spring(from, to, velocity, now, spring);
            return channel.settlingDurationNanos() == 0 ? new ScalarMotion.Constant(to) : channel;
        }
        if (curve == null || durationNanos == 0) return new ScalarMotion.Constant(to);
        double tangent = velocity * (durationNanos * 1e-9);
        if (from != to) {
            double slope = curve instanceof CompositionCurve.Linear ? 1
                    : ((double) curve.sample(.001f) - curve.sample(0)) / .001f;
            tangent = tangent / ((double) to - from) - slope;
        }
        return new ScalarMotion.Tween(from, to, now, durationNanos, curve, CompositionRepeat.ONCE,
                (float) Math.clamp(tangent, -Float.MAX_VALUE, Float.MAX_VALUE));
    }

    /// Uses the same endpoint pair in opposite directions for entry and exit.
    private ScalarMotion channel(float hidden, float visible, boolean entering) {
        return entering ? motion(hidden, visible) : motion(visible, hidden);
    }

    /// Builds only the decorators with nonzero duration. All slots belong to this transition alone.
    public CompositionBinding presence(PresenceTransition effect, Rect bounds, boolean entering) {
        @Nullable MotionOpacityTrack fade = null;
        @Nullable MotionTransformTrack transform = null;
        @Nullable MotionClipTrack clip = null;
        if (effect.opacityFrom() != null) {
            var alpha = channel(effect.opacityFrom(), 1, entering);
            if (!alpha.isConstant()) fade = new MotionOpacityTrack(CompositionSlot.allocate().id(), alpha);
        }
        float dx = effect.slideX() + bounds.width() * effect.slideFractionX();
        float dy = effect.slideY() + bounds.height() * effect.slideFractionY();
        float factor = effect.scaleFrom() == null ? 1 : effect.scaleFrom();
        if (dx != 0 || dy != 0 || factor != 1) {
            var x = channel(dx, 0, entering);
            var y = channel(dy, 0, entering);
            var scale = channel(factor, 1, entering);
            if (!x.isConstant() || !y.isConstant() || !scale.isConstant()) {
                transform = new MotionTransformTrack(CompositionSlot.allocate().id(), x, y, scale, scale,
                        ZERO, bounds.centerX(), bounds.centerY());
            }
        }
        @Nullable var edge = effect.clipEdge();
        if (edge != null) {
            float l = bounds.x(), r = bounds.maxX(), t = bounds.y(), b = bounds.maxY();
            var left = channel(edge == Edge.RIGHT ? r : l, l, entering);
            var right = channel(edge == Edge.LEFT ? l : r, r, entering);
            var top = channel(edge == Edge.BOTTOM ? b : t, t, entering);
            var bottom = channel(edge == Edge.TOP ? t : b, b, entering);
            if (!left.isConstant() || !right.isConstant() || !top.isConstant() || !bottom.isConstant()) {
                clip = new MotionClipTrack(CompositionSlot.allocate().id(), left, top, right, bottom, ZERO);
            }
        }
        return new CompositionBinding(transform, fade, clip);
    }

    /// Computes the same cutoff as a fresh channel without allocating a slot.
    private long duration(float from, float to) {
        if (from == to) return 0;
        if (spring != null) return spring.settlingDurationNanos(from, to, 0);
        return curve == null ? 0 : durationNanos;
    }

    /// Finds the last settling channel for a presence descriptor at the supplied size.
    public long duration(PresenceTransition effect, Rect bounds) {
        long time = Math.max(duration(effect.slideX() + bounds.width() * effect.slideFractionX(), 0),
                duration(effect.slideY() + bounds.height() * effect.slideFractionY(), 0));
        if (effect.opacityFrom() != null) time = Math.max(time, duration(effect.opacityFrom(), 1));
        if (effect.scaleFrom() != null) time = Math.max(time, duration(effect.scaleFrom(), 1));
        if (effect.clipEdge() != null) {
            time = Math.max(time, switch (effect.clipEdge()) {
                case LEFT, RIGHT -> duration(bounds.x(), bounds.maxX());
                case TOP, BOTTOM -> duration(bounds.y(), bounds.maxY());
            });
        }
        return time;
    }

    /// Exact channel duration in nanoseconds, or the maximum long for a repeating timeline.
    public static long duration(ScalarMotion motion) {
        return switch (motion) {
            case ScalarMotion.Constant ignored -> 0;
            case ScalarMotion.Spring s -> s.settlingDurationNanos();
            case ScalarMotion.Tween t -> t.repeat() == CompositionRepeat.ONCE ? t.durationNanos() : Long.MAX_VALUE;
            case ScalarMotion.Keyframes k -> k.repeat() == CompositionRepeat.ONCE ? k.durationNanos() : Long.MAX_VALUE;
        };
    }

    /// Latest cutoff among all independently timed channels of one decorator.
    public static long duration(@Nullable CompositionTrack track) {
        return switch (track) {
            case null -> 0;
            case MotionOpacityTrack m -> duration(m.opacity());
            case MotionTransformTrack m -> Math.max(duration(m.rotationRadians()),
                    Math.max(Math.max(duration(m.translateX()), duration(m.translateY())),
                            Math.max(duration(m.scaleX()), duration(m.scaleY()))));
            case MotionClipTrack m -> Math.max(duration(m.cornerRadius()),
                    Math.max(Math.max(duration(m.left()), duration(m.right())),
                            Math.max(duration(m.top()), duration(m.bottom()))));
            default -> track.repeat() == CompositionRepeat.ONCE ? track.durationNanos() : Long.MAX_VALUE;
        };
    }

    /// Latest cutoff among all decorators starting together.
    public static long duration(CompositionBinding binding) {
        return Math.max(duration(binding.clipTrack()),
                Math.max(duration(binding.transformTrack()), duration(binding.opacityTrack())));
    }
}
