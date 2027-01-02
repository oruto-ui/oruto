package org.glavo.oruto.image.ico;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.ContainerKind;
import org.glavo.oruto.image.CorruptImageException;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageColorInfo;
import org.glavo.oruto.image.ImageDecodeCancelledException;
import org.glavo.oruto.image.ImageEntryHeader;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.ImageFrame;
import org.glavo.oruto.image.ImageHeader;
import org.glavo.oruto.image.ImageLimitExceededException;
import org.glavo.oruto.image.ImageOrientation;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.UnsupportedImageFormatException;
import org.glavo.oruto.image.bmp.BMPDIBCodec;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Shared container parser, PNG codec lookup, and multi-image decode session for ICO and CUR files.
@NotNullByDefault
final class ICOContainer {
    /// Size of the 6-byte {@code ICONDIR} header.
    static final int HEADER_SIZE = 6;
    /// Size of each 16-byte {@code ICONDIRENTRY} record.
    static final int ENTRY_SIZE = 16;
    /// Resource type identifier for Windows ICO icon files.
    static final int TYPE_ICO = 1;
    /// Resource type identifier for Windows CUR cursor files.
    static final int TYPE_CUR = 2;
    /// Maximum supported number of directory entries in an ICO/CUR container.
    static final int MAX_ENTRIES = 256;
    /// Maximum width or height allowed by the ICO/CUR directory format.
    static final int MAX_DIMENSION = 256;
    /// Minimum byte length of an embedded PNG signature plus its {@code IHDR} chunk.
    private static final int PNG_IHDR_MIN_BYTES = 33;
    /// Standard 8-byte PNG magic signature.
    private static final byte @Unmodifiable [] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    /// Unaligned little-endian 16-bit memory layout.
    private static final ValueLayout.OfShort LE_SHORT = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// Unaligned little-endian 32-bit memory layout.
    private static final ValueLayout.OfInt LE_INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// Unaligned big-endian 32-bit memory layout for PNG chunk fields.
    private static final ValueLayout.OfInt BE_INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);

    /// Deterministic ordering matching {@link org.glavo.oruto.image.ImageCodecRegistry}: higher priority first, then ID.
    private static final Comparator<ImageCodecProvider> PROVIDER_ORDER =
            Comparator.comparingInt(ImageCodecProvider::priority).reversed()
                    .thenComparing(ImageCodecProvider::id);

    /// Non-instantiable helper class.
    private ICOContainer() {}

    /// Validated directory entry paired with its payload offset, size, and encoding flavor.
    @NotNullByDefault
    record ParsedEntry(ImageEntryHeader header, long offset, long length, boolean png) {}

    /// Parsed ICO/CUR directory metadata and selected primary entry index.
    @NotNullByDefault
    record ParsedDirectory(
            ImageHeader imageHeader,
            @Unmodifiable List<ParsedEntry> entries,
            int primaryIndex,
            int @Unmodifiable [] frameOrder) {}

    /// Tests whether {@code prefix} matches the 4-byte {@code ICONDIR} header prefix for {@code expectedType}.
    static boolean matchesSignature(MemorySegment prefix, int expectedType) {
        return prefix.byteSize() >= 4
                && (prefix.get(JAVA_BYTE, 0) & 0xFF) == 0
                && (prefix.get(JAVA_BYTE, 1) & 0xFF) == 0
                && (prefix.get(JAVA_BYTE, 2) & 0xFF) == expectedType
                && (prefix.get(JAVA_BYTE, 3) & 0xFF) == 0;
    }

    /// Tests whether {@code payload} starts with the standard 8-byte PNG signature.
    static boolean isPNGPayload(MemorySegment payload) {
        if (payload.byteSize() < PNG_SIGNATURE.length) {
            return false;
        }
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (payload.get(JAVA_BYTE, i) != PNG_SIGNATURE[i]) {
                return false;
            }
        }
        return true;
    }

    /// Parses and validates an {@code ICONDIR} header and all {@code ICONDIRENTRY} records.
    static ParsedDirectory parseDirectory(MemorySegment source, ImageFormat format, int expectedType,
                                          @Nullable DecodeOptions options) {
        if (options != null) {
            checkCancellation(options);
        }
        long sourceSize = source.byteSize();
        if (sourceSize < HEADER_SIZE) {
            throw new CorruptImageException("Truncated " + format.id() + " header");
        }
        int reserved = Short.toUnsignedInt(source.get(LE_SHORT, 0));
        int type = Short.toUnsignedInt(source.get(LE_SHORT, 2));
        int count = Short.toUnsignedInt(source.get(LE_SHORT, 4));
        if (reserved != 0 || type != expectedType) {
            throw new CorruptImageException("Invalid " + format.id() + " header signature");
        }
        if (count == 0 || count > MAX_ENTRIES) {
            throw new CorruptImageException("Invalid " + format.id() + " entry count: " + count);
        }
        if (options != null && count > options.maxFrameCount()) {
            throw new ImageLimitExceededException(
                    format.id() + " entry count " + count + " exceeds limit " + options.maxFrameCount());
        }

        long dirEnd = HEADER_SIZE + (long) count * ENTRY_SIZE;
        if (sourceSize < dirEnd) {
            throw new CorruptImageException("Truncated " + format.id() + " directory table");
        }

        boolean isCUR = expectedType == TYPE_CUR;
        var parsedEntries = new ArrayList<ParsedEntry>(count);
        var entryHeaders = new ArrayList<ImageEntryHeader>(count);
        int primaryIndex = 0;
        long bestArea = -1L;
        int bestBpp = -1;

        for (int i = 0; i < count; i++) {
            if (options != null) {
                checkCancellation(options);
            }
            long entryOff = HEADER_SIZE + (long) i * ENTRY_SIZE;
            int rawWidth = source.get(JAVA_BYTE, entryOff) & 0xFF;
            int rawHeight = source.get(JAVA_BYTE, entryOff + 1) & 0xFF;
            int dirWidth = rawWidth == 0 ? MAX_DIMENSION : rawWidth;
            int dirHeight = rawHeight == 0 ? MAX_DIMENSION : rawHeight;
            int field4 = Short.toUnsignedInt(source.get(LE_SHORT, entryOff + 4));
            int field6 = Short.toUnsignedInt(source.get(LE_SHORT, entryOff + 6));
            long bytesInRes = Integer.toUnsignedLong(source.get(LE_INT, entryOff + 8));
            long imageOffset = Integer.toUnsignedLong(source.get(LE_INT, entryOff + 12));

            if (bytesInRes <= 0 || imageOffset < dirEnd || imageOffset > sourceSize
                    || bytesInRes > sourceSize - imageOffset) {
                throw new CorruptImageException(
                        "Invalid " + format.id() + " entry " + i + " bounds (offset=" + imageOffset
                                + ", length=" + bytesInRes + ")");
            }

            MemorySegment payload = source.asSlice(imageOffset, bytesInRes).asReadOnly();
            boolean png = isPNGPayload(payload);
            int width = dirWidth;
            int height = dirHeight;
            int bitsPerPixel = isCUR ? 32 : (field6 > 0 ? field6 : 32);

            if (png) {
                if (payload.byteSize() >= PNG_IHDR_MIN_BYTES
                        && payload.get(BE_INT, 8) == 13
                        && payload.get(JAVA_BYTE, 12) == 'I'
                        && payload.get(JAVA_BYTE, 13) == 'H'
                        && payload.get(JAVA_BYTE, 14) == 'D'
                        && payload.get(JAVA_BYTE, 15) == 'R') {
                    int ihdrWidth = payload.get(BE_INT, 16);
                    int ihdrHeight = payload.get(BE_INT, 20);
                    int bitDepth = payload.get(JAVA_BYTE, 24) & 0xFF;
                    int colorType = payload.get(JAVA_BYTE, 25) & 0xFF;
                    if (ihdrWidth <= 0 || ihdrHeight <= 0) {
                        throw new CorruptImageException("Invalid embedded PNG dimensions in " + format.id());
                    }
                    width = ihdrWidth;
                    height = ihdrHeight;
                    int peekedBpp = pngBitsPerPixel(colorType, bitDepth);
                    if (peekedBpp > 0) {
                        bitsPerPixel = peekedBpp;
                    }
                }
            } else {
                BMPDIBCodec.DIBHeader dib = BMPDIBCodec.parseHeader(payload);
                if ((dib.height() & 1) != 0 || dib.height() < 2) {
                    throw new CorruptImageException("Invalid ICO/CUR DIB height: " + dib.height());
                }
                int logicalHeight = dib.height() / 2;
                if (dib.width() > 0 && logicalHeight > 0) {
                    width = dib.width();
                    height = logicalHeight;
                }
                if (dib.bitCount() > 0) {
                    bitsPerPixel = dib.bitCount();
                }
            }

            int hotspotX = isCUR ? field4 : -1;
            int hotspotY = isCUR ? field6 : -1;
            ImageEntryHeader entryHeader = new ImageEntryHeader(
                    i, width, height, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT,
                    bitsPerPixel, hotspotX, hotspotY);
            entryHeaders.add(entryHeader);
            parsedEntries.add(new ParsedEntry(entryHeader, imageOffset, bytesInRes, png));

            long area = (long) width * height;
            if (area > bestArea || (area == bestArea && bitsPerPixel > bestBpp)) {
                bestArea = area;
                bestBpp = bitsPerPixel;
                primaryIndex = i;
            }
        }

        // Frame 0 always maps to the primary (largest area, highest bpp) entry so registry.decode matches header.
        int[] frameOrder = new int[count];
        frameOrder[0] = primaryIndex;
        int cursor = 1;
        for (int i = 0; i < count; i++) {
            if (i != primaryIndex) {
                frameOrder[cursor++] = i;
            }
        }

        ImageEntryHeader primary = entryHeaders.get(primaryIndex);
        ImageHeader imageHeader = new ImageHeader(
                format, ContainerKind.MULTI_IMAGE,
                primary.width(), primary.height(),
                PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT,
                ImageOrientation.NORMAL, ImageColorInfo.SRGB,
                count, 0, entryHeaders, List.of());
        return new ParsedDirectory(imageHeader, List.copyOf(parsedEntries), primaryIndex, frameOrder);
    }

    /// Maps a PNG {@code IHDR} color type and bit depth to total bits per pixel, or {@code 0} if unknown.
    private static int pngBitsPerPixel(int colorType, int bitDepth) {
        if (bitDepth <= 0) {
            return 0;
        }
        return switch (colorType) {
            case 0, 3 -> bitDepth;
            case 2 -> bitDepth * 3;
            case 4 -> bitDepth * 2;
            case 6 -> bitDepth * 4;
            default -> 0;
        };
    }

    /// Validates dimension and pixel-byte limits for an entry before allocating destination storage.
    static void validateEntryLimits(ImageEntryHeader entry, DecodeOptions options) {
        int width = entry.width();
        int height = entry.height();
        if (width > options.maxDimension() || height > options.maxDimension()
                || (long) width * height > options.maxPixelBytes() / 4L) {
            throw new ImageLimitExceededException("ICO/CUR entry exceeds decode limits");
        }
    }

    /// Throws {@link ImageDecodeCancelledException} if cooperative cancellation has been requested.
    static void checkCancellation(DecodeOptions options) {
        if (options.cancellationToken().isCancelled()) {
            throw new ImageDecodeCancelledException("ICO/CUR decode cancelled");
        }
    }

    /// Discovers the highest-priority PNG {@link ImageDecoder} via {@link ServiceLoader}.
    static @Nullable ImageDecoder findPNGDecoder() {
        var providers = new ArrayList<ImageCodecProvider>();
        for (ImageCodecProvider provider : ServiceLoader.load(ImageCodecProvider.class)) {
            providers.add(provider);
        }
        providers.sort(PROVIDER_ORDER);
        for (ImageCodecProvider provider : providers) {
            for (ImageDecoder decoder : provider.decoders()) {
                if (decoder.format().equals(ImageFormat.PNG)) {
                    return decoder;
                }
            }
        }
        return null;
    }

    /// Discovers the highest-priority PNG {@link ImageEncoder} via {@link ServiceLoader}.
    static @Nullable ImageEncoder findPNGEncoder() {
        var providers = new ArrayList<ImageCodecProvider>();
        for (ImageCodecProvider provider : ServiceLoader.load(ImageCodecProvider.class)) {
            providers.add(provider);
        }
        providers.sort(PROVIDER_ORDER);
        for (ImageCodecProvider provider : providers) {
            for (ImageEncoder encoder : provider.encoders()) {
                if (encoder.format().equals(ImageFormat.PNG)) {
                    return encoder;
                }
            }
        }
        return null;
    }

    /// Opens a decoding session for either an ICO or CUR container.
    static ImageDecodeSession openSession(MemorySegment source, ImageFormat format, int expectedType,
                                          DecodeOptions options) {
        MemorySegment readOnly = source.asReadOnly();
        ParsedDirectory directory = parseDirectory(readOnly, format, expectedType, options);
        validateEntryLimits(directory.entries().get(directory.primaryIndex()).header(), options);
        return new Session(readOnly, directory, options);
    }

    /// Multi-image decoding session serving directory entries directly and primary-first frames sequentially.
    @NotNullByDefault
    private static final class Session implements ImageDecodeSession {
        /// Borrowed read-only container bytes, cleared on close.
        private @Nullable MemorySegment source;
        /// Validated directory metadata and entry table.
        private final ParsedDirectory directory;
        /// Decoding policy and resource limits.
        private final DecodeOptions options;
        /// Next sequential frame index returned by {@link #decodeNextFrame()}.
        private int nextFrame;

        /// Creates a new session positioned at frame index zero.
        private Session(MemorySegment source, ParsedDirectory directory, DecodeOptions options) {
            this.source = source;
            this.directory = directory;
            this.options = options;
        }

        /// Returns parsed multi-image metadata.
        @Override
        public ImageHeader header() {
            return directory.imageHeader();
        }

        /// Returns live source bytes or throws if the session is closed.
        private MemorySegment input() {
            if (source == null) {
                throw new IllegalStateException("ICO/CUR session closed");
            }
            return source;
        }

        /// Returns the next frame in primary-first order, or {@code null} after the last frame.
        @Override
        public @Nullable ImageFrame decodeNextFrame() {
            input();
            if (nextFrame >= directory.frameOrder().length) {
                return null;
            }
            int frameIndex = nextFrame++;
            return decodeFrame(frameIndex);
        }

        /// Decodes frame {@code index}, mapping index {@code 0} to the primary highest-resolution entry.
        @Override
        public ImageFrame decodeFrame(int index) {
            input();
            Objects.checkIndex(index, directory.frameOrder().length);
            int entryIndex = directory.frameOrder()[index];
            ImageFrame decoded = decodeEntry(entryIndex);
            return decoded.frameIndex() == index
                    ? decoded
                    : new ImageFrame(decoded.pixels(), decoded.durationNanos(), index);
        }

        /// Decodes directory entry {@code index} directly using its native PNG or DIB payload.
        @Override
        public ImageFrame decodeEntry(int index) {
            MemorySegment data = input();
            Objects.checkIndex(index, directory.entries().size());
            checkCancellation(options);
            ParsedEntry entry = directory.entries().get(index);
            validateEntryLimits(entry.header(), options);
            MemorySegment slice = data.asSlice(entry.offset(), entry.length()).asReadOnly();

            PixelBuffer pixels;
            if (entry.png()) {
                ImageDecoder pngDecoder = findPNGDecoder();
                if (pngDecoder == null) {
                    throw new UnsupportedImageFormatException(
                            "PNG codec provider is required to decode PNG-compressed ICO/CUR entries");
                }
                try (ImageDecodeSession pngSession = pngDecoder.open(slice, options)) {
                    ImageFrame frame = pngSession.decodeFrame(0);
                    pixels = frame.pixels();
                }
            } else {
                pixels = BMPDIBCodec.decodeICODIB(slice, options);
            }
            checkCancellation(options);
            return new ImageFrame(pixels, 0, index);
        }

        /// Resets the sequential frame cursor to frame zero.
        @Override
        public void reset() {
            input();
            nextFrame = 0;
        }

        /// Releases the borrowed container reference.
        @Override
        public void close() {
            source = null;
        }
    }
}
