package org.glavo.oruto.media.pipeline;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.media.MediaSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Request describing one or more decoded video frames to extract from a {@link MediaSource}.
@NotNullByDefault
public record FrameExtractRequest(
        MediaSource source,
        @Unmodifiable List<Duration> timestamps,
        int maxWidth,
        int maxHeight,
        boolean exactSeek
) {
    /// Validates source, non-empty non-negative timestamps, and bounding dimensions.
    public FrameExtractRequest {
        Objects.requireNonNull(source, "source");
        timestamps = List.copyOf(timestamps);
        if (timestamps.isEmpty()) throw new IllegalArgumentException("timestamps must not be empty");
        for (var ts : timestamps) {
            if (ts.isNegative()) throw new IllegalArgumentException("timestamp must be >= 0: " + ts);
        }
        if (maxWidth < 0 || maxHeight < 0) {
            throw new IllegalArgumentException("maxWidth and maxHeight must be >= 0");
        }
    }

    /// Creates a fast-seek single-frame request at original video resolution.
    public static FrameExtractRequest of(MediaSource source, Duration timestamp) {
        return new FrameExtractRequest(source, List.of(timestamp), 0, 0, false);
    }

    /// Starts a builder targeting {@code source}.
    public static Builder builder(MediaSource source) {
        return new Builder(source);
    }

    /// Mutable builder for {@link FrameExtractRequest}.
    @NotNullByDefault
    public static final class Builder {
        /// Target media source.
        private final MediaSource source;
        /// Requested timestamps in extraction order.
        private List<Duration> timestamps = List.of();
        /// Optional maximum output width (`0` preserves original).
        private int maxWidth;
        /// Optional maximum output height (`0` preserves original).
        private int maxHeight;
        /// Whether to decode accurately past the preceding keyframe.
        private boolean exactSeek;

        private Builder(MediaSource source) {
            this.source = Objects.requireNonNull(source, "source");
        }

        /// Sets the requested timestamps in extraction order.
        public Builder timestamps(Duration... values) {
            timestamps = List.of(values);
            return this;
        }

        /// Sets the requested timestamps from a list.
        public Builder timestamps(List<Duration> values) {
            timestamps = List.copyOf(values);
            return this;
        }

        /// Sets optional aspect-preserving fit bounds (`0` leaves that axis unconstrained).
        public Builder maxSize(int maxWidth, int maxHeight) {
            this.maxWidth = maxWidth;
            this.maxHeight = maxHeight;
            return this;
        }

        /// Configures keyframe-fast seeking (`false`) vs frame-accurate decoding (`true`).
        public Builder exactSeek(boolean value) {
            this.exactSeek = value;
            return this;
        }

        /// Builds an immutable {@link FrameExtractRequest}.
        public FrameExtractRequest build() {
            return new FrameExtractRequest(source, timestamps, maxWidth, maxHeight, exactSeek);
        }
    }
}
