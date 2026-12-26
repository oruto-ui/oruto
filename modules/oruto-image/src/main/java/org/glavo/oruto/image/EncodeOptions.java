package org.glavo.oruto.image;

import org.glavo.oruto.base.CancellationToken;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable encoding hints.
@SuppressWarnings("exports")
@NotNullByDefault
public final class EncodeOptions {
    /// Shared default configuration.
    private static final EncodeOptions DEFAULTS = builder().build();

    /// Quality hint from 0 to 100.
    private final int quality;
    /// Compression effort from 0 to 9.
    private final int compressionLevel;
    /// Whether to request lossless output.
    private final boolean lossless;
    /// Whether to retain available metadata.
    private final boolean preserveMetadata;
    /// Cooperative cancellation signal.
    private final CancellationToken cancellationToken;

    /// Validates and snapshots a builder.
    private EncodeOptions(Builder builder) {
        quality = builder.quality;
        compressionLevel = builder.compressionLevel;
        lossless = builder.lossless;
        preserveMetadata = builder.preserveMetadata;
        cancellationToken = builder.cancellationToken;
        if (quality < 0 || quality > 100 || compressionLevel < 0 || compressionLevel > 9) {
            throw new IllegalArgumentException("Invalid quality or compression level");
        }
    }

    /// Returns the shared defaults.
    public static EncodeOptions defaults() {
        return DEFAULTS;
    }

    /// Starts with default options.
    public static Builder builder() {
        return new Builder();
    }

    /// Quality hint from 0 to 100.
    public int quality() {
        return quality;
    }

    /// Compression effort from 0 to 9.
    public int compressionLevel() {
        return compressionLevel;
    }

    /// Whether to request lossless output.
    public boolean lossless() {
        return lossless;
    }

    /// Whether to retain available metadata.
    public boolean preserveMetadata() {
        return preserveMetadata;
    }

    /// Cooperative cancellation signal.
    public CancellationToken cancellationToken() {
        return cancellationToken;
    }

    /// Mutable settings for one or more snapshots.
    @NotNullByDefault
    public static final class Builder {
        /// Quality hint from 0 to 100.
        private int quality = 90;
        /// Compression effort from 0 to 9.
        private int compressionLevel = 6;
        /// Whether to request lossless output.
        private boolean lossless = true;
        /// Whether to retain available metadata.
        private boolean preserveMetadata = true;
        /// Cooperative cancellation signal.
        private CancellationToken cancellationToken = CancellationToken.none();

        /// Starts with defaults.
        public Builder() {
        }

        /// Quality hint from 0 to 100.
        public Builder quality(int value) {
            quality = value;
            return this;
        }

        /// Compression effort from 0 to 9.
        public Builder compressionLevel(int value) {
            compressionLevel = value;
            return this;
        }

        /// Whether to request lossless output.
        public Builder lossless(boolean value) {
            lossless = value;
            return this;
        }

        /// Whether to retain available metadata.
        public Builder preserveMetadata(boolean value) {
            preserveMetadata = value;
            return this;
        }

        /// Cooperative cancellation signal.
        public Builder cancellationToken(CancellationToken value) {
            cancellationToken = Objects.requireNonNull(value);
            return this;
        }

        /// Returns a validated snapshot.
        public EncodeOptions build() {
            return new EncodeOptions(this);
        }
    }
}
