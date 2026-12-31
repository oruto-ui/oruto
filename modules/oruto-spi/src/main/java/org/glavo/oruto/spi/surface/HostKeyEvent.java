package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Platform key identity, normalized USB HID usage code, layout-dependent logical characters,
/// AltGr flag, and optional committed text on the platform clock.
@NotNullByDefault
public record HostKeyEvent(
        HostKeyAction action,
        int virtualKeyCode,
        int scanCode,
        @Nullable String text,
        int modifiersMask,
        long timestampNanos,
        int hidUsageCode,
        @Nullable String logicalCharacter,
        @Nullable String shiftedLogicalCharacter,
        boolean altGraph
) {}
