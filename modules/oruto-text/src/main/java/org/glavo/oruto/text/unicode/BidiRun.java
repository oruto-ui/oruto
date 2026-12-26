package org.glavo.oruto.text.unicode;

import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;

/// A contiguous logical UTF-16 range with a single resolved embedding level.
@SuppressWarnings("exports")
@NotNullByDefault
public record BidiRun(int start, int end, byte level) {
    /// Requires a non-empty range and a UAX #9 resolved level.
    public BidiRun {
        if (start < 0 || end <= start || level < 0 || level > 126) {
            throw new IllegalArgumentException("Invalid directional run");
        }
    }

    /// Direction in which logical positions advance on screen.
    public TextDirection direction() {
        return (level & 1) == 0 ? TextDirection.LTR : TextDirection.RTL;
    }
}
