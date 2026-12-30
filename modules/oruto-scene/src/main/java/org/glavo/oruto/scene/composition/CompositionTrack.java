package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;

/// One slot's animation on the host monotonic clock. Tracks with independent scalar channels
/// have no shared timing and throw [UnsupportedOperationException] for single-timeline queries.
@NotNullByDefault
public sealed interface CompositionTrack permits RotationTrack, TranslationTrack, ScaleTrack, OpacityTrack,
        MotionOpacityTrack, MotionTransformTrack, MotionClipTrack, ScrollOpacityTrack, ScrollTransformTrack {
    /// Target decorator.
    long slotId();

    /// Whether this track supplies a layer's opacity.
    default boolean isOpacityTrack() {
        return this instanceof OpacityTrack || this instanceof MotionOpacityTrack || this instanceof ScrollOpacityTrack;
    }

    /// Whether this track supplies a local clipping shape.
    default boolean isClipTrack() {
        return this instanceof MotionClipTrack;
    }

    /// Whether this track supplies an affine transform.
    default boolean isTransformTrack() {
        return !isOpacityTrack() && !isClipTrack();
    }

    /// Time origin of the shared traversal, in nanoseconds.
    default long startTimeNanos() {
        throw new UnsupportedOperationException("Independent motion channels");
    }

    /// Length of one traversal.
    default long durationNanos() {
        throw new UnsupportedOperationException("Independent motion channels");
    }

    /// Easing for each traversal.
    default CompositionCurve curve() {
        throw new UnsupportedOperationException("Independent motion channels");
    }

    /// Behavior past the first traversal.
    default CompositionRepeat repeat() {
        throw new UnsupportedOperationException("Independent motion channels");
    }

    /// Whether a future sample may still change.
    default boolean isActiveAt(long nowNanos) {
        return repeat() != CompositionRepeat.ONCE || nowNanos - startTimeNanos() < durationNanos();
    }

    /// Eased fraction, reversing before easing on alternate traversals.
    default float progressAt(long nowNanos) {
        long elapsed = Math.max(0, nowNanos - startTimeNanos());
        long duration = durationNanos();
        long offset = switch (repeat()) {
            case ONCE -> Math.min(elapsed, duration);
            case LOOP -> elapsed % duration;
            case PING_PONG -> (elapsed / duration & 1) == 0 ? elapsed % duration : duration - elapsed % duration;
        };
        return curve().sample((float) ((double) offset / duration));
    }
}
