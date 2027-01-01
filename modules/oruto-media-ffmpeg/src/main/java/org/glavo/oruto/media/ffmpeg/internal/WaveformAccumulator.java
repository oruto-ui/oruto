package org.glavo.oruto.media.ffmpeg.internal;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Arrays;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.media.pipeline.AudioWaveform;
import org.jetbrains.annotations.NotNullByDefault;

/// Streaming `O(bucketCount)` min/max peak accumulator for mono little-endian 32-bit float (`f32le`) PCM streams.
@NotNullByDefault
public final class WaveformAccumulator {
    /// Requested number of output peak buckets.
    private final int bucketCount;
    /// Output sample rate used to derive duration when metadata is absent.
    private final int sampleRate;
    /// Known expected sample count, or `-1` when unknown (enables progressive bucket coalescing).
    private final long expectedSamples;
    /// Minimum peak observed per bucket.
    private final float[] mins;
    /// Maximum peak observed per bucket.
    private final float[] maxs;
    /// Whether at least one sample has populated bucket {@code i}.
    private final boolean[] populated;
    /// Total mono samples processed so far.
    private long totalSamples;
    /// Dynamic bucket width used only when {@link #expectedSamples} is unknown.
    private long dynamicSamplesPerBucket = 1L;
    /// Current dynamic bucket index when {@link #expectedSamples} is unknown.
    private int dynamicBucket;
    /// Samples recorded in {@link #dynamicBucket}.
    private long dynamicInBucket;

    /// Creates an accumulator targeting {@code bucketCount} buckets.
    public WaveformAccumulator(int bucketCount, int sampleRate, long expectedSamples) {
        if (bucketCount < 1) throw new IllegalArgumentException("bucketCount must be >= 1");
        if (sampleRate < 1) throw new IllegalArgumentException("sampleRate must be >= 1");
        this.bucketCount = bucketCount;
        this.sampleRate = sampleRate;
        this.expectedSamples = expectedSamples > 0L ? expectedSamples : -1L;
        this.mins = new float[bucketCount];
        this.maxs = new float[bucketCount];
        this.populated = new boolean[bucketCount];
    }

    /// Consumes a complete little-endian 32-bit float PCM stream while checking {@code token}.
    public void consumeStream(InputStream in, CancellationToken token) throws IOException {
        byte[] buf = new byte[16 * 1024];
        int carry = 0;
        while (true) {
            token.throwIfCancelled();
            int read = in.read(buf, carry, buf.length - carry);
            if (read < 0) break;
            int total = carry + read;
            int usable = total & ~3;
            for (int i = 0; i < usable; i += 4) {
                int bits = (buf[i] & 0xFF)
                        | ((buf[i + 1] & 0xFF) << 8)
                        | ((buf[i + 2] & 0xFF) << 16)
                        | ((buf[i + 3] & 0xFF) << 24);
                acceptSample(Float.intBitsToFloat(bits));
            }
            carry = total - usable;
            if (carry > 0) {
                System.arraycopy(buf, usable, buf, 0, carry);
            }
        }
    }

    /// Feeds one normalized mono PCM sample in `O(1)` amortized time and `O(bucketCount)` memory.
    public void acceptSample(float raw) {
        float sample = Float.isFinite(raw) ? Math.clamp(raw, -1f, 1f) : 0f;
        if (expectedSamples > 0L) {
            int bucket = (int) Math.min(bucketCount - 1L, (totalSamples * bucketCount) / expectedSamples);
            record(bucket, sample);
            totalSamples++;
            return;
        }
        if (dynamicBucket >= bucketCount) {
            coalesce();
        }
        record(dynamicBucket, sample);
        totalSamples++;
        dynamicInBucket++;
        if (dynamicInBucket >= dynamicSamplesPerBucket) {
            dynamicInBucket = 0L;
            dynamicBucket++;
        }
    }

    /// Builds the final normalized {@link AudioWaveform}.
    public AudioWaveform build(Duration knownDuration, int channels) {
        float[] outMin = new float[bucketCount];
        float[] outMax = new float[bucketCount];
        if (expectedSamples <= 0L && totalSamples > 0L && dynamicBucket + (dynamicInBucket > 0 ? 1 : 0) < bucketCount) {
            // Stretch fewer-than-bucketCount dynamic buckets cleanly across the full output envelope.
            int filled = Math.max(1, Math.min(bucketCount, dynamicBucket + (dynamicInBucket > 0 ? 1 : 0)));
            for (int i = 0; i < bucketCount; i++) {
                int src = (int) (((long) i * filled) / bucketCount);
                outMin[i] = populated[src] ? mins[src] : 0f;
                outMax[i] = populated[src] ? maxs[src] : 0f;
            }
        } else {
            for (int i = 0; i < bucketCount; i++) {
                outMin[i] = populated[i] ? mins[i] : 0f;
                outMax[i] = populated[i] ? maxs[i] : 0f;
            }
        }
        Duration effectiveDuration = !knownDuration.isZero() ? knownDuration
                : totalSamples == 0L ? Duration.ZERO
                : Duration.ofNanos((totalSamples * 1_000_000_000L) / sampleRate);
        return new AudioWaveform(effectiveDuration, Math.max(1, channels), bucketCount, outMin, outMax);
    }

    /// Updates min/max peak bounds for {@code bucket}.
    private void record(int bucket, float sample) {
        if (!populated[bucket]) {
            populated[bucket] = true;
            mins[bucket] = sample;
            maxs[bucket] = sample;
        } else {
            if (sample < mins[bucket]) mins[bucket] = sample;
            if (sample > maxs[bucket]) maxs[bucket] = sample;
        }
    }

    /// Halves resolution in-place when streaming unknown-length audio to preserve `O(bucketCount)` memory.
    private void coalesce() {
        int pairs = (bucketCount + 1) / 2;
        for (int dst = 0; dst < pairs; dst++) {
            int left = dst * 2;
            int right = left + 1;
            if (right < bucketCount && populated[right]) {
                if (populated[left]) {
                    mins[dst] = Math.min(mins[left], mins[right]);
                    maxs[dst] = Math.max(maxs[left], maxs[right]);
                } else {
                    mins[dst] = mins[right];
                    maxs[dst] = maxs[right];
                }
                populated[dst] = true;
            } else if (populated[left]) {
                mins[dst] = mins[left];
                maxs[dst] = maxs[left];
                populated[dst] = true;
            } else {
                populated[dst] = false;
                mins[dst] = 0f;
                maxs[dst] = 0f;
            }
        }
        Arrays.fill(mins, pairs, bucketCount, 0f);
        Arrays.fill(maxs, pairs, bucketCount, 0f);
        Arrays.fill(populated, pairs, bucketCount, false);
        dynamicSamplesPerBucket *= 2L;
        dynamicBucket = pairs;
        dynamicInBucket = 0L;
    }
}
