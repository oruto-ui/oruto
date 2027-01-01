package org.glavo.oruto.audio;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Interleaved PCM stream format descriptor.
///
/// @param sampleRate samples per second per channel in `[8_000, 192_000]`
/// @param channels interleaved channel count in `[1, 8]`
/// @param sampleFormat sample encoding used for each channel value
@NotNullByDefault
public record AudioFormat(int sampleRate, int channels, AudioSampleFormat sampleFormat) {
    /// Minimum supported sample rate in hertz.
    public static final int MIN_SAMPLE_RATE = 8_000;
    /// Maximum supported sample rate in hertz.
    public static final int MAX_SAMPLE_RATE = 192_000;
    /// Minimum supported interleaved channel count.
    public static final int MIN_CHANNELS = 1;
    /// Maximum supported interleaved channel count.
    public static final int MAX_CHANNELS = 8;

    /// Standard 48 kHz stereo 32-bit float preset.
    public static final AudioFormat STEREO_48K_FLOAT = new AudioFormat(48_000, 2, AudioSampleFormat.FLOAT32);
    /// Standard 44.1 kHz stereo 32-bit float preset.
    public static final AudioFormat STEREO_44K1_FLOAT = new AudioFormat(44_100, 2, AudioSampleFormat.FLOAT32);
    /// Standard 48 kHz stereo 16-bit integer preset.
    public static final AudioFormat STEREO_48K_INT16 = new AudioFormat(48_000, 2, AudioSampleFormat.INT16);

    /// Validates sample rate, channel count, and encoding.
    public AudioFormat {
        if (sampleRate < MIN_SAMPLE_RATE || sampleRate > MAX_SAMPLE_RATE) {
            throw new IllegalArgumentException("sampleRate out of range [" + MIN_SAMPLE_RATE + ", " + MAX_SAMPLE_RATE + "]: " + sampleRate);
        }
        if (channels < MIN_CHANNELS || channels > MAX_CHANNELS) {
            throw new IllegalArgumentException("channels out of range [" + MIN_CHANNELS + ", " + MAX_CHANNELS + "]: " + channels);
        }
        Objects.requireNonNull(sampleFormat, "sampleFormat");
    }

    /// Returns the byte stride of one multi-channel frame.
    public int bytesPerFrame() {
        return channels * sampleFormat.bytesPerSample();
    }

    /// Returns the byte length required to store `frameCount` frames.
    public long bytesForFrames(int frameCount) {
        if (frameCount < 0) {
            throw new IllegalArgumentException("frameCount must be non-negative: " + frameCount);
        }
        return (long) frameCount * bytesPerFrame();
    }
}
