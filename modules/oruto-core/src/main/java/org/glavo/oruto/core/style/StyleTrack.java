package org.glavo.oruto.core.style;

import org.glavo.oruto.core.animation.SpringState;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A continuous presentation between immutable property values.
@NotNullByDefault
final class StyleTrack<T> {
    /// Property domain and interpolation.
    private final StyleKey<T> key;
    /// Presentation at the previous frame.
    T presented;
    /// Destination after the current cascade.
    T target;
    /// Endpoints for normalized progress.
    private T from, to;
    /// Active spring in endpoint coordinates.
    private @Nullable SpringState spring;
    /// Specification of the active spring, if any.
    private @Nullable SpringTransition physics;
    /// Active tween.
    private @Nullable TweenTransition tween;
    /// Tween start or last spring sample in nanoseconds.
    private long sampledAt;
    /// Tangent correction preserving speed across scalar tween interruptions.
    private float tangent;
    /// The first resolution initializes presentation without animating.
    private boolean initialized;

    /// Starts at the property's default.
    StyleTrack(StyleKey<T> key) {
        this.key = key;
        from = to = target = presented = key.defaultValue();
    }

    /// Whether this slot has already received its initial value.
    boolean initialized() {
        return initialized;
    }

    /// Whether a future frame can change the presentation.
    boolean active() {
        return spring != null || tween != null;
    }

    /// Applies the target after sampling any in-flight motion at this frame time.
    int update(T next, T instant, @Nullable TransitionSpec transition, long now) {
        T previous = presented;
        @Nullable ValueInterpolator<T> interpolator = key.interpolator();
        if (!initialized || interpolator == null || transition == null
                || transition instanceof TweenTransition t && t.durationNanos() == 0) {
            initialized = true;
            spring = null;
            tween = null;
            presented = instant;
        } else {
            advance(now, interpolator);
            if (!target.equals(next)) redirect(next, transition, now);
        }
        target = next;
        if (!active()) {
            physics = null;
            from = to = presented;
        }
        return previous.equals(presented) ? 0 : key.domain().mask();
    }

    /// Reversals stay on the same spring, including for colors and composite values.
    private void redirect(T next, TransitionSpec transition, long now) {
        if (spring != null && transition.equals(physics) && (next.equals(from) || next.equals(to))) {
            spring.setTarget(next.equals(from) ? 0f : 1f);
            if (spring.isAtRest()) {
                spring = null;
                presented = next;
            }
            return;
        }
        boolean interrupted = active();
        float speed = interrupted ? relativeSpeed(next, now) : 0;
        from = presented;
        to = next;
        sampledAt = now;
        spring = null;
        tween = null;
        if (next.equals(presented)) return;
        switch (transition) {
            case SpringTransition nextPhysics -> {
                physics = nextPhysics;
                spring = new SpringState(nextPhysics.spec(), 0f, speed, 1f);
            }
            case TweenTransition time -> {
                tween = time;
                tangent = 0;
                if (interrupted && next instanceof Float) {
                    float slope = (time.easing().apply(0.001f) - time.easing().apply(0)) * 1000;
                    float candidate = speed * (time.durationNanos() * 1e-9f) - slope;
                    tangent = Float.isFinite(candidate) ? candidate : 0f;
                }
            }
        }
    }

    /// Converts a scalar's old velocity to the new track's progress per second.
    private float relativeSpeed(T next, long now) {
        if (!(next instanceof Float destination) || !(presented instanceof Float current)
                || !(from instanceof Float a) || !(to instanceof Float b) || destination.floatValue() == current) {
            return 0;
        }
        float velocity;
        if (spring != null) {
            velocity = spring.velocity();
        } else {
            var time = Objects.requireNonNull(tween);
            float p = progress(now, time);
            float low = Math.max(0, p - 0.001f), high = Math.min(1, p + 0.001f);
            velocity = (ease(time, high) - ease(time, low)) / ((high - low) * (time.durationNanos() * 1e-9f));
        }
        float result = (float) ((double) velocity * (((double) b - a) / ((double) destination - current)));
        return Float.isFinite(result) ? result : 0f;
    }

    /// Returns elapsed normalized time, clamped to the animation duration.
    private float progress(long now, TweenTransition time) {
        return Math.clamp((now - sampledAt) / (float) time.durationNanos(), 0f, 1f);
    }

    /// The Hermite correction vanishes with zero derivative at the destination.
    private float ease(TweenTransition time, float t) {
        return time.easing().apply(t) + tangent * t * (1 - t) * (1 - t);
    }

    /// Samples only at increasing timestamps and snaps to the exact endpoint at rest.
    private void advance(long now, ValueInterpolator<T> interpolator) {
        if (now <= sampledAt) return;
        if (spring != null) {
            float p = spring.advance((now - sampledAt) * 1e-9f);
            sampledAt = now;
            if (spring.isAtRest()) spring = null;
            presented = spring == null ? target : interpolator.interpolate(from, to, p);
        } else if (tween != null) {
            float t = progress(now, tween);
            if (t >= 1) tween = null;
            presented = tween == null ? target : interpolator.interpolate(from, to, ease(tween, t));
        }
    }
}
