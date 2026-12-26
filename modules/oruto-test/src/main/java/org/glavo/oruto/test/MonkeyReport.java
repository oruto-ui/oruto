package org.glavo.oruto.test;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Completed actions and the last 25 replay diagnostics. Keys include typed characters.
@SuppressWarnings("exports")
@NotNullByDefault
public record MonkeyReport(long seed, int stepsExecuted, int clicks, int drags, int scrolls,
                           int keys, int navigations, int framesRendered,
                           @Unmodifiable List<String> recentTranscript) {
    /// Freezes the diagnostic tail.
    public MonkeyReport { recentTranscript = List.copyOf(recentTranscript); }
}
