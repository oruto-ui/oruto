package org.glavo.oruto.image.hdr;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.color.CICP;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.hdr.internal.HDRColor;
import org.glavo.oruto.image.hdr.internal.HDRHeader;
import org.glavo.oruto.image.hdr.internal.HDRReader;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;

/// Single-frame Radiance HDR (RGBE and CIE XYZE) decoder producing native {@link PixelFormat#RGBA16_FLOAT}
/// output in {@link ColorSpace#EXTENDED_LINEAR_SRGB} by default.
@NotNullByDefault
public final class HDRImageDecoder implements ImageDecoder {
    /// Shared stateless decoder instance.
    public static final HDRImageDecoder INSTANCE = new HDRImageDecoder();

    /// Color metadata for decoded linear HDR pixels.
    private static final ImageColorInfo EXTENDED_LINEAR_SRGB_INFO =
            new ImageColorInfo(ColorSpace.EXTENDED_LINEAR_SRGB, CICP.LINEAR_SRGB, null, false, null);

    /// Creates a stateless Radiance HDR decoder.
    public HDRImageDecoder() {}

    /// Identifies the Radiance HDR format.
    @Override
    public ImageFormat format() {
        return ImageFormat.HDR;
    }

    /// Radiance HDR decodes whole frames without optional native capabilities.
    @Override
    public @Unmodifiable Set<CodecCapability> capabilities() {
        return Set.of();
    }

    /// Maximum prefix size needed to match {@code #?RADIANCE} (10 bytes) or {@code #?RGBE} (6 bytes).
    @Override
    public int maxSignatureBytes() {
        return 10;
    }

    /// Tests whether {@code prefix} begins with {@code #?RADIANCE} or {@code #?RGBE}.
    @Override
    public boolean matchesSignature(MemorySegment prefix) {
        return HDRHeader.matchesSignature(prefix);
    }

    /// Parses the Radiance HDR header and resolution line without allocating pixel storage.
    @Override
    public ImageHeader readHeader(MemorySegment source) {
        return toImageHeader(HDRHeader.parse(source));
    }

    /// Converts parsed HDR header fields into public {@link ImageHeader} metadata.
    private static ImageHeader toImageHeader(HDRHeader hdr) {
        return new ImageHeader(
                ImageFormat.HDR,
                ContainerKind.SINGLE,
                hdr.width(),
                hdr.height(),
                PixelFormat.RGBA16_FLOAT,
                AlphaMode.OPAQUE,
                hdr.orientation(),
                EXTENDED_LINEAR_SRGB_INFO,
                1,
                0,
                List.of(),
                List.of()
        );
    }

    /// Validates decode limits and cancellation before creating an independent decode session.
    @Override
    public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
        checkCancellation(options);
        var hdr = HDRHeader.parse(source);
        var header = toImageHeader(hdr);

        if (hdr.width() > options.maxDimension() || hdr.height() > options.maxDimension()) {
            throw new ImageLimitExceededException("HDR image exceeds maximum dimension");
        }

        boolean applyOrientation = options.applyOrientation();
        int outWidth = applyOrientation ? header.displayWidth() : header.width();
        int outHeight = applyOrientation ? header.displayHeight() : header.height();

        var requestedFormat = options.preferredPixelFormat();
        var outFormat = requestedFormat == null ? PixelFormat.RGBA16_FLOAT : requestedFormat;
        var outColorSpace = switch (outFormat) {
            case RGBA16_FLOAT -> ColorSpace.EXTENDED_LINEAR_SRGB;
            case RGBA8_UNORM, BGRA8_UNORM -> ColorSpace.SRGB;
            default -> throw new UnsupportedImageFormatException(
                    "HDR supports RGBA16_FLOAT, RGBA8_UNORM, or BGRA8_UNORM output");
        };
        var outAlpha = options.preferredAlphaMode() == null ? AlphaMode.OPAQUE : options.preferredAlphaMode();

        long naturalStride = PixelFormat.RGBA16_FLOAT.minStrideBytes(hdr.width());
        if (hdr.height() > options.maxPixelBytes() / naturalStride) {
            throw new ImageLimitExceededException("HDR image exceeds decode pixel budget");
        }
        long outputStride = options.allocator().minStrideBytes(outWidth, outFormat);
        if (outHeight > options.maxPixelBytes() / outputStride) {
            throw new ImageLimitExceededException("HDR output exceeds decode pixel budget");
        }

        return new Session(source.asReadOnly(), hdr, header, options, outWidth, outHeight, outFormat,
                outAlpha, outColorSpace, applyOrientation);
    }

    /// Throws {@link ImageDecodeCancelledException} if cooperative cancellation was requested.
    private static void checkCancellation(DecodeOptions options) {
        if (options.cancellationToken().isCancelled()) {
            throw new ImageDecodeCancelledException("HDR decode cancelled");
        }
    }

    /// Independent decode cursor over a borrowed read-only Radiance HDR segment.
    @NotNullByDefault
    private static final class Session implements ImageDecodeSession {
        /// Encoded data, cleared on close.
        private @Nullable MemorySegment source;
        /// Parsed HDR header and pixel-data offset.
        private final HDRHeader hdr;
        /// Public metadata snapshot.
        private final ImageHeader header;
        /// Decode limits and cancellation policy.
        private final DecodeOptions options;
        /// Output pixel width.
        private final int outWidth;
        /// Output pixel height.
        private final int outHeight;
        /// Output pixel layout.
        private final PixelFormat outFormat;
        /// Output alpha convention.
        private final AlphaMode outAlpha;
        /// Output color space.
        private final ColorSpace outColorSpace;
        /// Whether to normalize scanlines to canonical top-down left-to-right display order.
        private final boolean applyOrientation;
        /// Sequential cursor state.
        private boolean consumed;

        /// Creates a session positioned before frame zero.
        private Session(MemorySegment source, HDRHeader hdr, ImageHeader header, DecodeOptions options,
                        int outWidth, int outHeight, PixelFormat outFormat, AlphaMode outAlpha,
                        ColorSpace outColorSpace, boolean applyOrientation) {
            this.source = source;
            this.hdr = hdr;
            this.header = header;
            this.options = options;
            this.outWidth = outWidth;
            this.outHeight = outHeight;
            this.outFormat = outFormat;
            this.outAlpha = outAlpha;
            this.outColorSpace = outColorSpace;
            this.applyOrientation = applyOrientation;
        }

        /// Returns validated image metadata.
        @Override
        public ImageHeader header() {
            return header;
        }

        /// Returns the live input segment or throws {@link IllegalStateException} after close.
        private MemorySegment input() {
            if (source == null) {
                throw new IllegalStateException("HDR session closed");
            }
            return source;
        }

        /// Returns the single HDR frame once per reset.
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

        /// Decodes frame zero independently of the sequential cursor.
        @Override
        public ImageFrame decodeFrame(int index) {
            if (index != 0) {
                throw new IndexOutOfBoundsException(index);
            }
            var data = input();
            checkCancellation(options);
            var pixels = options.allocator().allocate(outWidth, outHeight, outFormat, outAlpha, outColorSpace);
            try {
                if (pixels.byteSize() > options.maxPixelBytes()) {
                    throw new ImageLimitExceededException("Padded buffer exceeds decode budget");
                }
                if (pixels.width() != outWidth || pixels.height() != outHeight
                        || pixels.pixelFormat() != outFormat || pixels.alphaMode() != outAlpha
                        || pixels.colorSpace() != outColorSpace || pixels.segment().isReadOnly()) {
                    throw new IllegalArgumentException("Allocator returned incompatible pixels");
                }
                decodePixels(data, pixels);
                return new ImageFrame(pixels, 0, 0);
            } catch (RuntimeException | Error failure) {
                pixels.close();
                throw failure;
            }
        }

        /// Decodes all Radiance scanlines into {@code pixels}.
        private void decodePixels(MemorySegment data, PixelBuffer pixels) {
            int width = hdr.width();
            int height = hdr.height();
            boolean isXYZE = hdr.isXYZE();
            double invExposure = 1.0 / hdr.exposure();
            var orientation = applyOrientation ? hdr.orientation() : ImageOrientation.NORMAL;
            var reader = new HDRReader(data, hdr.dataOffset());
            var target = pixels.segment();
            int bpp = outFormat.bytesPerPixel();

            byte[] rCh = new byte[width];
            byte[] gCh = new byte[width];
            byte[] bCh = new byte[width];
            byte[] eCh = new byte[width];
            byte[][] channels = {rCh, gCh, bCh, eCh};

            for (int sy = 0; sy < height; sy++) {
                checkCancellation(options);
                readScanline(reader, width, channels);
                writeScanline(target, pixels, sy, width, rCh, gCh, bCh, eCh, isXYZE, invExposure,
                        orientation, bpp);
            }
        }

        /// Decodes one scanline using adaptive new RLE, legacy flat RLE, or uncompressed RGBE.
        private static void readScanline(HDRReader reader, int width, byte[][] channels) {
            int b0 = reader.readByte();
            int b1 = reader.readByte();
            int b2 = reader.readByte();
            int b3 = reader.readByte();

            // Adaptive new RLE: only valid for scanline widths in [8, 32767].
            if (width >= 8 && width <= 32767 && b0 == 2 && b1 == 2 && (b2 & 0x80) == 0) {
                int encodedWidth = (b2 << 8) | b3;
                if (encodedWidth != width) {
                    throw new CorruptImageException("Invalid HDR RLE scanline width: " + encodedWidth);
                }
                for (int c = 0; c < 4; c++) {
                    readAdaptiveRLEChannel(reader, channels[c], width);
                }
                return;
            }

            // Uncompressed 4-byte RGBE interleaved with optional legacy flat RLE runs.
            byte[] rCh = channels[0];
            byte[] gCh = channels[1];
            byte[] bCh = channels[2];
            byte[] eCh = channels[3];
            int x = 0;
            int rshift = 0;
            byte prevR = 0;
            byte prevG = 0;
            byte prevB = 0;
            byte prevE = 0;

            while (true) {
                if (b0 == 1 && b1 == 1 && b2 == 1) {
                    if (x == 0) {
                        throw new CorruptImageException("HDR legacy RLE run at start of scanline");
                    }
                    if (rshift > 24) {
                        throw new CorruptImageException("HDR legacy RLE run shift overflow");
                    }
                    long count = ((long) b3) << rshift;
                    if (count > width - x) {
                        throw new CorruptImageException("HDR legacy RLE run exceeds scanline width");
                    }
                    int repeat = (int) count;
                    for (int i = 0; i < repeat; i++) {
                        rCh[x] = prevR;
                        gCh[x] = prevG;
                        bCh[x] = prevB;
                        eCh[x] = prevE;
                        x++;
                    }
                    rshift += 8;
                } else {
                    prevR = (byte) b0;
                    prevG = (byte) b1;
                    prevB = (byte) b2;
                    prevE = (byte) b3;
                    rCh[x] = prevR;
                    gCh[x] = prevG;
                    bCh[x] = prevB;
                    eCh[x] = prevE;
                    x++;
                    rshift = 0;
                }
                if (x >= width) {
                    return;
                }
                b0 = reader.readByte();
                b1 = reader.readByte();
                b2 = reader.readByte();
                b3 = reader.readByte();
            }
        }

        /// Decodes one separated channel run from an adaptive new RLE scanline.
        private static void readAdaptiveRLEChannel(HDRReader reader, byte[] channel, int width) {
            int x = 0;
            while (x < width) {
                int code = reader.readByte();
                if (code > 128) {
                    int count = code - 128;
                    if (count > width - x) {
                        throw new CorruptImageException("HDR RLE run exceeds scanline width");
                    }
                    byte value = (byte) reader.readByte();
                    int end = x + count;
                    while (x < end) {
                        channel[x++] = value;
                    }
                } else if (code > 0) {
                    if (code > width - x) {
                        throw new CorruptImageException("HDR RLE literal exceeds scanline width");
                    }
                    reader.readBytes(channel, x, code);
                    x += code;
                } else {
                    throw new CorruptImageException("HDR RLE zero-length chunk");
                }
            }
        }

        /// Converts one decoded RGBE/XYZE scanline into {@code target} applying orientation mapping.
        private void writeScanline(MemorySegment target, PixelBuffer pixels, int sy, int width,
                                   byte[] rCh, byte[] gCh, byte[] bCh, byte[] eCh,
                                   boolean isXYZE, double invExposure,
                                   ImageOrientation orientation, int bpp) {
            for (int sx = 0; sx < width; sx++) {
                int e = eCh[sx] & 0xFF;
                float r;
                float g;
                float b;
                if (e == 0) {
                    r = 0.0f;
                    g = 0.0f;
                    b = 0.0f;
                } else {
                    float scale = (float) (Math.scalb(1.0, e - 136) * invExposure);
                    float c0 = (rCh[sx] & 0xFF) * scale;
                    float c1 = (gCh[sx] & 0xFF) * scale;
                    float c2 = (bCh[sx] & 0xFF) * scale;
                    if (isXYZE) {
                        r = HDRColor.xyzToSRGBRed(c0, c1, c2);
                        g = HDRColor.xyzToSRGBGreen(c0, c1, c2);
                        b = HDRColor.xyzToSRGBBlue(c0, c1, c2);
                    } else {
                        r = c0;
                        g = c1;
                        b = c2;
                    }
                }

                int dx = switch (orientation) {
                    case NORMAL, FLIP_VERTICAL -> sx;
                    case FLIP_HORIZONTAL, ROTATE_180 -> outWidth - 1 - sx;
                    case TRANSPOSE, ROTATE_270_CW -> sy;
                    case ROTATE_90_CW, TRANSVERSE -> outWidth - 1 - sy;
                };
                int dy = switch (orientation) {
                    case NORMAL, FLIP_HORIZONTAL -> sy;
                    case ROTATE_180, FLIP_VERTICAL -> outHeight - 1 - sy;
                    case TRANSPOSE, ROTATE_90_CW -> sx;
                    case TRANSVERSE, ROTATE_270_CW -> outHeight - 1 - sx;
                };

                long offset = pixels.rowOffset(dy) + (long) dx * bpp;
                switch (outFormat) {
                    case RGBA16_FLOAT -> {
                        target.set(JAVA_SHORT_UNALIGNED, offset, HDRColor.toHalf(r));
                        target.set(JAVA_SHORT_UNALIGNED, offset + 2, HDRColor.toHalf(g));
                        target.set(JAVA_SHORT_UNALIGNED, offset + 4, HDRColor.toHalf(b));
                        target.set(JAVA_SHORT_UNALIGNED, offset + 6, HDRColor.HALF_ONE);
                    }
                    case RGBA8_UNORM -> {
                        target.set(JAVA_BYTE, offset, HDRColor.linearToSRGBByte(r));
                        target.set(JAVA_BYTE, offset + 1, HDRColor.linearToSRGBByte(g));
                        target.set(JAVA_BYTE, offset + 2, HDRColor.linearToSRGBByte(b));
                        target.set(JAVA_BYTE, offset + 3, (byte) 0xFF);
                    }
                    case BGRA8_UNORM -> {
                        target.set(JAVA_BYTE, offset, HDRColor.linearToSRGBByte(b));
                        target.set(JAVA_BYTE, offset + 1, HDRColor.linearToSRGBByte(g));
                        target.set(JAVA_BYTE, offset + 2, HDRColor.linearToSRGBByte(r));
                        target.set(JAVA_BYTE, offset + 3, (byte) 0xFF);
                    }
                    default -> throw new AssertionError("Unexpected output format: " + outFormat);
                }
            }
        }

        /// Restarts sequential decoding at frame zero.
        @Override
        public void reset() {
            input();
            consumed = false;
        }

        /// Releases the borrowed input segment reference.
        @Override
        public void close() {
            source = null;
        }
    }
}
