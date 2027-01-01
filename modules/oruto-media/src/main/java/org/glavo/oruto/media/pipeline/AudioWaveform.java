package org.glavo.oruto.media.pipeline;

import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Normalized audio waveform peak envelope clamped into `[-1f, 1f]`.
@NotNullByDefault
public record AudioWaveform(
        Duration duration,
        int channels,
        int bucketCount,
        float @Unmodifiable [] minPeaks,
        float @Unmodifiable [] maxPeaks
) {
    /// Copies and clamps peak arrays to guarantee immutability and normalized bounds.
    public AudioWaveform {
        Objects.requireNonNull(duration, "duration");
        if (channels < 1) throw new IllegalArgumentException("channels must be >= 1: " + channels);
        if (bucketCount < 1) throw new IllegalArgumentException("bucketCount must be >= 1: " + bucketCount);
        if (minPeaks.length != bucketCount || maxPeaks.length != bucketCount) {
            throw new IllegalArgumentException("Peak array lengths must match bucketCount " + bucketCount);
        }
        minPeaks = clampCopy(minPeaks);
        maxPeaks = clampCopy(maxPeaks);
    }

    /// Returns a defensive copy of minimum bucket peaks.
    @Override
    public float @Unmodifiable [] minPeaks() {
        return minPeaks.clone();
    }

    /// Returns a defensive copy of maximum bucket peaks.
    @Override
    public float @Unmodifiable [] maxPeaks() {
        return maxPeaks.clone();
    }

    /// Clamps finite samples into `[-1f, 1f]` and maps non-finite values to `0f`.
    private static float[] clampCopy(float[] source) {
        float[] copy = new float[source.length];
        for (int i = 0; i < source.length; i++) {
            float v = source[i];
            copy[i] = Float.isFinite(v) ? Math.clamp(v, -1f, 1f) : 0f;
        }
        return copy;
    }

    /// Compares peak array contents by value rather than reference identity.
    @Override
    public boolean equals(Object obj) {
        return obj instanceof AudioWaveform other
                && channels == other.channels
                && bucketCount == other.bucketCount
                && duration.equals(other.duration)
                && Arrays.equals(minPeaks, other.minPeaks)
                && Arrays.equals(maxPeaks, other.maxPeaks);
    }

    /// Computes a value-based hash code including peak arrays.
    @Override
    public int hashCode() {
        int h = Objects.hash(duration, channels, bucketCount);
        h = 31 * h + Arrays.hashCode(minPeaks);
        h = 31 * h + Arrays.hashCode(maxPeaks);
        return h;
    }
}
