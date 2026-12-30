package org.glavo.oruto.image.qoi;

import org.glavo.oruto.image.qoi.internal.*;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.glavo.oruto.image.spi.ImageDecoder;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Single-frame QOI decoder supporting cropped RGBA and BGRA output.
@NotNullByDefault
public final class QOIImageDecoder implements ImageDecoder {
    /// Creates a stateless QOI decoder.
    public QOIImageDecoder() {}

    /// Identifies the QOI container.
    @Override
    public ImageFormat format() {
        return ImageFormat.QOI;
    }

    /// Only the requested region needs destination storage.
    @Override
    public @Unmodifiable Set<CodecCapability> capabilities() {
        return Set.of(CodecCapability.REGION_DECODE);
    }

    /// Size of the magic number.
    @Override
    public int maxSignatureBytes() {
        return 4;
    }

    /// Tests for the exact magic number.
    @Override
    public boolean matchesSignature(MemorySegment prefix) {
        return prefix.byteSize() >= 4 && prefix.get(QOI.INT, 0) == QOI.MAGIC;
    }

    /// Checks unsigned dimensions without narrowing large values.
    private static int dimension(int value) {
        if (value < 0) {
            throw new ImageLimitExceededException("QOI dimension exceeds signed integer range");
        }
        if (value == 0) {
            throw new CorruptImageException("Zero QOI dimension");
        }
        return value;
    }

    /// Reads exactly the fixed-size header.
    @Override
    public ImageHeader readHeader(MemorySegment source) {
        if (source.byteSize() < 14 || !matchesSignature(source)) {
            throw new CorruptImageException("Invalid QOI header");
        }
        int width = dimension(source.get(QOI.INT, 4));
        int height = dimension(source.get(QOI.INT, 8));
        AlphaMode alpha = switch (source.get(JAVA_BYTE, 12)) {
            case 3 -> AlphaMode.OPAQUE;
            case 4 -> AlphaMode.STRAIGHT;
            default -> throw new CorruptImageException("Invalid QOI channels");
        };
        ImageColorInfo color = switch (source.get(JAVA_BYTE, 13)) {
            case 0 -> ImageColorInfo.SRGB;
            case 1 -> ImageColorInfo.LINEAR_SRGB;
            default -> throw new CorruptImageException("Invalid QOI color space");
        };
        return new ImageHeader(format(), ContainerKind.SINGLE, width, height, PixelFormat.RGBA8_UNORM,
                alpha, ImageOrientation.NORMAL, color, 1, 0, List.of(), List.of());
    }

    /// Validates the full decoded size even when only a crop is requested.
    @Override
    public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
        var header = readHeader(source);
        int width = header.width(), height = header.height();
        if (width > options.maxDimension() || height > options.maxDimension()
                || (long) width * height > options.maxPixelBytes() / 4) {
            throw new ImageLimitExceededException("QOI exceeds decode limits");
        }
        var bounds = new IntRect(0, 0, width, height);
        var crop = options.sourceRegion() == null ? bounds : options.sourceRegion();
        if (crop.isEmpty() || !bounds.contains(crop)) {
            throw new IllegalArgumentException("Invalid source region");
        }
        if (crop.width() > (Integer.MAX_VALUE - 8) / 4) {
            throw new ImageLimitExceededException("QOI row too wide");
        }
        var format = options.preferredPixelFormat() == null ? header.naturalPixelFormat()
                : options.preferredPixelFormat();
        if (format != PixelFormat.RGBA8_UNORM && format != PixelFormat.BGRA8_UNORM) {
            throw new UnsupportedImageFormatException("QOI requires RGBA8 or BGRA8");
        }
        if (options.allocator().minStrideBytes(crop.width(), format) > options.maxPixelBytes() / crop.height()) {
            throw new ImageLimitExceededException("QOI output exceeds decode budget");
        }
        var alpha = options.preferredAlphaMode() == null ? header.alphaMode() : options.preferredAlphaMode();
        if (alpha == AlphaMode.OPAQUE && header.alphaMode() != AlphaMode.OPAQUE) {
            throw new UnsupportedImageFormatException("Cannot discard QOI alpha");
        }
        return new Session(source.asReadOnly(), header, options, crop, format, alpha);
    }

    /// Independent cursor over a borrowed source.
    @NotNullByDefault
    private static final class Session implements ImageDecodeSession {
        /// Encoded data, cleared at close.
        private @Nullable MemorySegment source;
        /// Stored frame metadata.
        private final ImageHeader header;
        /// Cancellation and allocation policy.
        private final DecodeOptions options;
        /// Output rectangle.
        private final IntRect crop;
        /// Requested pixel order.
        private final PixelFormat format;
        /// Requested alpha convention.
        private final AlphaMode alpha;
        /// Sequential cursor position.
        private boolean consumed;

        /// Starts at frame zero.
        private Session(MemorySegment source, ImageHeader header, DecodeOptions options, IntRect crop,
                        PixelFormat format, AlphaMode alpha) {
            this.source = source;
            this.header = header;
            this.options = options;
            this.crop = crop;
            this.format = format;
            this.alpha = alpha;
        }

        /// Returns validated metadata.
        @Override
        public ImageHeader header() {
            return header;
        }

        /// Rejects reads after close.
        private MemorySegment input() {
            if (source == null) {
                throw new IllegalStateException("QOI session closed");
            }
            return source;
        }

        /// Returns the sole frame once per reset.
        @Override
        public @Nullable ImageFrame decodeNextFrame() {
            input();
            if (consumed) {
                return null;
            }
            var frame = decodeFrame(0);
            consumed = true;
            return frame;
        }

        /// Decodes independently of the sequential cursor.
        @Override
        public ImageFrame decodeFrame(int index) {
            if (index != 0) {
                throw new IndexOutOfBoundsException(index);
            }
            var data = input();
            QOIReader.checkCancellation(options);
            long count = (long) header.width() * header.height();
            if (data.byteSize() < 22 + (count + 61) / 62 || data.get(QOI.LONG, data.byteSize() - 8) != 1) {
                throw new CorruptImageException("Truncated QOI or invalid end marker");
            }
            var space = Objects.requireNonNull(header.colorInfo().colorSpace());
            var pixels = options.allocator().allocate(crop.width(), crop.height(), format, alpha, space);
            try {
                if (pixels.byteSize() > options.maxPixelBytes()) {
                    throw new ImageLimitExceededException("Padded buffer exceeds decode budget");
                }
                if (pixels.width() != crop.width() || pixels.height() != crop.height()
                        || pixels.pixelFormat() != format || pixels.alphaMode() != alpha
                        || pixels.colorSpace() != space || pixels.segment().isReadOnly()) {
                    throw new IllegalArgumentException("Allocator returned incompatible pixels");
                }
                new QOIReader(data.asSlice(14, data.byteSize() - 22)).decode(header, options, crop, pixels);
                return new ImageFrame(pixels, 0, 0);
            } catch (RuntimeException | Error failure) {
                pixels.close();
                throw failure;
            }
        }

        /// Restarts sequential decoding.
        @Override
        public void reset() {
            input();
            consumed = false;
        }

        /// Releases the borrowed input reference.
        @Override
        public void close() {
            source = null;
        }
    }
}
