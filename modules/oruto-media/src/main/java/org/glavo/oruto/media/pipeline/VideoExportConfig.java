package org.glavo.oruto.media.pipeline;

import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable configuration for a streaming {@link VideoExportSession}.
@NotNullByDefault
public record VideoExportConfig(
        Path output,
        int width,
        int height,
        double frameRate,
        MediaPreset preset,
        boolean hasAudio,
        int audioSampleRate,
        int audioChannels,
        boolean overwrite
) {
    /// Validates video geometry, frame rate, preset compatibility, and audio format parameters.
    public VideoExportConfig {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(preset, "preset");
        if (preset.isAudioOnly()) {
            throw new IllegalArgumentException("Video export requires a video preset, got " + preset);
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("width and height must be > 0");
        }
        if (!Double.isFinite(frameRate) || frameRate <= 0d) {
            throw new IllegalArgumentException("frameRate must be finite and > 0: " + frameRate);
        }
        if (hasAudio && (audioSampleRate <= 0 || audioChannels <= 0)) {
            throw new IllegalArgumentException("audioSampleRate and audioChannels must be > 0 when hasAudio is true");
        }
    }

    /// Creates a video-only export configuration.
    public static VideoExportConfig of(Path output, int width, int height, double frameRate, MediaPreset preset) {
        return new VideoExportConfig(output, width, height, frameRate, preset, false, 48000, 2, false);
    }

    /// Starts a builder targeting {@code output}.
    public static Builder builder(Path output, int width, int height, double frameRate, MediaPreset preset) {
        return new Builder(output, width, height, frameRate, preset);
    }

    /// Mutable builder for {@link VideoExportConfig}.
    @NotNullByDefault
    public static final class Builder {
        private final Path output;
        private final int width;
        private final int height;
        private final double frameRate;
        private final MediaPreset preset;
        private boolean hasAudio;
        private int audioSampleRate = 48000;
        private int audioChannels = 2;
        private boolean overwrite;

        private Builder(Path output, int width, int height, double frameRate, MediaPreset preset) {
            this.output = Objects.requireNonNull(output, "output");
            this.width = width;
            this.height = height;
            this.frameRate = frameRate;
            this.preset = Objects.requireNonNull(preset, "preset");
        }

        /// Enables PCM audio multiplexing with the specified sample rate and channel count.
        public Builder audio(int sampleRate, int channels) {
            this.hasAudio = true;
            this.audioSampleRate = sampleRate;
            this.audioChannels = channels;
            return this;
        }

        /// Allows overwriting an existing output file.
        public Builder overwrite(boolean value) {
            this.overwrite = value;
            return this;
        }

        /// Builds an immutable {@link VideoExportConfig}.
        public VideoExportConfig build() {
            return new VideoExportConfig(output, width, height, frameRate, preset,
                    hasAudio, audioSampleRate, audioChannels, overwrite);
        }
    }
}
