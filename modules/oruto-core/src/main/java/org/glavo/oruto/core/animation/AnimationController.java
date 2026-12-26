package org.glavo.oruto.core.animation;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.UiRuntime;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A scalar playback controller. Standalone playback uses explicit ticks, bound playback uses UI frames.
@SuppressWarnings("exports")
@NotNullByDefault
public final class AnimationController extends Animation {
    /// Unit interval for linear motion.
    private static final Timeline LINEAR = Timeline.of(new KeyFrame(0, 0), new KeyFrame(1, 1));
    /// Immutable value and cue definitions.
    private final Timeline timeline;
    /// Per-controller one-shot cue history.
    private final boolean[] fired;
    /// Scalar output of the most recent sample.
    private float value;

    /// Creates a linear controller from zero to one.
    public AnimationController(long durationNanos) {
        this(durationNanos, LINEAR);
    }

    /// Creates an eased controller from zero to one.
    public AnimationController(long durationNanos, Easing easing) {
        this(durationNanos, Timeline.of(new KeyFrame(0, 0), new KeyFrame(1, 1, easing)));
    }

    /// Creates a controller for an independent playback of the supplied track.
    public AnimationController(long durationNanos, Timeline timeline) {
        super(durationNanos);
        this.timeline = Objects.requireNonNull(timeline);
        fired = new boolean[timeline.cueCount()];
        value = timeline.sample(0);
    }

    /// Creates linear playback tied to the lifetime of a UI scope.
    public AnimationController(UiRuntime runtime, EffectScope scope, long durationNanos) {
        this(durationNanos);
        bind(runtime, scope);
    }

    /// Creates eased playback tied to the lifetime of a UI scope.
    public AnimationController(UiRuntime runtime, EffectScope scope, long durationNanos, Easing easing) {
        this(durationNanos, easing);
        bind(runtime, scope);
    }

    /// Creates timeline playback tied to the lifetime of a UI scope.
    public AnimationController(UiRuntime runtime, EffectScope scope, long durationNanos, Timeline timeline) {
        this(durationNanos, timeline);
        bind(runtime, scope);
    }

    /// Current interpolated scalar, including the last value retained on disposal.
    public float value() {
        checkThread();
        return value;
    }

    /// Publishes the new value before dispatching any crossed cues.
    @Override
    void sample(double previous, double now, Animation owner, boolean notify) {
        float position = (float) (now / durationNanos());
        value = timeline.sample(position);
        if (notify) timeline.cross((float) (previous / durationNanos()), position, fired, owner);
    }
}
