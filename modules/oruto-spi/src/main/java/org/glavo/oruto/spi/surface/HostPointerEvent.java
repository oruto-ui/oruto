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
                               boolean preciseScroll, boolean momentumScroll) {
    /// Requires an explicit kind, action, source and phase.
    public HostPointerEvent {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(action);
        Objects.requireNonNull(scrollSource);
        Objects.requireNonNull(scrollPhase);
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
