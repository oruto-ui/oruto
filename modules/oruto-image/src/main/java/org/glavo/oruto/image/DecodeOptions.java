package org.glavo.oruto.image;

import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.base.geometry.IntRect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable decoding policy and resource limits.
@NotNullByDefault
public final class DecodeOptions {
    /// Shared default configuration.
    private static final DecodeOptions DEFAULTS = builder().build();

    /// Target width hint in pixels, zero if unspecified.
    private final int targetWidth;
    /// Target height hint in pixels, zero if unspecified.
    private final int targetHeight;
    /// Sizing policy for decoder subsampling.
    private final DownscaleMode downscaleMode;
    /// Crop in stored image coordinates.
    private final @Nullable IntRect sourceRegion;
    /// Requested output layout.
    private final @Nullable PixelFormat preferredPixelFormat;
    /// Requested output alpha representation.
    private final @Nullable AlphaMode preferredAlphaMode;
    /// Whether to orient decoded pixels for display.
    private final boolean applyOrientation;
    /// Maximum encoded width or height.
    private final int maxDimension;
    /// Byte limit for full pixels and allocated output.
    private final long maxPixelBytes;
    /// Maximum number of frames or entries allowed during decoding.
    private final int maxFrameCount;
    /// Maximum encoded input size in bytes.
    private final long maxEncodedBytes;
    /// Destination buffer factory.
    private final PixelBufferAllocator allocator;
    /// Cooperative cancellation signal.
    private final CancellationToken cancellationToken;

    /// Validates and snapshots a builder.
    private DecodeOptions(Builder builder) {
        targetWidth = builder.targetWidth;
        targetHeight = builder.targetHeight;
        downscaleMode = builder.downscaleMode;
        sourceRegion = builder.sourceRegion;
        preferredPixelFormat = builder.preferredPixelFormat;
        preferredAlphaMode = builder.preferredAlphaMode;
        applyOrientation = builder.applyOrientation;
        maxDimension = builder.maxDimension;
        maxPixelBytes = builder.maxPixelBytes;
        maxFrameCount = builder.maxFrameCount;
        maxEncodedBytes = builder.maxEncodedBytes;
        allocator = builder.allocator;
        cancellationToken = builder.cancellationToken;
        if (targetWidth < 0 || targetHeight < 0 || maxDimension <= 0 || maxPixelBytes <= 0
                || maxFrameCount <= 0 || maxEncodedBytes <= 0) {
            throw new IllegalArgumentException("Invalid dimensions, frame count, or byte limit");
        }
    }

    /// Returns the shared defaults.
    public static DecodeOptions defaults() {
        return DEFAULTS;
    }

    /// Starts with default options.
    public static Builder builder() {
        return new Builder();
    }

    /// Target width hint in pixels, zero if unspecified.
    public int targetWidth() {
        return targetWidth;
    }

    /// Target height hint in pixels, zero if unspecified.
    public int targetHeight() {
        return targetHeight;
    }

    /// Sizing policy for decoder subsampling.
    public DownscaleMode downscaleMode() {
        return downscaleMode;
    }

    /// Crop in stored image coordinates.
    public @Nullable IntRect sourceRegion() {
        return sourceRegion;
    }

    /// Requested output layout.
    public @Nullable PixelFormat preferredPixelFormat() {
        return preferredPixelFormat;
    }

    /// Requested output alpha representation.
    public @Nullable AlphaMode preferredAlphaMode() {
        return preferredAlphaMode;
    }

    /// Whether to orient decoded pixels for display.
    public boolean applyOrientation() {
        return applyOrientation;
    }

    /// Maximum encoded width or height.
    public int maxDimension() {
        return maxDimension;
    }

    /// Byte limit for full pixels and allocated output.
    public long maxPixelBytes() {
        return maxPixelBytes;
    }

    /// Maximum number of frames or entries allowed during decoding.
    public int maxFrameCount() {
        return maxFrameCount;
    }

    /// Maximum encoded input size in bytes.
    public long maxEncodedBytes() {
        return maxEncodedBytes;
    }

    /// Destination buffer factory.
    public PixelBufferAllocator allocator() {
        return allocator;
    }

    /// Cooperative cancellation signal.
    public CancellationToken cancellationToken() {
        return cancellationToken;
    }

    /// Mutable settings for one or more snapshots.
    @NotNullByDefault
    public static final class Builder {
        /// Target width hint in pixels, zero if unspecified.
        private int targetWidth = 0;
        /// Target height hint in pixels, zero if unspecified.
        private int targetHeight = 0;
        /// Sizing policy for decoder subsampling.
        private DownscaleMode downscaleMode = DownscaleMode.NONE;
        /// Crop in stored image coordinates.
        private @Nullable IntRect sourceRegion = null;
        /// Requested output layout.
        private @Nullable PixelFormat preferredPixelFormat = null;
        /// Requested output alpha representation.
        private @Nullable AlphaMode preferredAlphaMode = null;
        /// Whether to orient decoded pixels for display.
        private boolean applyOrientation = true;
        /// Maximum encoded width or height.
        private int maxDimension = 16_384;
        /// Byte limit for full pixels and allocated output.
        private long maxPixelBytes = 256L * 1024 * 1024;
        /// Maximum number of frames or entries allowed during decoding.
        private int maxFrameCount = 10_000;
        /// Maximum encoded input size in bytes.
        private long maxEncodedBytes = 64L * 1024 * 1024;
        /// Destination buffer factory.
        private PixelBufferAllocator allocator = PixelBufferAllocator.heap();
        /// Cooperative cancellation signal.
        private CancellationToken cancellationToken = CancellationToken.none();

        /// Starts with defaults.
        public Builder() {
        }

        /// Target width hint in pixels, zero if unspecified.
        public Builder targetWidth(int value) {
            targetWidth = value;
            return this;
        }

        /// Target height hint in pixels, zero if unspecified.
        public Builder targetHeight(int value) {
            targetHeight = value;
            return this;
        }

        /// Sizing policy for decoder subsampling.
        public Builder downscaleMode(DownscaleMode value) {
            downscaleMode = Objects.requireNonNull(value);
            return this;
        }

        /// Crop in stored image coordinates.
        public Builder sourceRegion(@Nullable IntRect value) {
            sourceRegion = value;
            return this;
        }

        /// Requested output layout.
        public Builder preferredPixelFormat(@Nullable PixelFormat value) {
            preferredPixelFormat = value;
            return this;
        }

        /// Requested output alpha representation.
        public Builder preferredAlphaMode(@Nullable AlphaMode value) {
            preferredAlphaMode = value;
            return this;
        }

        /// Whether to orient decoded pixels for display.
        public Builder applyOrientation(boolean value) {
            applyOrientation = value;
            return this;
        }

        /// Maximum encoded width or height.
        public Builder maxDimension(int value) {
            maxDimension = value;
            return this;
        }

        /// Byte limit for full pixels and allocated output.
        public Builder maxPixelBytes(long value) {
            maxPixelBytes = value;
            return this;
        }

        /// Maximum number of frames or entries allowed during decoding.
        public Builder maxFrameCount(int value) {
            maxFrameCount = value;
            return this;
        }

        /// Maximum encoded input size in bytes.
        public Builder maxEncodedBytes(long value) {
            maxEncodedBytes = value;
            return this;
        }

        /// Destination buffer factory.
        public Builder allocator(PixelBufferAllocator value) {
            allocator = Objects.requireNonNull(value);
            return this;
        }

        /// Cooperative cancellation signal.
        public Builder cancellationToken(CancellationToken value) {
            cancellationToken = Objects.requireNonNull(value);
            return this;
        }

        /// Returns a validated snapshot.
        public DecodeOptions build() {
            return new DecodeOptions(this);
        }
    }
}
