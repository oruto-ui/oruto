package org.glavo.oruto.audio;

import org.jetbrains.annotations.NotNullByDefault;

/// Latency versus power-efficiency target used when negotiating hardware buffer sizes.
@NotNullByDefault
public enum AudioLatencyMode {
    /// Minimum buffer sizes (`64–128` frames at standard rates) for real-time instruments and monitoring.
    ULTRA_LOW(64),
    /// Low-latency buffer sizes (`128–256` frames at standard rates) for interactive synthesis and games.
    LOW_LATENCY(128),
    /// Balanced default (`~512` frames at 48 kHz) for UI cues, media, and general desktop apps.
    INTERACTIVE(512),
    /// Larger buffer sizes (`1024–2048` frames) minimizing CPU wakeups for background playback.
    POWER_SAVING(1024);

    /// Baseline power-of-two buffer frame count at 48 kHz.
    private final int framesAt48K;

    /// Initializes the baseline target frame count.
    AudioLatencyMode(int framesAt48K) {
        this.framesAt48K = framesAt48K;
    }

    /// Computes a power-of-two target buffer size scaled for `sampleRate` (minimum 64 frames).
    public int targetBufferFrames(int sampleRate) {
        if (sampleRate < AudioFormat.MIN_SAMPLE_RATE || sampleRate > AudioFormat.MAX_SAMPLE_RATE) {
            throw new IllegalArgumentException("sampleRate out of range: " + sampleRate);
        }
        double scaled = (double) framesAt48K * sampleRate / 48_000.0;
        int rounded = Math.max(64, (int) Math.round(scaled));
        // Round to nearest power of two while staying within [64, 4096].
        int lower = Integer.highestOneBit(rounded);
        int upper = lower == rounded ? lower : lower << 1;
        int best = (rounded - lower) < (upper - rounded) ? lower : upper;
        if (this == ULTRA_LOW) {
            return Math.min(128, Math.max(64, best));
        }
        if (this == LOW_LATENCY) {
            return Math.min(256, Math.max(128, best));
        }
        if (this == POWER_SAVING) {
            return Math.min(2048, Math.max(1024, best));
        }
        return Math.min(1024, Math.max(256, best));
    }
}
