package org.glavo.oruto.audio;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable in-memory decoded PCM clip normalized to interleaved 32-bit floating-point samples.
@NotNullByDefault
public final class AudioClip {
    /// Immutable normalized interleaved sample data.
    private final float[] samples;
    /// Source sample rate in hertz.
    private final int sampleRate;
    /// Source interleaved channel count.
    private final int channels;
    /// Total frame count (`samples.length / channels`).
    private final int frameCount;

    /// Wraps an already-validated and owned sample array.
    AudioClip(float[] samples, int sampleRate, int channels, int frameCount) {
        this.samples = samples;
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.frameCount = frameCount;
    }

    /// Creates an immutable clip by defensively copying interleaved float PCM samples.
    public static AudioClip fromFloatPCM(float[] interleaved, int sampleRate, int channels) {
        Objects.requireNonNull(interleaved, "interleaved");
        validateFormat(sampleRate, channels, interleaved.length);
        float[] copy = interleaved.clone();
        for (int i = 0; i < copy.length; i++) {
            if (!Float.isFinite(copy[i])) {
                copy[i] = 0f;
            }
        }
        return new AudioClip(copy, sampleRate, channels, copy.length / channels);
    }

    /// Creates an immutable clip from interleaved signed 16-bit PCM samples.
    public static AudioClip fromInt16PCM(short[] interleaved, int sampleRate, int channels) {
        Objects.requireNonNull(interleaved, "interleaved");
        validateFormat(sampleRate, channels, interleaved.length);
        float[] normalized = new float[interleaved.length];
        for (int i = 0; i < interleaved.length; i++) {
            normalized[i] = interleaved[i] / 32_768f;
        }
        return new AudioClip(normalized, sampleRate, channels, normalized.length / channels);
    }

    /// Decodes a WAV byte payload using the built-in pure-Java decoder.
    public static AudioClip fromWAV(byte[] wavBytes) throws IOException {
        Objects.requireNonNull(wavBytes, "wavBytes");
        return WAVDecoder.decode(wavBytes);
    }

    /// Reads and decodes a WAV file from disk using the built-in pure-Java decoder.
    public static AudioClip fromWAV(Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        return WAVDecoder.decode(Files.readAllBytes(path));
    }

    /// Validates sample rate, channel count, and frame alignment.
    private static void validateFormat(int sampleRate, int channels, int sampleCount) {
        if (sampleRate < AudioFormat.MIN_SAMPLE_RATE || sampleRate > AudioFormat.MAX_SAMPLE_RATE) {
            throw new IllegalArgumentException("sampleRate out of range: " + sampleRate);
        }
        if (channels < AudioFormat.MIN_CHANNELS || channels > AudioFormat.MAX_CHANNELS) {
            throw new IllegalArgumentException("channels out of range: " + channels);
        }
        if (sampleCount % channels != 0) {
            throw new IllegalArgumentException("sampleCount (" + sampleCount + ") is not divisible by channels (" + channels + ")");
        }
    }

    /// Returns the source sample rate in hertz.
    public int sampleRate() {
        return sampleRate;
    }

    /// Returns the interleaved channel count.
    public int channels() {
        return channels;
    }

    /// Returns the total frame count.
    public int frameCount() {
        return frameCount;
    }

    /// Returns the clip duration derived from [#frameCount()] and [#sampleRate()].
    public Duration duration() {
        long nanos = Math.round((double) frameCount * 1_000_000_000.0 / sampleRate);
        return Duration.ofNanos(nanos);
    }

    /// Returns a defensive copy of the normalized interleaved float samples.
    public float[] toFloatPCM() {
        return samples.clone();
    }

    /// Internal zero-copy read-only backing array used by [AudioMixer].
    float[] samplesUnsafe() {
        return samples;
    }
}
