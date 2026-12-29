package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

import java.util.Objects;

/// Surface-local pointer sample in logical units on the platform clock.
@NotNullByDefault
public record HostPointerEvent(int pointerId, HostPointerKind kind, HostPointerAction action,
                               float logicalX, float logicalY, float scrollDeltaX, float scrollDeltaY,
                               int button, int buttonsMask, int modifiersMask, long timestampNanos,
                               HostScrollSource scrollSource, HostScrollPhase scrollPhase,
                               boolean preciseScroll, boolean momentumScroll,
                               float gestureScale, float gestureRotationRadians,
                               HostStylusTool stylusTool, float pressure, float tiltXRadians, float tiltYRadians, float twistRadians,
                               float relativeDeltaX, float relativeDeltaY) {
    /// Requires finite gesture values and a positive incremental scale.
    public HostPointerEvent {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(stylusTool);
        float limit = (float) (Math.PI / 2);
        if (!Float.isFinite(pressure) || pressure < 0 || pressure > 1
                || !(Math.abs(tiltXRadians) <= limit) || !(Math.abs(tiltYRadians) <= limit)
                || !Float.isFinite(twistRadians) || !Float.isFinite(relativeDeltaX) || !Float.isFinite(relativeDeltaY)) {
            throw new IllegalArgumentException("Invalid pointer axes");
        }
        Objects.requireNonNull(action);
        Objects.requireNonNull(scrollSource);
        Objects.requireNonNull(scrollPhase);
        if (!Float.isFinite(gestureScale) || gestureScale <= 0 || !Float.isFinite(gestureRotationRadians)) {
            throw new IllegalArgumentException("Invalid gesture transform");
        }
    }

    /// Creates a sample with scroll metadata and an identity gesture transform.
    public HostPointerEvent(int pointerId, HostPointerKind kind, HostPointerAction action,
                            float logicalX, float logicalY, float scrollDeltaX, float scrollDeltaY,
                            int button, int buttonsMask, int modifiersMask, long timestampNanos,
                            HostScrollSource scrollSource, HostScrollPhase scrollPhase,
                            boolean preciseScroll, boolean momentumScroll) {
        this(pointerId, kind, action, logicalX, logicalY, scrollDeltaX, scrollDeltaY,
                button, buttonsMask, modifiersMask, timestampNanos, scrollSource, scrollPhase,
                preciseScroll, momentumScroll, 1f, 0f);
    }

    /// Creates a sample without platform scroll metadata.
    public HostPointerEvent(int pointerId, HostPointerKind kind, HostPointerAction action,
                            float logicalX, float logicalY, float scrollDeltaX, float scrollDeltaY,
                            int button, int buttonsMask, int modifiersMask, long timestampNanos) {
        this(pointerId, kind, action, logicalX, logicalY, scrollDeltaX, scrollDeltaY,
                button, buttonsMask, modifiersMask, timestampNanos,
                HostScrollSource.UNKNOWN, HostScrollPhase.NONE, false, false);
    }

    /// Creates a legacy sample with neutral device axes.
    public HostPointerEvent(int pointerId, HostPointerKind kind, HostPointerAction action,
                               float logicalX, float logicalY, float scrollDeltaX, float scrollDeltaY,
                               int button, int buttonsMask, int modifiersMask, long timestampNanos,
                               HostScrollSource scrollSource, HostScrollPhase scrollPhase,
                               boolean preciseScroll, boolean momentumScroll,
                               float gestureScale, float gestureRotationRadians) {
        this(pointerId, kind, action, logicalX, logicalY, scrollDeltaX, scrollDeltaY,
                button, buttonsMask, modifiersMask, timestampNanos, scrollSource, scrollPhase,
                preciseScroll, momentumScroll, gestureScale, gestureRotationRadians,
                kind == HostPointerKind.PEN ? HostStylusTool.TIP : HostStylusTool.NONE,
                buttonsMask == 0 ? 0f : 1f, 0, 0, 0, 0, 0);
    }
    /// Replaces stylus measurements without changing motion.
    public HostPointerEvent withStylusAxes(HostStylusTool tool, float pressure, float tiltX, float tiltY, float twist) {
        return new HostPointerEvent(pointerId, kind, action, logicalX, logicalY, scrollDeltaX, scrollDeltaY,
                button, buttonsMask, modifiersMask, timestampNanos, scrollSource, scrollPhase,
                preciseScroll, momentumScroll, gestureScale, gestureRotationRadians,
                tool, pressure, tiltX, tiltY, twist, relativeDeltaX, relativeDeltaY);
    }
    /// Replaces relative motion in logical pixels.
    public HostPointerEvent withRelativeDelta(float dx, float dy) {
        return new HostPointerEvent(pointerId, kind, action, logicalX, logicalY, scrollDeltaX, scrollDeltaY,
                button, buttonsMask, modifiersMask, timestampNanos, scrollSource, scrollPhase,
                preciseScroll, momentumScroll, gestureScale, gestureRotationRadians,
                stylusTool, pressure, tiltXRadians, tiltYRadians, twistRadians, dx, dy);
    }
}
