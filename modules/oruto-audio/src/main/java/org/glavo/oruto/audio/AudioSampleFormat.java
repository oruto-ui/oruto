package org.glavo.oruto.audio;

import org.jetbrains.annotations.NotNullByDefault;

/// Interleaved PCM sample encodings supported by [AudioFormat] and output sessions.
@NotNullByDefault
public enum AudioSampleFormat {
    /// 32-bit IEEE 754 floating-point samples in `[-1.0, 1.0]`, little-endian.
    FLOAT32(4, true),
    /// Signed 16-bit integer samples, little-endian.
    INT16(2, false),
    /// Packed signed 24-bit integer samples, little-endian.
    INT24_PACKED(3, false),
    /// Signed 32-bit integer samples, little-endian.
    INT32(4, false);

    /// Byte width of one channel sample.
    private final int bytesPerSample;
    /// Whether samples use IEEE floating-point representation.
    private final boolean floatingPoint;

    /// Initializes sample encoding metadata.
    AudioSampleFormat(int bytesPerSample, boolean floatingPoint) {
        this.bytesPerSample = bytesPerSample;
        this.floatingPoint = floatingPoint;
    }

    /// Returns the number of bytes occupied by one single-channel sample.
    public int bytesPerSample() {
        return bytesPerSample;
    }

    /// Returns `true` for IEEE floating-point encodings.
    public boolean isFloatingPoint() {
        return floatingPoint;
    }
}
