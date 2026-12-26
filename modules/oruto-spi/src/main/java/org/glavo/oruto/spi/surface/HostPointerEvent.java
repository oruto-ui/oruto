package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Surface-local pointer sample in logical units on the platform clock.
@SuppressWarnings("exports")
@NotNullByDefault
public record HostPointerEvent(int pointerId, HostPointerKind kind, HostPointerAction action,
                               float logicalX, float logicalY, float scrollDeltaX, float scrollDeltaY,
                               int button, int buttonsMask, int modifiersMask, long timestampNanos) {}
