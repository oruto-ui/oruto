package org.glavo.oruto.image.bmp;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Set;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.CodecCapability;
import org.glavo.oruto.image.ContainerKind;
import org.glavo.oruto.image.CorruptImageException;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.ImageFrame;
import org.glavo.oruto.image.ImageHeader;
import org.glavo.oruto.image.ImageOrientation;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.UnsupportedImageFormatException;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Stateless pure-Java BMP file decoder supporting core, info, V2, V3, V4, and V5 DIB headers.
@NotNullByDefault
public final class BMPImageDecoder implements ImageDecoder {
    /// Shared stateless decoder instance.
    public static final BMPImageDecoder INSTANCE = new BMPImageDecoder();

    /// Unaligned little-endian 32-bit memory layout.
    private static final ValueLayout.OfInt LE_INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    /// Creates a stateless BMP decoder.
    public BMPImageDecoder() {}

    /// Identifies the BMP container format.
    @Override
    public ImageFormat format() {
        return ImageFormat.BMP;
    }

    /// BMP decoding requires no special capability flags.
    @Override
    public @Unmodifiable Set<CodecCapability> capabilities() {
        return Set.of();
    }

    /// Length of the {@code BM} magic signature.
    @Override
    public int maxSignatureBytes() {
        return 2;
    }

    /// Tests for the exact {@code 0x42 0x4D} ({@code BM}) prefix.
    @Override
    public boolean matchesSignature(MemorySegment prefix) {
        return prefix.byteSize() >= 2
                && (prefix.get(JAVA_BYTE, 0) & 0xFF) == 0x42
                && (prefix.get(JAVA_BYTE, 1) & 0xFF) == 0x4D;
    }

    /// Parsed BMP file header paired with its validated DIB header.
    @NotNullByDefault
    private record FileInfo(BMPDIBCodec.DIBHeader dib, long pixelOffset) {}

    /// Parses and validates the 14-byte {@code BITMAPFILEHEADER} and following DIB header.
    private static FileInfo parseFileInfo(MemorySegment source) {
        if (source.byteSize() < BMPDIBCodec.FILE_HEADER_SIZE) {
            throw new CorruptImageException("Truncated BMP file header");
        }
        if ((source.get(JAVA_BYTE, 0) & 0xFF) != 0x42 || (source.get(JAVA_BYTE, 1) & 0xFF) != 0x4D) {
            throw new CorruptImageException("Invalid BMP signature");
        }
        long bfOffBits = Integer.toUnsignedLong(source.get(LE_INT, 10));
        BMPDIBCodec.DIBHeader dib = BMPDIBCodec.parseHeader(source, BMPDIBCodec.FILE_HEADER_SIZE);
        long minOffset = (long) BMPDIBCodec.FILE_HEADER_SIZE + dib.headerSize() + dib.extraMaskBytes();
        if (bfOffBits < minOffset || bfOffBits > source.byteSize()) {
            throw new CorruptImageException("BMP pixel offset out of bounds: " + bfOffBits);
        }
        if (dib.bitCount() <= 8 && dib.colorsUsed() > 0) {
            long paletteEnd = minOffset + (long) dib.colorsUsed() * dib.paletteEntrySize();
            if (paletteEnd > bfOffBits) {
                throw new CorruptImageException("BMP palette extends past pixel data offset");
            }
        }
        return new FileInfo(dib, bfOffBits);
    }

    /// Converts parsed DIB metadata to an {@link ImageHeader}.
    private ImageHeader toImageHeader(BMPDIBCodec.DIBHeader dib) {
        AlphaMode alpha = dib.hasExplicitAlphaMask() ? AlphaMode.STRAIGHT : AlphaMode.OPAQUE;
        return new ImageHeader(format(), ContainerKind.SINGLE, dib.width(), dib.height(),
                PixelFormat.RGBA8_UNORM, alpha, ImageOrientation.NORMAL, dib.colorInfo(),
                1, 0, List.of(), List.of());
    }

    /// Reads BMP metadata without decoding or allocating pixel data.
    @Override
    public ImageHeader readHeader(MemorySegment source) {
        return toImageHeader(parseFileInfo(source.asReadOnly()).dib());
    }

    /// Opens a single-frame decoding session after validating resource limits.
    @Override
    public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
        BMPDIBCodec.checkCancellation(options);
        MemorySegment readOnly = source.asReadOnly();
        FileInfo info = parseFileInfo(readOnly);
        BMPDIBCodec.DIBHeader dib = info.dib();
        PixelFormat pixelFormat = BMPDIBCodec.resolvePixelFormat(options);
        BMPDIBCodec.validateLimits(dib.width(), dib.height(), pixelFormat, options);
        if (options.preferredAlphaMode() == AlphaMode.OPAQUE && dib.hasExplicitAlphaMask()) {
            throw new UnsupportedImageFormatException("Cannot discard BMP alpha channel");
        }
        return new Session(readOnly, info, toImageHeader(dib), options, pixelFormat);
    }

    /// Single-frame decoding session borrowing read-only BMP source bytes.
    @NotNullByDefault
    private static final class Session implements ImageDecodeSession {
        /// Encoded BMP data, cleared on close.
        private @Nullable MemorySegment source;
        /// Validated file and DIB header details.
        private final FileInfo fileInfo;
        /// Public image metadata snapshot.
        private final ImageHeader header;
        /// Decoding policy and limits.
        private final DecodeOptions options;
        /// Validated destination pixel format.
        private final PixelFormat pixelFormat;
        /// Whether {@link #decodeNextFrame()} has already returned the sole frame.
        private boolean consumed;

        /// Creates a new session positioned before frame zero.
        private Session(MemorySegment source, FileInfo fileInfo, ImageHeader header,
                        DecodeOptions options, PixelFormat pixelFormat) {
            this.source = source;
            this.fileInfo = fileInfo;
            this.header = header;
            this.options = options;
            this.pixelFormat = pixelFormat;
        }

        /// Returns validated metadata.
        @Override
        public ImageHeader header() {
            return header;
        }

        /// Returns live source bytes or throws if the session is closed.
        private MemorySegment input() {
            if (source == null) {
                throw new IllegalStateException("BMP session closed");
            }
            return source;
        }

        /// Returns frame zero once per reset, then {@code null}.
        @Override
        public @Nullable ImageFrame decodeNextFrame() {
            input();
            if (consumed) {
                return null;
            }
            ImageFrame frame = decodeFrame(0);
            consumed = true;
            return frame;
        }

        /// Decodes frame zero independently of the sequential cursor.
        @Override
        public ImageFrame decodeFrame(int index) {
            if (index != 0) {
                throw new IndexOutOfBoundsException(index);
            }
            MemorySegment data = input();
            BMPDIBCodec.DIBHeader dib = fileInfo.dib();
            long paletteOffset = (long) BMPDIBCodec.FILE_HEADER_SIZE + dib.headerSize() + dib.extraMaskBytes();
            long pixelOffset = fileInfo.pixelOffset();
            long pixelLength = data.byteSize() - pixelOffset;
            PixelBuffer pixels = BMPDIBCodec.decodePixels(data, dib, paletteOffset,
                    pixelOffset, pixelLength, options, pixelFormat);
            return new ImageFrame(pixels, 0, 0);
        }

        /// Resets the sequential cursor to frame zero.
        @Override
        public void reset() {
            input();
            consumed = false;
        }

        /// Releases the borrowed source reference.
        @Override
        public void close() {
            source = null;
        }
    }
}
