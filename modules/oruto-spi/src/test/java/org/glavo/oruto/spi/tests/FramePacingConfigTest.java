package org.glavo.oruto.spi.tests;

import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.FramePacingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Checks composition intervals across frame pacing modes.
@NotNullByDefault
final class FramePacingConfigTest {
    /// A cap overrides the host interval and never yields a zero-length tick.
    @Test
    void cappedIntervalUsesWholeNanoseconds() {
        var capped = new FramePacingConfig(FramePacingMode.CAPPED, 60, 2);
        assertEquals(16_666_666L, capped.compositionIntervalNanos(8_333_333L));
        var fastest = new FramePacingConfig(FramePacingMode.CAPPED, Integer.MAX_VALUE, 1);
        assertEquals(1L, fastest.compositionIntervalNanos(0L));
    }

    /// All other modes retain the host interval even when a rate is present.
    @Test
    void otherModesPreserveHostInterval() {
        for (var mode : FramePacingMode.values()) {
            if (mode == FramePacingMode.CAPPED) continue;
            var pacing = new FramePacingConfig(mode, 60, 1);
            assertEquals(8_333_333L, pacing.compositionIntervalNanos(8_333_333L));
        }
    }
}
