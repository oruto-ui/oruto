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
) {
    /// Preserves existing 6-argument callers with no HID usage or layout-resolved characters.
    public HostKeyEvent(HostKeyAction action, int virtualKeyCode, int scanCode,
                        @Nullable String text, int modifiersMask, long timestampNanos) {
        this(action, virtualKeyCode, scanCode, text, modifiersMask, timestampNanos, 0, null, null, false);
    }
}
