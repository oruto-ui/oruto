package org.glavo.oruto.media.ffmpeg.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.media.ffmpeg.internal.WaveformAccumulator;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies O(bucketCount) peak accumulation for known-length and unknown-length f32le PCM streams.
@NotNullByDefault
final class WaveformAccumulatorTest {
    /// Captures exact min/max impulses and clamps out-of-range/non-finite samples.
    @Test
    void accumulatesKnownLengthImpulseAndSine() throws Exception {
        int samples = 100;
        var buf = ByteBuffer.allocate(samples * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < samples; i++) {
            float v = switch (i) {
                case 5 -> 2.5f;      // clamped to 1.0
                case 6 -> -2.0f;     // clamped to -1.0
                case 55 -> Float.NaN; // sanitized to 0.0
                case 85 -> 0.5f;
                default -> 0f;
            };
            buf.putFloat(v);
        }
        var acc = new WaveformAccumulator(10, 100, samples);
        acc.consumeStream(new ByteArrayInputStream(buf.array()), CancellationToken.none());
        var wave = acc.build(Duration.ofSeconds(1), 2);

        assertEquals(10, wave.bucketCount());
        assertEquals(2, wave.channels());
        assertEquals(-1f, wave.minPeaks()[0], 1e-6f);
        assertEquals(1f, wave.maxPeaks()[0], 1e-6f);
        assertEquals(0f, wave.minPeaks()[5], 1e-6f);
        assertEquals(0f, wave.maxPeaks()[5], 1e-6f);
        assertEquals(0.5f, wave.maxPeaks()[8], 1e-6f);
    }

    /// Coalesces buckets progressively when expected sample count is unknown.
    @Test
    void coalescesUnknownLengthStreamInBoundedMemory() {
        var acc = new WaveformAccumulator(8, 1000, -1L);
        for (int i = 0; i < 10_000; i++) {
            acc.acceptSample(i == 5_000 ? -0.9f : (float) Math.sin(i * 0.1) * 0.4f);
        }
        var wave = acc.build(Duration.ZERO, 1);
        assertEquals(8, wave.bucketCount());
        assertEquals(Duration.ofSeconds(10), wave.duration());
        float min = 1f;
        for (float v : wave.minPeaks()) min = Math.min(min, v);
        assertEquals(-0.9f, min, 1e-4f);
    }
}
