package org.glavo.oruto.image.jpeg;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Set;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.jpeg.internal.JPEGDecoderCore;
import org.glavo.oruto.image.jpeg.internal.JPEGMetadata;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java JPEG decoder supporting Baseline/Progressive DCT, fast scaled IDCT,
/// EXIF orientation, multi-chunk ICC profiles, and ISO 21496-1 / XMP Ultra HDR gain maps.
@NotNullByDefault
public final class JPEGImageDecoder implements ImageDecoder {
    /// Creates a stateless JPEG decoder.
    public JPEGImageDecoder() {}

    /// Identifies JPEG.
    @Override
    public ImageFormat format() {
        return ImageFormat.JPEG;
    }

    /// Advertises progressive, native subsampling, and auxiliary item support.
    @Override
    public @Unmodifiable Set<CodecCapability> capabilities() {
        return Set.of(CodecCapability.PROGRESSIVE_PASSES, CodecCapability.SUBSAMPLING, CodecCapability.AUXILIARY_ITEMS);
    }

    /// Length of the JPEG {@code FF D8 FF} signature.
    @Override
    public int maxSignatureBytes() {
        return 3;
    }

    /// Matches the standard JPEG SOI + marker prefix.
    @Override
    public boolean matchesSignature(MemorySegment prefix) {
        return prefix.byteSize() >= 3
                && (prefix.get(ValueLayout.JAVA_BYTE, 0) & 0xFF) == 0xFF
                && (prefix.get(ValueLayout.JAVA_BYTE, 1) & 0xFF) == 0xD8
                && (prefix.get(ValueLayout.JAVA_BYTE, 2) & 0xFF) == 0xFF;
    }

    /// Parses header metadata without decoding scan data.
    @Override
    public ImageHeader readHeader(MemorySegment source) {
        return JPEGMetadata.parseHeader(source.asReadOnly()).toHeader();
    }

    /// Extracts ISO 21496-1 or XMP {@code hdrgm:*} Ultra HDR gain-map metadata if present.
    public static @Nullable HDRGainMapMetadata readGainMapMetadata(MemorySegment source) {
        return JPEGMetadata.parseHeader(source.asReadOnly()).gainMapMetadata;
    }

    /// Opens a decoding session borrowing {@code source} until close.
    @Override
    public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
        return new Session(source.asReadOnly(), options);
    }

    /// Single-image JPEG decoding session with auxiliary item slicing.
    @NotNullByDefault
    private static final class Session implements ImageDecodeSession {
        private @Nullable MemorySegment source;
        private final JPEGMetadata metadata;
        private final ImageHeader header;
        private final DecodeOptions options;
        private boolean consumed;

        Session(MemorySegment source, DecodeOptions options) {
            this.source = source;
            this.options = options;
            this.metadata = JPEGMetadata.parseHeader(source);
            this.header = metadata.toHeader();
        }

        private MemorySegment input() {
            if (source == null) throw new IllegalStateException("JPEG session closed");
            return source;
        }

        @Override
        public ImageHeader header() {
            return header;
        }

        @Override
        public MemorySegment openAuxiliaryData(AuxiliaryItemDescriptor item) {
            var data = input();
            if (header.auxiliaryItems().stream().noneMatch(entry -> entry == item)) {
                throw new IllegalArgumentException("Foreign JPEG auxiliary item");
            }
            return data.asSlice(item.byteOffset(), item.byteLength()).asReadOnly();
        }

        @Override
        public @Nullable ImageFrame decodeNextFrame() {
            input();
            if (consumed) return null;
            var frame = decodeFrame(0);
            consumed = true;
            return frame;
        }

        @Override
        public ImageFrame decodeFrame(int index) {
            var data = input();
            if (index != 0) throw new IndexOutOfBoundsException(index);
            var pixels = JPEGDecoderCore.decode(data, metadata, options);
            return new ImageFrame(pixels, 0, 0);
        }

        @Override
        public void reset() {
            input();
            consumed = false;
        }

        @Override
        public void close() {
            source = null;
        }
    }
}
