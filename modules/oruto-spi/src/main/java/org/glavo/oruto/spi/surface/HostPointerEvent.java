package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

import java.util.Objects;

/// Surface-local pointer sample in logical units on the platform clock.
@SuppressWarnings("exports")
@NotNullByDefault
public record HostPointerEvent(int pointerId, HostPointerKind kind, HostPointerAction action,
                               float logicalX, float logicalY, float scrollDeltaX, float scrollDeltaY,
                               int button, int buttonsMask, int modifiersMask, long timestampNanos,
                               HostScrollSource scrollSource, HostScrollPhase scrollPhase,
                               boolean preciseScroll, boolean momentumScroll,
                               float gestureScale, float gestureRotationRadians) {
    /// Requires finite gesture values and a positive incremental scale.
    public HostPointerEvent {
        Objects.requireNonNull(kind);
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
}
