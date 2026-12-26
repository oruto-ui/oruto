package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Platform key identity and optional committed text on the platform clock.
@SuppressWarnings("exports")
@NotNullByDefault
public record HostKeyEvent(HostKeyAction action, int virtualKeyCode, int scanCode,
                           @Nullable String text, int modifiersMask, long timestampNanos) {}
