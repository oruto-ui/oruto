package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;

/// One slot's independent compositor-driven animation or scroll-driven binding.
@NotNullByDefault
public sealed interface CompositionTrack permits MotionOpacityTrack, MotionTransformTrack, MotionClipTrack,
        ScrollOpacityTrack, ScrollTransformTrack {
    /// Target decorator slot identifier.
    long slotId();

    /// Whether this track supplies a layer's opacity.
    default boolean isOpacityTrack() {
        return this instanceof MotionOpacityTrack || this instanceof ScrollOpacityTrack;
    }

    /// Whether this track supplies a local clipping shape.
    default boolean isClipTrack() {
        return this instanceof MotionClipTrack;
    }

    /// Whether this track supplies an affine transform.
    default boolean isTransformTrack() {
        return !isOpacityTrack() && !isClipTrack();
    }

    /// Whether a future sample on the monotonic clock may still change.
    boolean isActiveAt(long nowNanos);
}
