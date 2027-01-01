package org.glavo.oruto.media.pipeline;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import org.glavo.oruto.media.MediaSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable request configuring transcoding, trimming, or audio extraction.
@NotNullByDefault
public record TranscodeRequest(
        MediaSource input,
        Path output,
        MediaPreset preset,
        @Nullable Duration startTime,
        @Nullable Duration duration,
        int maxWidth,
        int maxHeight,
        @Nullable Integer videoBitrateKbps,
        @Nullable Integer audioBitrateKbps,
        boolean stripAudio,
        boolean stripVideo,
        boolean overwrite
) {
    /// Validates paths, preset, trimming window, dimensions, and bitrate constraints.
    public TranscodeRequest {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(preset, "preset");
        if (startTime != null && startTime.isNegative()) {
            throw new IllegalArgumentException("startTime must be >= 0: " + startTime);
        }
        if (duration != null && (duration.isZero() || duration.isNegative())) {
            throw new IllegalArgumentException("duration must be > 0: " + duration);
        }
        if (maxWidth < 0 || maxHeight < 0) {
            throw new IllegalArgumentException("maxWidth and maxHeight must be >= 0");
        }
        if (videoBitrateKbps != null && videoBitrateKbps <= 0) {
            throw new IllegalArgumentException("videoBitrateKbps must be > 0");
        }
        if (audioBitrateKbps != null && audioBitrateKbps <= 0) {
            throw new IllegalArgumentException("audioBitrateKbps must be > 0");
        }
        if (stripAudio && stripVideo) {
            throw new IllegalArgumentException("Cannot strip both audio and video");
        }
    }

    /// Creates a basic transcode request with default preset parameters.
    public static TranscodeRequest of(MediaSource input, Path output, MediaPreset preset) {
        return new TranscodeRequest(input, output, preset, null, null, 0, 0, null, null, false, false, false);
    }

    /// Starts a builder configuring {@code input -> output}.
    public static Builder builder(MediaSource input, Path output, MediaPreset preset) {
        return new Builder(input, output, preset);
    }

    /// Mutable builder for {@link TranscodeRequest}.
    @NotNullByDefault
    public static final class Builder {
        private final MediaSource input;
        private final Path output;
        private final MediaPreset preset;
        private @Nullable Duration startTime;
        private @Nullable Duration duration;
        private int maxWidth;
        private int maxHeight;
        private @Nullable Integer videoBitrateKbps;
        private @Nullable Integer audioBitrateKbps;
        private boolean stripAudio;
        private boolean stripVideo;
        private boolean overwrite;

        private Builder(MediaSource input, Path output, MediaPreset preset) {
            this.input = Objects.requireNonNull(input, "input");
            this.output = Objects.requireNonNull(output, "output");
            this.preset = Objects.requireNonNull(preset, "preset");
        }

        /// Sets the trim start offset.
        public Builder startTime(@Nullable Duration value) {
            this.startTime = value;
            return this;
        }

        /// Sets the trim duration.
        public Builder duration(@Nullable Duration value) {
            this.duration = value;
            return this;
        }

        /// Sets optional aspect-preserving maximum video bounds (`0` keeps original).
        public Builder maxSize(int maxWidth, int maxHeight) {
            this.maxWidth = maxWidth;
            this.maxHeight = maxHeight;
            return this;
        }

        /// Sets target video bitrate in kbps.
        public Builder videoBitrateKbps(@Nullable Integer value) {
            this.videoBitrateKbps = value;
            return this;
        }

        /// Sets target audio bitrate in kbps.
        public Builder audioBitrateKbps(@Nullable Integer value) {
            this.audioBitrateKbps = value;
            return this;
        }

        /// Strips audio tracks from the output container.
        public Builder stripAudio(boolean value) {
            this.stripAudio = value;
            return this;
        }

        /// Strips video tracks from the output container.
        public Builder stripVideo(boolean value) {
            this.stripVideo = value;
            return this;
        }

        /// Allows overwriting an existing output file.
        public Builder overwrite(boolean value) {
            this.overwrite = value;
            return this;
        }

        /// Builds an immutable {@link TranscodeRequest}.
        public TranscodeRequest build() {
            return new TranscodeRequest(input, output, preset, startTime, duration, maxWidth, maxHeight,
                    videoBitrateKbps, audioBitrateKbps, stripAudio, stripVideo, overwrite);
        }
    }
}
