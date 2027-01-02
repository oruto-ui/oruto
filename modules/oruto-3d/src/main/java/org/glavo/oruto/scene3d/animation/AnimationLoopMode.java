package org.glavo.oruto.scene3d.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// Playback wrap behavior when an {@link AnimationAction3D} reaches the end of its clip duration.
@NotNullByDefault
public enum AnimationLoopMode {
    /// Plays once, clamps at the boundary timestamp, and marks the action finished so idle tickers stop immediately.
    ONCE_CLAMP,
    /// Wraps continuously modulo the clip duration.
    REPEAT,
    /// Oscillates forward and backward between {@code 0} and the clip duration.
    PING_PONG
}
