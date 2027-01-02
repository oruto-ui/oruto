package org.glavo.oruto.image.bmp;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Objects;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.CorruptImageException;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageColorInfo;
import org.glavo.oruto.image.ImageDecodeCancelledException;
import org.glavo.oruto.image.ImageLimitExceededException;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.UnsupportedImageFormatException;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;

/// Reusable pure-Java encoder and decoder for Windows/OS/2 DIB payloads.
///
/// Supports standalone DIBs (for example Win32 {@code CF_DIB}), BMP file bodies,
/// and ICO/CUR double-height {@code XOR} + 1-bit {@code AND} mask entries.
@NotNullByDefault
public final class BMPDIBCodec {
    /// Size of the BMP file header preceding a DIB payload in `.bmp` files.
    static final int FILE_HEADER_SIZE = 14;
    /// Size of OS/2 `BITMAPCOREHEADER`.
    static final int CORE_HEADER_SIZE = 12;
    /// Size of Windows `BITMAPINFOHEADER`.
    static final int INFO_HEADER_SIZE = 40;
    /// Size of Adobe/Windows `BITMAPV2INFOHEADER`.
    static final int V2_HEADER_SIZE = 52;
    /// Size of Adobe/Windows `BITMAPV3INFOHEADER`.
    static final int V3_HEADER_SIZE = 56;
    /// Size of Windows `BITMAPV4HEADER`.
    static final int V4_HEADER_SIZE = 108;
    /// Size of Windows `BITMAPV5HEADER`.
    static final int V5_HEADER_SIZE = 124;

    /// Uncompressed RGB or paletted encoding.
    static final int BI_RGB = 0;
    /// 8-bit run-length encoding (bottom-up).
    static final int BI_RLE8 = 1;
    /// 4-bit run-length encoding (bottom-up).
    static final int BI_RLE4 = 2;
    /// Uncompressed RGB with explicit R, G, B channel bit masks.
    static final int BI_BITFIELDS = 3;
    /// Uncompressed RGB with explicit R, G, B, A channel bit masks.
    static final int BI_ALPHABITFIELDS = 6;

    /// Calibrated RGB color space identifier in `BITMAPV4HEADER`/`BITMAPV5HEADER`.
    static final int LCS_CALIBRATED_RGB = 0x00000000;
    /// sRGB color space identifier (`'sRGB'`) in `BITMAPV4HEADER`/`BITMAPV5HEADER`.
    static final int LCS_SRGB = 0x73524742;
    /// 1.0 encoded as unsigned 16.16 fixed-point gamma.
    static final int GAMMA_ONE_FIXED = 0x00010000;
    /// Default pixel density (~72 DPI) written into encoded BMP headers.
    static final int DEFAULT_PIXELS_PER_METER = 2835;

    /// Default 32-bit BGRA red mask.
    static final int BGRA_RED_MASK = 0x00FF0000;
    /// Default 32-bit BGRA green mask.
    static final int BGRA_GREEN_MASK = 0x0000FF00;
    /// Default 32-bit BGRA blue mask.
    static final int BGRA_BLUE_MASK = 0x000000FF;
    /// Default 32-bit BGRA alpha mask.
    static final int BGRA_ALPHA_MASK = 0xFF000000;

    /// Default 16-bit X1R5G5B5 red mask.
    private static final int RGB555_RED_MASK = 0x7C00;
    /// Default 16-bit X1R5G5B5 green mask.
    private static final int RGB555_GREEN_MASK = 0x03E0;
    /// Default 16-bit X1R5G5B5 blue mask.
    private static final int RGB555_BLUE_MASK = 0x001F;

    /// Unaligned little-endian 16-bit memory layout.
    private static final ValueLayout.OfShort LE_SHORT = JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// Unaligned little-endian 32-bit memory layout.
    private static final ValueLayout.OfInt LE_INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// Output batch buffer size for streaming encoded rows.
    private static final int OUTPUT_BUFFER_SIZE = 16_384;
    /// Maximum command count between cancellation polls inside RLE decoding loops.
    private static final int RLE_CANCEL_INTERVAL = 4096;

    /// Non-instantiable utility class.
    private BMPDIBCodec() {}

    /// Parsed metadata from a BMP/DIB header without decoded pixel data.
    @NotNullByDefault
    public record DIBHeader(
            int headerSize,
            int width,
            int rawHeight,
            int bitCount,
            int compression,
            long imageSize,
            int xPixelsPerMeter,
            int yPixelsPerMeter,
            int colorsUsed,
            int colorsImportant,
            int redMask,
            int greenMask,
            int blueMask,
            int alphaMask,
            boolean hasExplicitAlphaMask,
            int extraMaskBytes,
            ImageColorInfo colorInfo) {

        /// Returns the positive stored pixel height (note: ICO/CUR entries store double logical height).
        public int height() {
            return Math.abs(rawHeight);
        }

        /// Reports whether scanlines are stored top-down ({@code rawHeight < 0}).
        public boolean topDown() {
            return rawHeight < 0;
        }

        /// Returns the byte size of each color table entry (`3` for core headers, `4` otherwise).
        public int paletteEntrySize() {
            return headerSize == CORE_HEADER_SIZE ? 3 : 4;
        }
    }

    /// Precomputed shift and width for one contiguous channel bit mask.
    @NotNullByDefault
    private record BitMask(int mask, int shift, int bits) {
        /// Empty mask indicating an absent channel.
        static final BitMask NONE = new BitMask(0, 0, 0);

        /// Validates a contiguous bit mask for the given bit depth.
        static BitMask parse(int mask, int bitCount, boolean required) {
            if (mask == 0) {
                if (required) {
                    throw new CorruptImageException("Zero BMP channel bit mask");
                }
                return NONE;
            }
            if (bitCount == 16 && (mask & 0xFFFF0000) != 0) {
                throw new CorruptImageException("BMP 16-bit channel mask exceeds 16 bits");
            }
            int shift = Integer.numberOfTrailingZeros(mask);
            int shifted = mask >>> shift;
            if (shifted != -1 && (shifted & (shifted + 1)) != 0) {
                throw new CorruptImageException("Non-contiguous BMP channel bit mask");
            }
            int bits = shifted == -1 ? 32 : Integer.bitCount(shifted);
            return new BitMask(mask, shift, bits);
        }

        /// Extracts the masked channel and scales it to unsigned `[0..255]`.
        int extract(int value) {
            if (bits == 0) {
                return 255;
            }
            int raw = (value & mask) >>> shift;
            if (bits == 8) {
                return raw;
            }
            if (bits > 8) {
                return raw >>> (bits - 8);
            }
            // Replicate high bits to fill all 8 bits (for example 5-bit v -> (v << 3) | (v >>> 2)).
            int out = 0;
            int filled = 0;
            while (filled < 8) {
                int shiftLeft = 8 - filled - bits;
                if (shiftLeft >= 0) {
                    out |= raw << shiftLeft;
                } else {
                    out |= raw >>> -shiftLeft;
                }
                filled += bits;
            }
            return out & 0xFF;
        }
    }

    /// Validated channel masks for 16-bit and 32-bit masked BMP decoding.
    @NotNullByDefault
    private record ChannelMasks(BitMask red, BitMask green, BitMask blue, BitMask alpha) {
        /// Builds and checks that all declared masks are disjoint.
        static ChannelMasks of(int rMask, int gMask, int bMask, int aMask, int bitCount) {
            var red = BitMask.parse(rMask, bitCount, true);
            var green = BitMask.parse(gMask, bitCount, true);
            var blue = BitMask.parse(bMask, bitCount, true);
            var alpha = BitMask.parse(aMask, bitCount, false);
            if ((red.mask & green.mask) != 0 || (red.mask & blue.mask) != 0 || (green.mask & blue.mask) != 0) {
                throw new CorruptImageException("Overlapping BMP RGB channel masks");
            }
            if (alpha.mask != 0 && (alpha.mask & (red.mask | green.mask | blue.mask)) != 0) {
                throw new CorruptImageException("BMP alpha mask overlaps RGB masks");
            }
            return new ChannelMasks(red, green, blue, alpha);
        }
    }

    /// Lightweight little-endian streaming writer avoiding per-byte stream calls.
    @NotNullByDefault
    private static final class LEWriter {
        /// Destination stream (caller-owned).
        private final OutputStream out;
        /// Internal staging buffer.
        private final byte[] buf = new byte[OUTPUT_BUFFER_SIZE];
        /// Number of valid bytes currently staged in {@link #buf}.
        private int pos;

        /// Wraps the destination stream.
        LEWriter(OutputStream out) {
            this.out = out;
        }

        /// Flushes if fewer than {@code needed} bytes remain in {@link #buf}.
        private void ensure(int needed) throws IOException {
            if (pos + needed > buf.length) {
                flush();
            }
        }

        /// Writes one byte.
        void writeByte(int v) throws IOException {
            ensure(1);
            buf[pos++] = (byte) v;
        }

        /// Writes an unsigned/signed 16-bit integer in little-endian order.
        void writeShort(int v) throws IOException {
            ensure(2);
            buf[pos++] = (byte) v;
            buf[pos++] = (byte) (v >>> 8);
        }

        /// Writes a 32-bit integer in little-endian order.
        void writeInt(int v) throws IOException {
            ensure(4);
            buf[pos++] = (byte) v;
            buf[pos++] = (byte) (v >>> 8);
            buf[pos++] = (byte) (v >>> 16);
            buf[pos++] = (byte) (v >>> 24);
        }

        /// Writes a slice from a byte array.
        void writeBytes(byte[] src, int offset, int length) throws IOException {
            int remaining = length;
            int srcPos = offset;
            while (remaining > 0) {
                if (pos == buf.length) {
                    flush();
                }
                int chunk = Math.min(remaining, buf.length - pos);
                System.arraycopy(src, srcPos, buf, pos, chunk);
                pos += chunk;
                srcPos += chunk;
                remaining -= chunk;
            }
        }

        /// Flushes all staged bytes to the underlying stream.
        void flush() throws IOException {
            if (pos > 0) {
                out.write(buf, 0, pos);
                pos = 0;
            }
        }
    }

    /// Parses a standalone DIB header starting at offset {@code 0} of {@code dib}.
    public static DIBHeader parseHeader(MemorySegment dib) {
        return parseHeader(dib, 0L);
    }

    /// Parses a DIB header starting at {@code dibOffset} within {@code source}.
    public static DIBHeader parseHeader(MemorySegment source, long dibOffset) {
        if (dibOffset < 0 || source.byteSize() - dibOffset < 4) {
            throw new CorruptImageException("Truncated BMP DIB header size");
        }
        long headerSizeLong = Integer.toUnsignedLong(source.get(LE_INT, dibOffset));
        if (headerSizeLong != CORE_HEADER_SIZE
                && headerSizeLong != INFO_HEADER_SIZE
                && headerSizeLong != V2_HEADER_SIZE
                && headerSizeLong != V3_HEADER_SIZE
                && headerSizeLong != V4_HEADER_SIZE
                && headerSizeLong != V5_HEADER_SIZE) {
            throw new CorruptImageException("Unsupported BMP DIB header size: " + headerSizeLong);
        }
        int headerSize = (int) headerSizeLong;
        if (source.byteSize() - dibOffset < headerSize) {
            throw new CorruptImageException("Truncated BMP DIB header");
        }

        if (headerSize == CORE_HEADER_SIZE) {
            int width = Short.toUnsignedInt(source.get(LE_SHORT, dibOffset + 4));
            int height = Short.toUnsignedInt(source.get(LE_SHORT, dibOffset + 6));
            int planes = Short.toUnsignedInt(source.get(LE_SHORT, dibOffset + 8));
            int bitCount = Short.toUnsignedInt(source.get(LE_SHORT, dibOffset + 10));
            if (width <= 0 || height <= 0) {
                throw new CorruptImageException("Invalid BITMAPCOREHEADER dimensions");
            }
            if (planes != 1) {
                throw new CorruptImageException("Unsupported BMP plane count: " + planes);
            }
            if (bitCount != 1 && bitCount != 4 && bitCount != 8 && bitCount != 24) {
                throw new CorruptImageException("Unsupported BITMAPCOREHEADER bit depth: " + bitCount);
            }
            return new DIBHeader(headerSize, width, height, bitCount, BI_RGB, 0L, 0, 0, 0, 0,
                    0, 0, 0, 0, false, 0, ImageColorInfo.SRGB);
        }

        int width = source.get(LE_INT, dibOffset + 4);
        int rawHeight = source.get(LE_INT, dibOffset + 8);
        int planes = Short.toUnsignedInt(source.get(LE_SHORT, dibOffset + 12));
        int bitCount = Short.toUnsignedInt(source.get(LE_SHORT, dibOffset + 14));
        long compressionLong = Integer.toUnsignedLong(source.get(LE_INT, dibOffset + 16));
        long imageSize = Integer.toUnsignedLong(source.get(LE_INT, dibOffset + 20));
        int xPpm = source.get(LE_INT, dibOffset + 24);
        int yPpm = source.get(LE_INT, dibOffset + 28);
        long colorsUsedLong = Integer.toUnsignedLong(source.get(LE_INT, dibOffset + 32));
        long colorsImportantLong = Integer.toUnsignedLong(source.get(LE_INT, dibOffset + 36));

        if (width <= 0) {
            throw new CorruptImageException("Invalid BMP width: " + width);
        }
        if (rawHeight == 0 || rawHeight == Integer.MIN_VALUE) {
            throw new CorruptImageException("Invalid BMP height: " + rawHeight);
        }
        if (planes != 1) {
            throw new CorruptImageException("Unsupported BMP plane count: " + planes);
        }
        if (bitCount != 1 && bitCount != 4 && bitCount != 8
                && bitCount != 16 && bitCount != 24 && bitCount != 32) {
            throw new CorruptImageException("Unsupported BMP bit depth: " + bitCount);
        }
        if (compressionLong != BI_RGB && compressionLong != BI_RLE8 && compressionLong != BI_RLE4
                && compressionLong != BI_BITFIELDS && compressionLong != BI_ALPHABITFIELDS) {
            throw new CorruptImageException("Unsupported BMP compression: " + compressionLong);
        }
        int compression = (int) compressionLong;
        if (compression == BI_RLE8 && (bitCount != 8 || rawHeight < 0)) {
            throw new CorruptImageException("Invalid BI_RLE8 bit depth or top-down orientation");
        }
        if (compression == BI_RLE4 && (bitCount != 4 || rawHeight < 0)) {
            throw new CorruptImageException("Invalid BI_RLE4 bit depth or top-down orientation");
        }
        if ((compression == BI_BITFIELDS || compression == BI_ALPHABITFIELDS)
                && bitCount != 16 && bitCount != 32) {
            throw new CorruptImageException("BI_BITFIELDS requires 16-bit or 32-bit BMP");
        }

        if (bitCount <= 8) {
            int maxColors = 1 << bitCount;
            if (colorsUsedLong > maxColors) {
                throw new CorruptImageException("BMP color table exceeds bit depth capacity");
            }
        } else if (colorsUsedLong > Integer.MAX_VALUE) {
            throw new CorruptImageException("BMP colorsUsed overflows integer range");
        }
        int colorsUsed = (int) colorsUsedLong;
        int colorsImportant = (int) Math.min(colorsImportantLong, Integer.MAX_VALUE);

        int redMask = 0;
        int greenMask = 0;
        int blueMask = 0;
        int alphaMask = 0;
        int extraMaskBytes = 0;
        boolean hasExplicitAlphaMask = false;

        if (headerSize == INFO_HEADER_SIZE) {
            if (compression == BI_BITFIELDS || compression == BI_ALPHABITFIELDS) {
                extraMaskBytes = compression == BI_ALPHABITFIELDS ? 16 : 12;
                if (source.byteSize() - dibOffset < headerSize + extraMaskBytes) {
                    throw new CorruptImageException("Truncated BMP BI_BITFIELDS masks");
                }
                redMask = source.get(LE_INT, dibOffset + 40);
                greenMask = source.get(LE_INT, dibOffset + 44);
                blueMask = source.get(LE_INT, dibOffset + 48);
                if (compression == BI_ALPHABITFIELDS) {
                    alphaMask = source.get(LE_INT, dibOffset + 52);
                    hasExplicitAlphaMask = alphaMask != 0;
                }
            }
        } else {
            redMask = source.get(LE_INT, dibOffset + 40);
            greenMask = source.get(LE_INT, dibOffset + 44);
            blueMask = source.get(LE_INT, dibOffset + 48);
            if (headerSize >= V3_HEADER_SIZE) {
                alphaMask = source.get(LE_INT, dibOffset + 52);
                if (alphaMask != 0 && (bitCount == 16 || bitCount == 32)) {
                    hasExplicitAlphaMask = true;
                }
            }
        }

        if (compression == BI_BITFIELDS || compression == BI_ALPHABITFIELDS) {
            ChannelMasks.of(redMask, greenMask, blueMask, alphaMask, bitCount);
        } else if (hasExplicitAlphaMask && bitCount == 32 && redMask == 0 && greenMask == 0 && blueMask == 0) {
            // Some writers emit a V3/V4/V5 BI_RGB header with only the alpha mask populated.
            redMask = BGRA_RED_MASK;
            greenMask = BGRA_GREEN_MASK;
            blueMask = BGRA_BLUE_MASK;
            ChannelMasks.of(redMask, greenMask, blueMask, alphaMask, bitCount);
        } else if (hasExplicitAlphaMask && redMask != 0 && greenMask != 0 && blueMask != 0) {
            ChannelMasks.of(redMask, greenMask, blueMask, alphaMask, bitCount);
        }

        ImageColorInfo colorInfo = ImageColorInfo.SRGB;
        if (headerSize >= V4_HEADER_SIZE) {
            int colorSpaceType = source.get(LE_INT, dibOffset + 56);
            int gammaRed = source.get(LE_INT, dibOffset + 96);
            int gammaGreen = source.get(LE_INT, dibOffset + 100);
            int gammaBlue = source.get(LE_INT, dibOffset + 104);
            if (colorSpaceType == LCS_CALIBRATED_RGB
                    && gammaRed == GAMMA_ONE_FIXED
                    && gammaGreen == GAMMA_ONE_FIXED
                    && gammaBlue == GAMMA_ONE_FIXED) {
                colorInfo = ImageColorInfo.LINEAR_SRGB;
            }
        }

        return new DIBHeader(headerSize, width, rawHeight, bitCount, compression, imageSize,
                xPpm, yPpm, colorsUsed, colorsImportant, redMask, greenMask, blueMask, alphaMask,
                hasExplicitAlphaMask, extraMaskBytes, colorInfo);
    }

    /// Throws {@link ImageDecodeCancelledException} if decoding has been cancelled.
    static void checkCancellation(DecodeOptions options) {
        if (options.cancellationToken().isCancelled()) {
            throw new ImageDecodeCancelledException("BMP decode cancelled");
        }
    }

    /// Resolves and validates the requested output pixel format.
    static PixelFormat resolvePixelFormat(DecodeOptions options) {
        PixelFormat format = options.preferredPixelFormat() == null
                ? PixelFormat.RGBA8_UNORM
                : options.preferredPixelFormat();
        if (format != PixelFormat.RGBA8_UNORM && format != PixelFormat.BGRA8_UNORM) {
            throw new UnsupportedImageFormatException("BMP requires RGBA8 or BGRA8 output");
        }
        return format;
    }

    /// Enforces dimension and pixel-byte limits before allocating destination storage.
    static void validateLimits(int width, int height, PixelFormat format, DecodeOptions options) {
        if (width > options.maxDimension() || height > options.maxDimension()
                || (long) width * height > options.maxPixelBytes() / 4L) {
            throw new ImageLimitExceededException("BMP exceeds decode limits");
        }
        if (options.allocator().minStrideBytes(width, format) > options.maxPixelBytes() / height) {
            throw new ImageLimitExceededException("BMP output exceeds decode budget");
        }
    }

    /// Decodes a standalone headerless DIB payload (such as Win32 {@code CF_DIB}).
    public static PixelBuffer decodeDIB(MemorySegment dib, DecodeOptions options) {
        checkCancellation(options);
        MemorySegment readOnly = dib.asReadOnly();
        DIBHeader header = parseHeader(readOnly, 0L);
        PixelFormat format = resolvePixelFormat(options);
        validateLimits(header.width(), header.height(), format, options);
        long paletteOffset = (long) header.headerSize() + header.extraMaskBytes();
        int paletteCount = header.bitCount() <= 8
                ? (header.colorsUsed() == 0 ? 1 << header.bitCount() : header.colorsUsed())
                : header.colorsUsed();
        long paletteBytes = (long) paletteCount * header.paletteEntrySize();
        if (readOnly.byteSize() - paletteOffset < paletteBytes) {
            throw new CorruptImageException("Truncated BMP palette");
        }
        long pixelOffset = paletteOffset + paletteBytes;
        return decodePixels(readOnly, header, paletteOffset, pixelOffset,
                readOnly.byteSize() - pixelOffset, options, format);
    }

    /// Decodes an ICO/CUR DIB entry containing double-height {@code XOR} pixels followed by a 1-bit {@code AND} mask.
    public static PixelBuffer decodeICODIB(MemorySegment dib, DecodeOptions options) {
        checkCancellation(options);
        MemorySegment readOnly = dib.asReadOnly();
        DIBHeader header = parseHeader(readOnly, 0L);
        if ((header.height() & 1) != 0) {
            throw new CorruptImageException("ICO DIB height must be even");
        }
        int width = header.width();
        int logicalHeight = header.height() / 2;
        if (logicalHeight <= 0) {
            throw new CorruptImageException("Zero ICO DIB logical height");
        }
        if (header.compression() == BI_RLE8 || header.compression() == BI_RLE4) {
            throw new CorruptImageException("RLE compression is not supported in ICO/CUR DIB entries");
        }

        PixelFormat format = resolvePixelFormat(options);
        validateLimits(width, logicalHeight, format, options);

        long paletteOffset = (long) header.headerSize() + header.extraMaskBytes();
        int paletteCount = header.bitCount() <= 8
                ? (header.colorsUsed() == 0 ? 1 << header.bitCount() : header.colorsUsed())
                : header.colorsUsed();
        long paletteBytes = (long) paletteCount * header.paletteEntrySize();
        if (readOnly.byteSize() - paletteOffset < paletteBytes) {
            throw new CorruptImageException("Truncated ICO DIB palette");
        }
        long xorOffset = paletteOffset + paletteBytes;
        long xorRowStride = rowStrideBytes(width, header.bitCount());
        long remainingAfterXorStart = readOnly.byteSize() - xorOffset;
        if (xorRowStride > remainingAfterXorStart / logicalHeight) {
            throw new CorruptImageException("Truncated ICO DIB XOR bitmap");
        }
        long xorBytes = xorRowStride * logicalHeight;
        long andOffset = xorOffset + xorBytes;
        long andRowStride = rowStrideBytes(width, 1);
        long remainingAfterAndStart = readOnly.byteSize() - andOffset;
        if (andRowStride > remainingAfterAndStart / logicalHeight) {
            throw new CorruptImageException("Truncated ICO DIB AND mask");
        }

        // Standard Windows Vista+ rule: 32-bit icons use embedded alpha if any pixel has non-zero alpha.
        boolean useEmbeddedAlpha = false;
        if (header.bitCount() == 32) {
            if (header.hasExplicitAlphaMask()) {
                ChannelMasks masks = resolveMasks(header);
                useEmbeddedAlpha = hasNonZeroMaskedAlpha(readOnly, xorOffset, xorRowStride,
                        width, logicalHeight, masks.alpha());
            } else if (header.compression() == BI_RGB) {
                useEmbeddedAlpha = hasNonZeroByte3Alpha(readOnly, xorOffset, xorRowStride, width, logicalHeight);
            }
        }

        boolean applyANDMask = !useEmbeddedAlpha;
        AlphaMode effectiveAlpha = useEmbeddedAlpha
                ? AlphaMode.STRAIGHT
                : (hasAnyTransparentANDBit(readOnly, andOffset, andRowStride, width, logicalHeight)
                        ? AlphaMode.STRAIGHT
                        : AlphaMode.OPAQUE);
        AlphaMode requestedAlpha = options.preferredAlphaMode();
        if (requestedAlpha == AlphaMode.OPAQUE && effectiveAlpha != AlphaMode.OPAQUE) {
            throw new UnsupportedImageFormatException("Cannot discard ICO DIB alpha channel");
        }
        AlphaMode finalAlpha = requestedAlpha == null ? effectiveAlpha : requestedAlpha;
        ColorSpace colorSpace = Objects.requireNonNull(header.colorInfo().colorSpace());

        PixelBuffer pixels = allocateValidated(options, width, logicalHeight, format, finalAlpha, colorSpace);
        try {
            int[] palette = header.bitCount() <= 8
                    ? readPalette(readOnly, header, paletteOffset, xorOffset)
                    : new int[0];
            decodeUncompressedRows(readOnly, header, xorOffset, xorRowStride, width, logicalHeight,
                    palette, useEmbeddedAlpha, finalAlpha == AlphaMode.PREMULTIPLIED,
                    applyANDMask ? andOffset : -1L, andRowStride, pixels);
            return pixels;
        } catch (RuntimeException | Error failure) {
            pixels.close();
            throw failure;
        }
    }

    /// Decodes pixel data from a validated BMP/DIB header and explicit offsets.
    static PixelBuffer decodePixels(MemorySegment source, DIBHeader header, long paletteOffset,
                                    long pixelOffset, long pixelLength, DecodeOptions options,
                                    PixelFormat format) {
        checkCancellation(options);
        int width = header.width();
        int height = header.height();
        int bitCount = header.bitCount();
        int compression = header.compression();
        if (pixelOffset < 0 || pixelLength < 0 || source.byteSize() - pixelOffset < pixelLength) {
            throw new CorruptImageException("BMP pixel range out of bounds");
        }

        boolean isRLE = compression == BI_RLE8 || compression == BI_RLE4;
        long rowStride = isRLE ? 0L : rowStrideBytes(width, bitCount);
        if (!isRLE && rowStride > pixelLength / height) {
            throw new CorruptImageException("Truncated BMP pixel data");
        }

        boolean useAlphaChannel = false;
        AlphaMode effectiveAlpha = AlphaMode.OPAQUE;
        if (header.hasExplicitAlphaMask()) {
            useAlphaChannel = true;
            effectiveAlpha = AlphaMode.STRAIGHT;
        } else if (bitCount == 32 && compression == BI_RGB) {
            // Opaque-zero heuristic: if all alpha bytes are 0 and no explicit alpha mask was declared, treat as opaque.
            boolean anyAlpha = hasNonZeroByte3Alpha(source, pixelOffset, rowStride, width, height);
            useAlphaChannel = anyAlpha;
            effectiveAlpha = anyAlpha ? AlphaMode.STRAIGHT : AlphaMode.OPAQUE;
        }

        AlphaMode requestedAlpha = options.preferredAlphaMode();
        if (requestedAlpha == AlphaMode.OPAQUE && effectiveAlpha != AlphaMode.OPAQUE) {
            throw new UnsupportedImageFormatException("Cannot discard BMP alpha channel");
        }
        AlphaMode finalAlpha = requestedAlpha == null ? effectiveAlpha : requestedAlpha;
        ColorSpace colorSpace = Objects.requireNonNull(header.colorInfo().colorSpace());

        PixelBuffer pixels = allocateValidated(options, width, height, format, finalAlpha, colorSpace);
        try {
            int[] palette = bitCount <= 8
                    ? readPalette(source, header, paletteOffset, pixelOffset)
                    : new int[0];
            boolean premultiply = finalAlpha == AlphaMode.PREMULTIPLIED;
            if (compression == BI_RLE8) {
                decodeRLE8(source, pixelOffset, pixelLength, width, height, palette, options, pixels);
            } else if (compression == BI_RLE4) {
                decodeRLE4(source, pixelOffset, pixelLength, width, height, palette, options, pixels);
            } else {
                decodeUncompressedRows(source, header, pixelOffset, rowStride, width, height,
                        palette, useAlphaChannel, premultiply, -1L, 0L, pixels);
            }
            return pixels;
        } catch (RuntimeException | Error failure) {
            pixels.close();
            throw failure;
        }
    }

    /// Computes the 4-byte-aligned row stride in bytes using overflow-safe {@code long} arithmetic.
    static long rowStrideBytes(int width, int bitCount) {
        long rowBits = (long) width * bitCount;
        return ((rowBits + 31L) / 32L) * 4L;
    }

    /// Allocates and validates the destination pixel buffer against {@code options}.
    private static PixelBuffer allocateValidated(DecodeOptions options, int width, int height,
                                                 PixelFormat format, AlphaMode alpha, ColorSpace colorSpace) {
        PixelBuffer pixels = options.allocator().allocate(width, height, format, alpha, colorSpace);
        try {
            if (pixels.byteSize() > options.maxPixelBytes()) {
                throw new ImageLimitExceededException("Padded buffer exceeds decode budget");
            }
            if (pixels.width() != width || pixels.height() != height
                    || pixels.pixelFormat() != format || pixels.alphaMode() != alpha
                    || pixels.colorSpace() != colorSpace || pixels.segment().isReadOnly()) {
                throw new IllegalArgumentException("Allocator returned incompatible pixels");
            }
            return pixels;
        } catch (RuntimeException | Error failure) {
            pixels.close();
            throw failure;
        }
    }

    /// Resolves effective RGB(A) channel masks for 16-bit and 32-bit uncompressed headers.
    private static ChannelMasks resolveMasks(DIBHeader header) {
        if (header.compression() == BI_BITFIELDS || header.compression() == BI_ALPHABITFIELDS) {
            return ChannelMasks.of(header.redMask(), header.greenMask(), header.blueMask(),
                    header.alphaMask(), header.bitCount());
        }
        if (header.bitCount() == 16) {
            if (header.hasExplicitAlphaMask() && header.redMask() != 0
                    && header.greenMask() != 0 && header.blueMask() != 0) {
                return ChannelMasks.of(header.redMask(), header.greenMask(), header.blueMask(),
                        header.alphaMask(), 16);
            }
            return ChannelMasks.of(RGB555_RED_MASK, RGB555_GREEN_MASK, RGB555_BLUE_MASK,
                    header.hasExplicitAlphaMask() ? header.alphaMask() : 0, 16);
        }
        if (header.hasExplicitAlphaMask() && header.redMask() != 0
                && header.greenMask() != 0 && header.blueMask() != 0) {
            return ChannelMasks.of(header.redMask(), header.greenMask(), header.blueMask(),
                    header.alphaMask(), 32);
        }
        return ChannelMasks.of(BGRA_RED_MASK, BGRA_GREEN_MASK, BGRA_BLUE_MASK,
                header.hasExplicitAlphaMask() ? header.alphaMask() : 0, 32);
    }

    /// Reads the color palette into packed {@code 0xRRGGBB} entries.
    private static int[] readPalette(MemorySegment source, DIBHeader header, long paletteOffset, long pixelOffset) {
        int maxEntries = 1 << header.bitCount();
        int entrySize = header.paletteEntrySize();
        long availableBytes = Math.max(0L, pixelOffset - paletteOffset);
        int availableEntries = (int) Math.min(maxEntries, availableBytes / entrySize);
        int declared = header.colorsUsed() == 0 ? maxEntries : header.colorsUsed();
        if (header.colorsUsed() > 0 && declared > availableEntries) {
            throw new CorruptImageException("BMP palette extends past pixel data offset");
        }
        int count = Math.min(declared, availableEntries);
        int[] palette = new int[maxEntries];
        for (int i = 0; i < count; i++) {
            long off = paletteOffset + (long) i * entrySize;
            int b = source.get(JAVA_BYTE, off) & 0xFF;
            int g = source.get(JAVA_BYTE, off + 1) & 0xFF;
            int r = source.get(JAVA_BYTE, off + 2) & 0xFF;
            palette[i] = (r << 16) | (g << 8) | b;
        }
        return palette;
    }

    /// Scans the 4th byte of every 32-bit pixel for any non-zero alpha value without allocating.
    private static boolean hasNonZeroByte3Alpha(MemorySegment source, long pixelOffset, long rowStride,
                                                 int width, int height) {
        for (int y = 0; y < height; y++) {
            long rowOff = pixelOffset + y * rowStride;
            for (int x = 0; x < width; x++) {
                if (source.get(JAVA_BYTE, rowOff + x * 4L + 3) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Scans masked alpha values of every 32-bit pixel for any non-zero value without allocating.
    private static boolean hasNonZeroMaskedAlpha(MemorySegment source, long pixelOffset, long rowStride,
                                                 int width, int height, BitMask alphaMask) {
        int mask = alphaMask.mask();
        for (int y = 0; y < height; y++) {
            long rowOff = pixelOffset + y * rowStride;
            for (int x = 0; x < width; x++) {
                if ((source.get(LE_INT, rowOff + x * 4L) & mask) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Checks whether any pixel in the 1-bit MSB-first {@code AND} mask is marked transparent (`1`).
    private static boolean hasAnyTransparentANDBit(MemorySegment source, long andOffset, long andRowStride,
                                                   int width, int height) {
        int fullBytes = width >>> 3;
        int remBits = width & 7;
        int remMask = remBits == 0 ? 0 : (0xFF << (8 - remBits)) & 0xFF;
        for (int y = 0; y < height; y++) {
            long rowOff = andOffset + y * andRowStride;
            for (int bx = 0; bx < fullBytes; bx++) {
                if (source.get(JAVA_BYTE, rowOff + bx) != 0) {
                    return true;
                }
            }
            if (remBits != 0 && ((source.get(JAVA_BYTE, rowOff + fullBytes) & remMask) != 0)) {
                return true;
            }
        }
        return false;
    }

    /// Decodes uncompressed 1/4/8/16/24/32-bit scanlines with optional ICO {@code AND} mask application.
    private static void decodeUncompressedRows(MemorySegment source, DIBHeader header, long pixelOffset,
                                               long rowStride, int width, int height, int[] palette,
                                               boolean useAlphaChannel, boolean premultiply,
                                               long andOffset, long andRowStride, PixelBuffer output) {
        int bitCount = header.bitCount();
        boolean topDown = header.topDown();
        int redIdx = output.pixelFormat() == PixelFormat.RGBA8_UNORM ? 0 : 2;
        int blueIdx = 2 - redIdx;
        byte[] dstRow = new byte[width * 4];
        MemorySegment target = output.segment();
        @Nullable ChannelMasks masks = (bitCount == 16 || bitCount == 32) ? resolveMasks(header) : null;
        boolean plainBGRA = bitCount == 32 && header.compression() == BI_RGB && !header.hasExplicitAlphaMask();

        for (int y = 0; y < height; y++) {
            int srcY = topDown ? y : (height - 1 - y);
            long srcRowOff = pixelOffset + srcY * rowStride;
            long andRowOff = andOffset >= 0 ? andOffset + srcY * andRowStride : -1L;

            for (int x = 0; x < width; x++) {
                int r;
                int g;
                int b;
                int a = 255;
                switch (bitCount) {
                    case 1 -> {
                        int val = source.get(JAVA_BYTE, srcRowOff + (x >>> 3)) & 0xFF;
                        int idx = (val >>> (7 - (x & 7))) & 1;
                        int rgb = palette[idx];
                        r = (rgb >>> 16) & 0xFF;
                        g = (rgb >>> 8) & 0xFF;
                        b = rgb & 0xFF;
                    }
                    case 4 -> {
                        int val = source.get(JAVA_BYTE, srcRowOff + (x >>> 1)) & 0xFF;
                        int idx = (x & 1) == 0 ? (val >>> 4) : (val & 0x0F);
                        int rgb = palette[idx];
                        r = (rgb >>> 16) & 0xFF;
                        g = (rgb >>> 8) & 0xFF;
                        b = rgb & 0xFF;
                    }
                    case 8 -> {
                        int idx = source.get(JAVA_BYTE, srcRowOff + x) & 0xFF;
                        int rgb = palette[idx];
                        r = (rgb >>> 16) & 0xFF;
                        g = (rgb >>> 8) & 0xFF;
                        b = rgb & 0xFF;
                    }
                    case 16 -> {
                        int raw = Short.toUnsignedInt(source.get(LE_SHORT, srcRowOff + x * 2L));
                        ChannelMasks m = Objects.requireNonNull(masks);
                        r = m.red().extract(raw);
                        g = m.green().extract(raw);
                        b = m.blue().extract(raw);
                        if (useAlphaChannel && m.alpha().bits() > 0) {
                            a = m.alpha().extract(raw);
                        }
                    }
                    case 24 -> {
                        long off = srcRowOff + x * 3L;
                        b = source.get(JAVA_BYTE, off) & 0xFF;
                        g = source.get(JAVA_BYTE, off + 1) & 0xFF;
                        r = source.get(JAVA_BYTE, off + 2) & 0xFF;
                    }
                    case 32 -> {
                        long off = srcRowOff + x * 4L;
                        if (plainBGRA) {
                            b = source.get(JAVA_BYTE, off) & 0xFF;
                            g = source.get(JAVA_BYTE, off + 1) & 0xFF;
                            r = source.get(JAVA_BYTE, off + 2) & 0xFF;
                            if (useAlphaChannel) {
                                a = source.get(JAVA_BYTE, off + 3) & 0xFF;
                            }
                        } else {
                            int raw = source.get(LE_INT, off);
                            ChannelMasks m = Objects.requireNonNull(masks);
                            r = m.red().extract(raw);
                            g = m.green().extract(raw);
                            b = m.blue().extract(raw);
                            if (useAlphaChannel && m.alpha().bits() > 0) {
                                a = m.alpha().extract(raw);
                            }
                        }
                    }
                    default -> throw new CorruptImageException("Unsupported BMP bit depth: " + bitCount);
                }

                if (andRowOff >= 0) {
                    int maskByte = source.get(JAVA_BYTE, andRowOff + (x >>> 3)) & 0xFF;
                    int transparentBit = (maskByte >>> (7 - (x & 7))) & 1;
                    a = transparentBit != 0 ? 0 : 255;
                }

                if (premultiply) {
                    r = premultiply(r, a);
                    g = premultiply(g, a);
                    b = premultiply(b, a);
                }

                int dst = x * 4;
                dstRow[dst + redIdx] = (byte) r;
                dstRow[dst + 1] = (byte) g;
                dstRow[dst + blueIdx] = (byte) b;
                dstRow[dst + 3] = (byte) a;
            }
            MemorySegment.copy(dstRow, 0, target, JAVA_BYTE, output.rowOffset(y), dstRow.length);
        }
    }

    /// Initializes the destination buffer to opaque black so skipped RLE delta pixels stay deterministic.
    private static void clearOpaqueBlack(PixelBuffer output, int width, int height) {
        byte[] blackRow = new byte[width * 4];
        for (int i = 3; i < blackRow.length; i += 4) {
            blackRow[i] = (byte) 0xFF;
        }
        MemorySegment target = output.segment();
        for (int y = 0; y < height; y++) {
            MemorySegment.copy(blackRow, 0, target, JAVA_BYTE, output.rowOffset(y), blackRow.length);
        }
    }

    /// Writes a single paletted RLE pixel into the bottom-up output coordinate {@code (x, y)}.
    private static void writeRLEPixel(MemorySegment target, PixelBuffer output, int height,
                                      int x, int y, int rgb, int redIdx, int blueIdx) {
        int dstY = height - 1 - y;
        long off = output.rowOffset(dstY) + x * 4L;
        target.set(JAVA_BYTE, off + redIdx, (byte) ((rgb >>> 16) & 0xFF));
        target.set(JAVA_BYTE, off + 1, (byte) ((rgb >>> 8) & 0xFF));
        target.set(JAVA_BYTE, off + blueIdx, (byte) (rgb & 0xFF));
        target.set(JAVA_BYTE, off + 3, (byte) 0xFF);
    }

    /// Decodes a bottom-up {@code BI_RLE8} stream with strict bounds and padding checks.
    private static void decodeRLE8(MemorySegment source, long offset, long length, int width, int height,
                                   int[] palette, DecodeOptions options, PixelBuffer output) {
        clearOpaqueBlack(output, width, height);
        MemorySegment target = output.segment();
        int redIdx = output.pixelFormat() == PixelFormat.RGBA8_UNORM ? 0 : 2;
        int blueIdx = 2 - redIdx;
        long end = offset + length;
        long pos = offset;
        int x = 0;
        int y = 0;
        int commands = 0;

        while (true) {
            if ((++commands & (RLE_CANCEL_INTERVAL - 1)) == 0) {
                checkCancellation(options);
            }
            if (end - pos < 2) {
                throw new CorruptImageException("Truncated BI_RLE8 command");
            }
            int b0 = source.get(JAVA_BYTE, pos++) & 0xFF;
            int b1 = source.get(JAVA_BYTE, pos++) & 0xFF;
            if (b0 > 0) {
                if (x < 0 || x + b0 > width || y < 0 || y >= height) {
                    throw new CorruptImageException("BI_RLE8 encoded run out of bounds");
                }
                int rgb = palette[b1];
                for (int i = 0; i < b0; i++) {
                    writeRLEPixel(target, output, height, x++, y, rgb, redIdx, blueIdx);
                }
            } else if (b1 == 0) {
                checkCancellation(options);
                x = 0;
                y++;
            } else if (b1 == 1) {
                return;
            } else if (b1 == 2) {
                if (end - pos < 2) {
                    throw new CorruptImageException("Truncated BI_RLE8 delta command");
                }
                int dx = source.get(JAVA_BYTE, pos++) & 0xFF;
                int dy = source.get(JAVA_BYTE, pos++) & 0xFF;
                long nx = (long) x + dx;
                long ny = (long) y + dy;
                if (nx < 0 || nx > width || ny < 0 || ny >= height) {
                    throw new CorruptImageException("BI_RLE8 delta jump out of bounds");
                }
                x = (int) nx;
                y = (int) ny;
            } else {
                int count = b1;
                int padded = count + (count & 1);
                if (x < 0 || x + count > width || y < 0 || y >= height) {
                    throw new CorruptImageException("BI_RLE8 absolute run out of bounds");
                }
                if (end - pos < padded) {
                    throw new CorruptImageException("Truncated BI_RLE8 absolute run");
                }
                for (int i = 0; i < count; i++) {
                    int idx = source.get(JAVA_BYTE, pos + i) & 0xFF;
                    writeRLEPixel(target, output, height, x++, y, palette[idx], redIdx, blueIdx);
                }
                pos += padded;
            }
        }
    }

    /// Decodes a bottom-up {@code BI_RLE4} stream with strict bounds and padding checks.
    private static void decodeRLE4(MemorySegment source, long offset, long length, int width, int height,
                                   int[] palette, DecodeOptions options, PixelBuffer output) {
        clearOpaqueBlack(output, width, height);
        MemorySegment target = output.segment();
        int redIdx = output.pixelFormat() == PixelFormat.RGBA8_UNORM ? 0 : 2;
        int blueIdx = 2 - redIdx;
        long end = offset + length;
        long pos = offset;
        int x = 0;
        int y = 0;
        int commands = 0;

        while (true) {
            if ((++commands & (RLE_CANCEL_INTERVAL - 1)) == 0) {
                checkCancellation(options);
            }
            if (end - pos < 2) {
                throw new CorruptImageException("Truncated BI_RLE4 command");
            }
            int b0 = source.get(JAVA_BYTE, pos++) & 0xFF;
            int b1 = source.get(JAVA_BYTE, pos++) & 0xFF;
            if (b0 > 0) {
                if (x < 0 || x + b0 > width || y < 0 || y >= height) {
                    throw new CorruptImageException("BI_RLE4 encoded run out of bounds");
                }
                int hiRgb = palette[(b1 >>> 4) & 0x0F];
                int loRgb = palette[b1 & 0x0F];
                for (int i = 0; i < b0; i++) {
                    writeRLEPixel(target, output, height, x++, y, (i & 1) == 0 ? hiRgb : loRgb, redIdx, blueIdx);
                }
            } else if (b1 == 0) {
                checkCancellation(options);
                x = 0;
                y++;
            } else if (b1 == 1) {
                return;
            } else if (b1 == 2) {
                if (end - pos < 2) {
                    throw new CorruptImageException("Truncated BI_RLE4 delta command");
                }
                int dx = source.get(JAVA_BYTE, pos++) & 0xFF;
                int dy = source.get(JAVA_BYTE, pos++) & 0xFF;
                long nx = (long) x + dx;
                long ny = (long) y + dy;
                if (nx < 0 || nx > width || ny < 0 || ny >= height) {
                    throw new CorruptImageException("BI_RLE4 delta jump out of bounds");
                }
                x = (int) nx;
                y = (int) ny;
            } else {
                int count = b1;
                int byteCount = (count + 1) / 2;
                int padded = byteCount + (byteCount & 1);
                if (x < 0 || x + count > width || y < 0 || y >= height) {
                    throw new CorruptImageException("BI_RLE4 absolute run out of bounds");
                }
                if (end - pos < padded) {
                    throw new CorruptImageException("Truncated BI_RLE4 absolute run");
                }
                for (int i = 0; i < count; i++) {
                    int packed = source.get(JAVA_BYTE, pos + (i >>> 1)) & 0xFF;
                    int idx = (i & 1) == 0 ? (packed >>> 4) : (packed & 0x0F);
                    writeRLEPixel(target, output, height, x++, y, palette[idx], redIdx, blueIdx);
                }
                pos += padded;
            }
        }
    }

    /// Encodes {@code source} as a headerless DIB payload without closing {@code out}.
    ///
    /// When {@code includeANDMask} is {@code true}, writes a double-height 40-byte
    /// {@code BITMAPINFOHEADER} with 32-bit BGRA bottom-up {@code XOR} pixels followed
    /// by a bottom-up 1-bit {@code AND} mask (bit {@code 1} where alpha is {@code 0}),
    /// suitable for ICO and CUR entries. Otherwise writes 24-bit {@code BI_RGB} for
    /// opaque buffers and 32-bit {@code BITMAPV4HEADER} {@code BI_BITFIELDS} BGRA for
    /// translucent buffers.
    public static void encodeDIB(PixelBuffer source, boolean includeANDMask, OutputStream out) throws IOException {
        Objects.requireNonNull(source);
        Objects.requireNonNull(out);
        validateEncodableFormat(source.pixelFormat());
        boolean write32Bit = includeANDMask || source.alphaMode() != AlphaMode.OPAQUE;
        LEWriter writer = new LEWriter(out);
        writeDIBBody(source, write32Bit, includeANDMask, writer, null);
        writer.flush();
    }

    /// Encodes a complete BMP file (14-byte file header + DIB header + pixel data) to {@code output}.
    static void encodeBMPFile(PixelBuffer source, org.glavo.oruto.image.EncodeOptions options,
                              OutputStream output) throws IOException {
        validateEncodableFormat(source.pixelFormat());
        int width = source.width();
        int height = source.height();
        boolean write32Bit = source.alphaMode() != AlphaMode.OPAQUE;
        int dibHeaderSize = write32Bit ? V4_HEADER_SIZE : INFO_HEADER_SIZE;
        long rowStride = write32Bit ? (long) width * 4L : rowStrideBytes(width, 24);
        long pixelBytes = rowStride * height;
        long bfOffBits = FILE_HEADER_SIZE + dibHeaderSize;
        long bfSize = bfOffBits + pixelBytes;
        if (bfSize > 0xFFFFFFFFL) {
            throw new ImageLimitExceededException("BMP file size exceeds 32-bit limit");
        }
        options.cancellationToken().throwIfCancelled();

        LEWriter writer = new LEWriter(output);
        writer.writeByte('B');
        writer.writeByte('M');
        writer.writeInt((int) bfSize);
        writer.writeShort(0);
        writer.writeShort(0);
        writer.writeInt((int) bfOffBits);
        writeDIBBody(source, write32Bit, false, writer, options);
        writer.flush();
    }

    /// Rejects unsupported source pixel formats before emitting any header bytes.
    private static void validateEncodableFormat(PixelFormat format) {
        switch (format) {
            case RGBA8_UNORM, BGRA8_UNORM, R8_UNORM, RGBA16_UNORM, RGBA16_FLOAT -> {}
        }
    }

    /// Writes the DIB header, bottom-up pixel scanlines, and optional 1-bit {@code AND} mask.
    private static void writeDIBBody(PixelBuffer source, boolean write32Bit, boolean includeANDMask,
                                     LEWriter writer, @Nullable org.glavo.oruto.image.EncodeOptions options)
            throws IOException {
        int width = source.width();
        int height = source.height();
        if (includeANDMask && height > Integer.MAX_VALUE / 2) {
            throw new ImageLimitExceededException("ICO DIB double height overflows integer range");
        }
        long srcRowBytes = source.pixelFormat().minStrideBytes(width);
        if (srcRowBytes > Integer.MAX_VALUE - 8) {
            throw new ImageLimitExceededException("BMP source row exceeds array size");
        }
        int dstRowStride = (int) (write32Bit ? (long) width * 4L : rowStrideBytes(width, 24));
        long xorBytes = (long) dstRowStride * height;
        int andRowStride = includeANDMask ? (int) rowStrideBytes(width, 1) : 0;
        long andBytes = includeANDMask ? (long) andRowStride * height : 0L;
        long totalImageBytes = xorBytes + andBytes;
        int biSizeImage = totalImageBytes <= 0xFFFFFFFFL ? (int) totalImageBytes : 0;

        if (includeANDMask) {
            writeInfoHeader(writer, width, height * 2, 32, BI_RGB, biSizeImage, 0, 0);
        } else if (!write32Bit) {
            writeInfoHeader(writer, width, height, 24, BI_RGB, biSizeImage,
                    DEFAULT_PIXELS_PER_METER, DEFAULT_PIXELS_PER_METER);
        } else {
            writeV4Header(writer, width, height, biSizeImage, source.colorSpace() == ColorSpace.LINEAR_SRGB);
        }

        byte[] srcRow = new byte[(int) srcRowBytes];
        byte[] dstRow = new byte[dstRowStride];
        MemorySegment storage = source.segment();
        boolean convertLinearToSRGB = source.pixelFormat() == PixelFormat.RGBA16_FLOAT
                && source.colorSpace() == ColorSpace.EXTENDED_LINEAR_SRGB;

        // First pass: bottom-up pixel scanlines.
        for (int y = height - 1; y >= 0; y--) {
            if (options != null) {
                options.cancellationToken().throwIfCancelled();
            }
            MemorySegment.copy(storage, JAVA_BYTE, source.rowOffset(y), srcRow, 0, srcRow.length);
            if (write32Bit) {
                convertRowToBGRA(srcRow, width, source.pixelFormat(), source.alphaMode(),
                        convertLinearToSRGB, dstRow);
            } else {
                convertRowToBGR(srcRow, width, source.pixelFormat(), source.alphaMode(),
                        convertLinearToSRGB, dstRow);
            }
            writer.writeBytes(dstRow, 0, dstRow.length);
        }

        // Second pass for ICO/CUR: bottom-up 1-bit AND transparency mask (1 = transparent, 0 = opaque).
        if (includeANDMask) {
            byte[] andRow = new byte[andRowStride];
            MemorySegment srcRowSeg = MemorySegment.ofArray(srcRow);
            for (int y = height - 1; y >= 0; y--) {
                if (options != null) {
                    options.cancellationToken().throwIfCancelled();
                }
                MemorySegment.copy(storage, JAVA_BYTE, source.rowOffset(y), srcRow, 0, srcRow.length);
                java.util.Arrays.fill(andRow, (byte) 0);
                for (int x = 0; x < width; x++) {
                    if (readAlphaByte(srcRow, srcRowSeg, x, source.pixelFormat(), source.alphaMode()) == 0) {
                        andRow[x >>> 3] |= (byte) (0x80 >>> (x & 7));
                    }
                }
                writer.writeBytes(andRow, 0, andRow.length);
            }
        }
    }

    /// Writes a 40-byte {@code BITMAPINFOHEADER}.
    private static void writeInfoHeader(LEWriter writer, int width, int height, int bitCount,
                                        int compression, int imageSize, int xPpm, int yPpm) throws IOException {
        writer.writeInt(INFO_HEADER_SIZE);
        writer.writeInt(width);
        writer.writeInt(height);
        writer.writeShort(1);
        writer.writeShort(bitCount);
        writer.writeInt(compression);
        writer.writeInt(imageSize);
        writer.writeInt(xPpm);
        writer.writeInt(yPpm);
        writer.writeInt(0);
        writer.writeInt(0);
    }

    /// Writes a 108-byte {@code BITMAPV4HEADER} describing 32-bit BGRA {@code BI_BITFIELDS} pixels.
    private static void writeV4Header(LEWriter writer, int width, int height, int imageSize,
                                      boolean linearSRGB) throws IOException {
        writer.writeInt(V4_HEADER_SIZE);
        writer.writeInt(width);
        writer.writeInt(height);
        writer.writeShort(1);
        writer.writeShort(32);
        writer.writeInt(BI_BITFIELDS);
        writer.writeInt(imageSize);
        writer.writeInt(DEFAULT_PIXELS_PER_METER);
        writer.writeInt(DEFAULT_PIXELS_PER_METER);
        writer.writeInt(0);
        writer.writeInt(0);
        writer.writeInt(BGRA_RED_MASK);
        writer.writeInt(BGRA_GREEN_MASK);
        writer.writeInt(BGRA_BLUE_MASK);
        writer.writeInt(BGRA_ALPHA_MASK);
        writer.writeInt(linearSRGB ? LCS_CALIBRATED_RGB : LCS_SRGB);
        // Zero CIEXYZTRIPLE endpoints (36 bytes = 9 ints).
        for (int i = 0; i < 9; i++) {
            writer.writeInt(0);
        }
        int gamma = linearSRGB ? GAMMA_ONE_FIXED : 0;
        writer.writeInt(gamma);
        writer.writeInt(gamma);
        writer.writeInt(gamma);
    }

    /// Converts one source row to tightly packed 32-bit straight BGRA bytes.
    private static void convertRowToBGRA(byte[] src, int width, PixelFormat format, AlphaMode alphaMode,
                                         boolean convertLinearToSRGB, byte[] dst) {
        MemorySegment srcSeg = MemorySegment.ofArray(src);
        boolean opaque = alphaMode == AlphaMode.OPAQUE;
        boolean premultiplied = alphaMode == AlphaMode.PREMULTIPLIED;
        for (int x = 0; x < width; x++) {
            int r = 0;
            int g = 0;
            int b = 0;
            int a = 0;
            switch (format) {
                case RGBA8_UNORM -> {
                    int i = x * 4;
                    r = src[i] & 0xFF;
                    g = src[i + 1] & 0xFF;
                    b = src[i + 2] & 0xFF;
                    a = opaque ? 255 : (src[i + 3] & 0xFF);
                    if (premultiplied) {
                        r = unpremultiply(r, a);
                        g = unpremultiply(g, a);
                        b = unpremultiply(b, a);
                    }
                }
                case BGRA8_UNORM -> {
                    int i = x * 4;
                    b = src[i] & 0xFF;
                    g = src[i + 1] & 0xFF;
                    r = src[i + 2] & 0xFF;
                    a = opaque ? 255 : (src[i + 3] & 0xFF);
                    if (premultiplied) {
                        r = unpremultiply(r, a);
                        g = unpremultiply(g, a);
                        b = unpremultiply(b, a);
                    }
                }
                case R8_UNORM -> {
                    int v = src[x] & 0xFF;
                    r = v;
                    g = v;
                    b = v;
                    a = 255;
                }
                case RGBA16_UNORM -> {
                    long i = x * 8L;
                    r = unorm16ToByte(Short.toUnsignedInt(srcSeg.get(JAVA_SHORT_UNALIGNED, i)));
                    g = unorm16ToByte(Short.toUnsignedInt(srcSeg.get(JAVA_SHORT_UNALIGNED, i + 2)));
                    b = unorm16ToByte(Short.toUnsignedInt(srcSeg.get(JAVA_SHORT_UNALIGNED, i + 4)));
                    a = opaque ? 255 : unorm16ToByte(Short.toUnsignedInt(srcSeg.get(JAVA_SHORT_UNALIGNED, i + 6)));
                    if (premultiplied) {
                        r = unpremultiply(r, a);
                        g = unpremultiply(g, a);
                        b = unpremultiply(b, a);
                    }
                }
                case RGBA16_FLOAT -> {
                    long i = x * 8L;
                    float rf = Float.float16ToFloat(srcSeg.get(JAVA_SHORT_UNALIGNED, i));
                    float gf = Float.float16ToFloat(srcSeg.get(JAVA_SHORT_UNALIGNED, i + 2));
                    float bf = Float.float16ToFloat(srcSeg.get(JAVA_SHORT_UNALIGNED, i + 4));
                    float af = opaque ? 1.0f : clamp01(Float.float16ToFloat(srcSeg.get(JAVA_SHORT_UNALIGNED, i + 6)));
                    if (premultiplied) {
                        if (af == 0.0f) {
                            rf = 0.0f;
                            gf = 0.0f;
                            bf = 0.0f;
                        } else {
                            rf /= af;
                            gf /= af;
                            bf /= af;
                        }
                    }
                    rf = clamp01(rf);
                    gf = clamp01(gf);
                    bf = clamp01(bf);
                    if (convertLinearToSRGB) {
                        rf = linearToSRGB(rf);
                        gf = linearToSRGB(gf);
                        bf = linearToSRGB(bf);
                    }
                    r = Math.round(rf * 255.0f);
                    g = Math.round(gf * 255.0f);
                    b = Math.round(bf * 255.0f);
                    a = Math.round(af * 255.0f);
                }
            }
            int o = x * 4;
            dst[o] = (byte) b;
            dst[o + 1] = (byte) g;
            dst[o + 2] = (byte) r;
            dst[o + 3] = (byte) a;
        }
    }

    /// Converts one source row to 4-byte-padded 24-bit BGR bytes.
    private static void convertRowToBGR(byte[] src, int width, PixelFormat format, AlphaMode alphaMode,
                                        boolean convertLinearToSRGB, byte[] dst) {
        MemorySegment srcSeg = MemorySegment.ofArray(src);
        for (int x = 0; x < width; x++) {
            int r = 0;
            int g = 0;
            int b = 0;
            switch (format) {
                case RGBA8_UNORM -> {
                    int i = x * 4;
                    r = src[i] & 0xFF;
                    g = src[i + 1] & 0xFF;
                    b = src[i + 2] & 0xFF;
                }
                case BGRA8_UNORM -> {
                    int i = x * 4;
                    b = src[i] & 0xFF;
                    g = src[i + 1] & 0xFF;
                    r = src[i + 2] & 0xFF;
                }
                case R8_UNORM -> {
                    int v = src[x] & 0xFF;
                    r = v;
                    g = v;
                    b = v;
                }
                case RGBA16_UNORM -> {
                    long i = x * 8L;
                    r = unorm16ToByte(Short.toUnsignedInt(srcSeg.get(JAVA_SHORT_UNALIGNED, i)));
                    g = unorm16ToByte(Short.toUnsignedInt(srcSeg.get(JAVA_SHORT_UNALIGNED, i + 2)));
                    b = unorm16ToByte(Short.toUnsignedInt(srcSeg.get(JAVA_SHORT_UNALIGNED, i + 4)));
                }
                case RGBA16_FLOAT -> {
                    long i = x * 8L;
                    float rf = clamp01(Float.float16ToFloat(srcSeg.get(JAVA_SHORT_UNALIGNED, i)));
                    float gf = clamp01(Float.float16ToFloat(srcSeg.get(JAVA_SHORT_UNALIGNED, i + 2)));
                    float bf = clamp01(Float.float16ToFloat(srcSeg.get(JAVA_SHORT_UNALIGNED, i + 4)));
                    if (convertLinearToSRGB) {
                        rf = linearToSRGB(rf);
                        gf = linearToSRGB(gf);
                        bf = linearToSRGB(bf);
                    }
                    r = Math.round(rf * 255.0f);
                    g = Math.round(gf * 255.0f);
                    b = Math.round(bf * 255.0f);
                }
            }
            int o = x * 3;
            dst[o] = (byte) b;
            dst[o + 1] = (byte) g;
            dst[o + 2] = (byte) r;
        }
        // Zero trailing alignment bytes deterministically.
        for (int i = width * 3; i < dst.length; i++) {
            dst[i] = 0;
        }
    }

    /// Reads the quantized 8-bit alpha value for a single pixel in a staged source row.
    private static int readAlphaByte(byte[] src, MemorySegment srcSeg, int x,
                                     PixelFormat format, AlphaMode alphaMode) {
        if (alphaMode == AlphaMode.OPAQUE) {
            return 255;
        }
        return switch (format) {
            case RGBA8_UNORM, BGRA8_UNORM -> src[x * 4 + 3] & 0xFF;
            case R8_UNORM -> 255;
            case RGBA16_UNORM -> unorm16ToByte(Short.toUnsignedInt(
                    srcSeg.get(JAVA_SHORT_UNALIGNED, x * 8L + 6)));
            case RGBA16_FLOAT -> Math.round(clamp01(Float.float16ToFloat(
                    srcSeg.get(JAVA_SHORT_UNALIGNED, x * 8L + 6))) * 255.0f);
        };
    }

    /// Premultiplies an 8-bit channel by an 8-bit alpha with nearest rounding.
    private static int premultiply(int channel, int alpha) {
        return (channel * alpha + 127) / 255;
    }

    /// Recovers a straight 8-bit channel from premultiplied data, yielding {@code 0} at zero alpha.
    private static int unpremultiply(int channel, int alpha) {
        return alpha == 0 ? 0 : Math.min(255, (channel * 255 + alpha / 2) / alpha);
    }

    /// Rounds an unsigned 16-bit normalized value `[0..65535]` to `[0..255]`.
    private static int unorm16ToByte(int value) {
        return (value + 128) / 257;
    }

    /// Clamps a float to `[0.0f, 1.0f]`, mapping {@code NaN} to {@code 0.0f}.
    private static float clamp01(float value) {
        if (!(value > 0.0f)) {
            return 0.0f;
        }
        return Math.min(value, 1.0f);
    }

    /// Applies the IEC 61966-2-1 linear-to-sRGB transfer function to a unit-range value.
    private static float linearToSRGB(float linear) {
        return linear <= 0.0031308f
                ? linear * 12.92f
                : 1.055f * (float) Math.pow(linear, 1.0 / 2.4) - 0.055f;
    }
}
