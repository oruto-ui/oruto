package org.glavo.oruto.media.ffmpeg.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import org.glavo.oruto.media.ffmpeg.internal.FFmpegProgressParser;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies FFmpeg `-progress pipe:1` parsing including N/A values and fraction clamping.
@NotNullByDefault
final class FFmpegProgressParserTest {
    /// Emits clamped progress snapshots on continue and end markers.
    @Test
    void parsesKnownDurationProgressBlocks() {
        var parser = new FFmpegProgressParser(Duration.ofSeconds(10));
        assertNull(parser.acceptLine("out_time_us=5000000"));
        assertNull(parser.acceptLine("total_size=123456"));
        assertNull(parser.acceptLine("speed=2.5x"));
        var mid = parser.acceptLine("progress=continue");
        assertNotNull(mid);
        assertEquals(Duration.ofSeconds(5), mid.encodedTime());
        assertEquals(0.5d, mid.fraction(), 1e-6);
        assertEquals(2.5d, mid.speedMultiplier(), 1e-6);
        assertEquals(123_456L, mid.outputBytes());

        assertNull(parser.acceptLine("out_time_us=15000000"));
        var clamped = parser.acceptLine("progress=continue");
        assertNotNull(clamped);
        assertEquals(1.0d, clamped.fraction(), 1e-6);

        assertNull(parser.acceptLine("speed=N/A"));
        assertNull(parser.acceptLine("total_size=N/A"));
        var end = parser.acceptLine("progress=end");
        assertNotNull(end);
        assertEquals(1.0d, end.fraction(), 1e-6);
        assertEquals(2.5d, end.speedMultiplier(), 1e-6);
        assertEquals(123_456L, end.outputBytes());
    }

    /// Emits NaN fraction while in progress when total duration is unknown.
    @Test
    void handlesIndeterminateDuration() {
        var parser = new FFmpegProgressParser(null);
        assertNull(parser.acceptLine("out_time_us=1000000"));
        var mid = parser.acceptLine("progress=continue");
        assertNotNull(mid);
        assertTrue(Double.isNaN(mid.fraction()));
        var end = parser.acceptLine("progress=end");
        assertNotNull(end);
        assertEquals(1.0d, end.fraction(), 1e-6);
    }
}
