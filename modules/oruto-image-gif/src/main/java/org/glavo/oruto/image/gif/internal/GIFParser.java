package org.glavo.oruto.image.gif.internal;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.ContainerKind;
import org.glavo.oruto.image.CorruptImageException;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageColorInfo;
import org.glavo.oruto.image.ImageDecodeCancelledException;
import org.glavo.oruto.image.ImageEntryHeader;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.ImageHeader;
import org.glavo.oruto.image.ImageLimitExceededException;
import org.glavo.oruto.image.ImageOrientation;
import org.glavo.oruto.image.PixelFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Hardened GIF87a and GIF89a container parser that scans metadata and frame sub-block boundaries
/// without running LZW decompression.
@NotNullByDefault
public final class GIFParser {
    /// Minimum bytes required for the ASCII signature.
    public static final int SIGNATURE_BYTES = 6;
    /// Total bytes for signature plus Logical Screen Descriptor.
    public static final int HEADER_BYTES = 13;
    /// GIF extension introducer byte.
    public static final int EXTENSION_INTRODUCER = 0x21;
    /// GIF graphic control extension label.
    public static final int GCE_LABEL = 0xF9;
    /// GIF application extension label.
    public static final int APP_EXTENSION_LABEL = 0xFF;
    /// GIF comment extension label.
    public static final int COMMENT_LABEL = 0xFE;
    /// GIF plain text extension label.
    public static final int PLAIN_TEXT_LABEL = 0x01;
    /// GIF image descriptor introducer byte.
    public static final int IMAGE_DESCRIPTOR = 0x2C;
    /// GIF stream trailer byte.
    public static final int TRAILER = 0x3B;
    /// Disposal method: unspecified (keep pixels).
    public static final int DISPOSAL_UNSPECIFIED = 0;
    /// Disposal method: do not dispose (keep pixels).
    public static final int DISPOSAL_DO_NOT_DISPOSE = 1;
    /// Disposal method: restore frame sub-rect to transparent background.
    public static final int DISPOSAL_RESTORE_BACKGROUND = 2;
    /// Disposal method: restore frame sub-rect to prior canvas pixels.
    public static final int DISPOSAL_RESTORE_PREVIOUS = 3;
    /// ASCII bytes for {@code "GIF87a"}.
    private static final byte[] SIG_87A = {'G', 'I', 'F', '8', '7', 'a'};
    /// ASCII bytes for {@code "GIF89a"}.
    private static final byte[] SIG_89A = {'G', 'I', 'F', '8', '9', 'a'};
    /// ASCII bytes for {@code "NETSCAPE2.0"}.
    private static final byte[] APP_NETSCAPE = {'N', 'E', 'T', 'S', 'C', 'A', 'P', 'E', '2', '.', '0'};
    /// ASCII bytes for {@code "ANIMEXTS1.0"}.
    private static final byte[] APP_ANIMEXTS = {'A', 'N', 'I', 'M', 'E', 'X', 'T', 'S', '1', '.', '0'};
    /// Nanoseconds per GIF centisecond delay unit (10 ms).
    public static final long NANOS_PER_CENTISECOND = 10_000_000L;

    /// Parsed Logical Screen Descriptor and optional Global Color Table.
    @NotNullByDefault
    public record ScreenDescriptor(
            int canvasWidth,
            int canvasHeight,
            boolean hasGlobalColorTable,
            int globalColorTableSize,
            int backgroundColorIndex,
            int @Unmodifiable [] globalColorTable,
            long firstBlockOffset
    ) {}

    /// Parsed Graphic Control Extension state applicable to the following frame.
    @NotNullByDefault
    public record GraphicControl(
            int disposalMethod,
            boolean hasTransparency,
            int transparentIndex,
            long durationNanos
    ) {
        /// Default state when no Graphic Control Extension precedes a frame.
        public static final GraphicControl DEFAULT =
                new GraphicControl(DISPOSAL_UNSPECIFIED, false, 0, 0L);
    }

    /// Descriptor for a single scanned GIF image frame without decoded pixels.
    @NotNullByDefault
    public record FrameDescriptor(
            int index,
            int left,
            int top,
            int width,
            int height,
            boolean interlaced,
            int disposalMethod,
            boolean hasTransparency,
            int transparentIndex,
            long durationNanos,
            int lzwMinCodeSize,
            int @Nullable [] localColorTable,
            long dataStartOffset,
            long dataEndOffset
    ) {
        /// Returns the active packed RGBA8 palette (local if present, otherwise global).
        public int[] activePalette(int[] globalColorTable) {
            return localColorTable != null ? localColorTable : globalColorTable;
        }
    }

    /// Complete scanned container metadata and frame directory.
    @NotNullByDefault
    public record Container(
            ScreenDescriptor screen,
            int loopCount,
            @Unmodifiable List<FrameDescriptor> frames,
            ImageHeader header
    ) {}

    /// Static utility methods only.
    private GIFParser() {}

    /// Checks whether {@code prefix} begins with exact ASCII {@code GIF87a} or {@code GIF89a}.
    public static boolean matchesSignature(MemorySegment prefix) {
        if (prefix.byteSize() < SIGNATURE_BYTES) {
            return false;
        }
        return matchesBytes(prefix, 0, SIG_87A) || matchesBytes(prefix, 0, SIG_89A);
    }

    /// Parses the Logical Screen Descriptor and optional Global Color Table at the start of {@code source}.
    /// Returns {@code null} only when {@code allowIncomplete} is true and more bytes are needed.
    public static @Nullable ScreenDescriptor readScreenDescriptor(
            MemorySegment source,
            DecodeOptions options,
            boolean allowIncomplete
    ) {
        long size = source.byteSize();
        if (size < HEADER_BYTES) {
            if (allowIncomplete) {
                return null;
            }
            throw new CorruptImageException("Truncated GIF header");
        }
        if (!matchesSignature(source)) {
            throw new CorruptImageException("Invalid GIF signature");
        }
        int canvasWidth = u16LE(source, 6);
        int canvasHeight = u16LE(source, 8);
        if (canvasWidth <= 0 || canvasHeight <= 0) {
            throw new CorruptImageException("Invalid GIF canvas dimensions: " + canvasWidth + "x" + canvasHeight);
        }
        enforceDimensionAndPixelLimits(canvasWidth, canvasHeight, options, "GIF canvas");

        int packed = u8(source, 10);
        boolean hasGCT = (packed & 0x80) != 0;
        int gctCount = hasGCT ? (1 << ((packed & 0x07) + 1)) : 0;
        int bgIndex = u8(source, 11);
        long gctBytes = (long) gctCount * 3L;
        long firstBlockOffset = HEADER_BYTES + gctBytes;
        if (size < firstBlockOffset) {
            if (allowIncomplete) {
                return null;
            }
            throw new CorruptImageException("Truncated GIF global color table");
        }
        int[] gct = hasGCT ? readColorTable(source, HEADER_BYTES, gctCount) : new int[0];
        return new ScreenDescriptor(canvasWidth, canvasHeight, hasGCT, gctCount, bgIndex, gct, firstBlockOffset);
    }

    /// Scans the complete GIF container without executing LZW decompression.
    public static Container scan(MemorySegment source, DecodeOptions options) {
        checkCancelled(options.cancellationToken());
        ScreenDescriptor screen = readScreenDescriptor(source, options, false);
        if (screen == null) {
            throw new CorruptImageException("Truncated GIF header");
        }
        long pos = screen.firstBlockOffset();
        long size = source.byteSize();
        int loopCount = 1;
        GraphicControl pendingGCE = GraphicControl.DEFAULT;
        var frames = new ArrayList<FrameDescriptor>();

        while (pos < size) {
            checkCancelled(options.cancellationToken());
            int introducer = u8(source, pos++);
            if (introducer == TRAILER) {
                break;
            }
            if (introducer == EXTENSION_INTRODUCER) {
                if (pos >= size) {
                    throw new CorruptImageException("Truncated GIF extension label");
                }
                int label = u8(source, pos++);
                if (label == GCE_LABEL) {
                    var parsed = readGCE(source, pos, false);
                    if (parsed == null) {
                        throw new CorruptImageException("Truncated GIF graphic control extension");
                    }
                    pendingGCE = parsed.control();
                    pos = parsed.nextOffset();
                } else if (label == APP_EXTENSION_LABEL) {
                    var parsed = readApplicationExtension(source, pos, loopCount, false);
                    if (parsed == null) {
                        throw new CorruptImageException("Truncated GIF application extension");
                    }
                    loopCount = parsed.loopCount();
                    pos = parsed.nextOffset();
                } else {
                    // Comment (0xFE), Plain Text (0x01), or unknown extension: skip sub-block chain.
                    long next = skipSubBlocks(source, pos, false);
                    if (next < 0) {
                        throw new CorruptImageException("Truncated GIF extension sub-block");
                    }
                    pos = next;
                }
            } else if (introducer == IMAGE_DESCRIPTOR) {
                if (frames.size() >= options.maxFrameCount()) {
                    throw new ImageLimitExceededException(
                            "GIF frame count exceeds limit of " + options.maxFrameCount());
                }
                var parsed = readFrameDescriptor(source, pos, frames.size(), pendingGCE, options, false);
                if (parsed == null) {
                    throw new CorruptImageException("Truncated GIF frame");
                }
                frames.add(parsed);
                pendingGCE = GraphicControl.DEFAULT;
                pos = parsed.dataEndOffset();
            } else {
                throw new CorruptImageException("Invalid GIF block introducer: 0x" + Integer.toHexString(introducer));
            }
        }

        if (frames.isEmpty()) {
            throw new CorruptImageException("GIF contains no image frames");
        }
        ImageHeader header = buildHeader(screen, loopCount, frames);
        return new Container(screen, loopCount, List.copyOf(frames), header);
    }

    /// Result of parsing a Graphic Control Extension.
    @NotNullByDefault
    public record GCEParseResult(GraphicControl control, long nextOffset) {}

    /// Parses a Graphic Control Extension starting at the sub-block length byte.
    /// Returns {@code null} only when {@code allowIncomplete} is true and bytes are missing.
    public static @Nullable GCEParseResult readGCE(MemorySegment source, long pos, boolean allowIncomplete) {
        long size = source.byteSize();
        if (pos >= size) {
            if (allowIncomplete) return null;
            throw new CorruptImageException("Truncated GIF graphic control extension");
        }
        int blockSize = u8(source, pos++);
        if (blockSize != 4) {
            throw new CorruptImageException("Invalid GIF graphic control extension size: " + blockSize);
        }
        if (pos + 5 > size) {
            if (allowIncomplete) return null;
            throw new CorruptImageException("Truncated GIF graphic control extension payload");
        }
        int packed = u8(source, pos);
        int delayCentiseconds = u16LE(source, pos + 1);
        int transparentIndex = u8(source, pos + 3);
        int terminator = u8(source, pos + 4);
        if (terminator != 0) {
            throw new CorruptImageException("Missing GIF graphic control extension terminator");
        }
        int disposal = (packed >> 2) & 0x07;
        boolean hasTransparency = (packed & 0x01) != 0;
        long durationNanos = (long) delayCentiseconds * NANOS_PER_CENTISECOND;
        return new GCEParseResult(
                new GraphicControl(disposal, hasTransparency, transparentIndex, durationNanos),
                pos + 5
        );
    }

    /// Result of parsing an Application Extension.
    @NotNullByDefault
    public record AppExtensionResult(int loopCount, long nextOffset) {}

    /// Parses an Application Extension starting at the first sub-block length byte, extracting
    /// {@code NETSCAPE2.0} or {@code ANIMEXTS1.0} loop counts when present.
    public static @Nullable AppExtensionResult readApplicationExtension(
            MemorySegment source,
            long pos,
            int currentLoopCount,
            boolean allowIncomplete
    ) {
        long size = source.byteSize();
        if (pos >= size) {
            if (allowIncomplete) return null;
            throw new CorruptImageException("Truncated GIF application extension");
        }
        int appBlockSize = u8(source, pos++);
        if (appBlockSize == 0) {
            return new AppExtensionResult(currentLoopCount, pos);
        }
        if (pos + appBlockSize > size) {
            if (allowIncomplete) return null;
            throw new CorruptImageException("Truncated GIF application extension header");
        }
        boolean isLoopExt = appBlockSize == 11
                && (matchesBytes(source, pos, APP_NETSCAPE) || matchesBytes(source, pos, APP_ANIMEXTS));
        pos += appBlockSize;
        int loopCount = currentLoopCount;

        while (true) {
            if (pos >= size) {
                if (allowIncomplete) return null;
                throw new CorruptImageException("Truncated GIF application extension sub-block");
            }
            int subLen = u8(source, pos++);
            if (subLen == 0) {
                return new AppExtensionResult(loopCount, pos);
            }
            if (pos + subLen > size) {
                if (allowIncomplete) return null;
                throw new CorruptImageException("Truncated GIF application extension sub-block data");
            }
            if (isLoopExt && subLen == 3 && u8(source, pos) == 0x01) {
                loopCount = u16LE(source, pos + 1);
            }
            pos += subLen;
        }
    }

    /// Parses an Image Descriptor, optional Local Color Table, LZW minimum code size, and sub-block bounds.
    /// Returns {@code null} only when {@code allowIncomplete} is true and bytes are missing.
    public static @Nullable FrameDescriptor readFrameDescriptor(
            MemorySegment source,
            long pos,
            int frameIndex,
            GraphicControl gce,
            DecodeOptions options,
            boolean allowIncomplete
    ) {
        long size = source.byteSize();
        if (pos + 9 > size) {
            if (allowIncomplete) return null;
            throw new CorruptImageException("Truncated GIF image descriptor");
        }
        int left = u16LE(source, pos);
        int top = u16LE(source, pos + 2);
        int width = u16LE(source, pos + 4);
        int height = u16LE(source, pos + 6);
        int packed = u8(source, pos + 8);
        pos += 9;

        if (width <= 0 || height <= 0) {
            throw new CorruptImageException("Invalid GIF frame dimensions: " + width + "x" + height);
        }
        enforceDimensionAndPixelLimits(width, height, options, "GIF frame");

        boolean hasLCT = (packed & 0x80) != 0;
        boolean interlaced = (packed & 0x40) != 0;
        int lctCount = hasLCT ? (1 << ((packed & 0x07) + 1)) : 0;
        long lctBytes = (long) lctCount * 3L;
        if (pos + lctBytes + 1 > size) {
            if (allowIncomplete) return null;
            throw new CorruptImageException("Truncated GIF local color table or LZW header");
        }
        int @Nullable [] lct = hasLCT ? readColorTable(source, pos, lctCount) : null;
        pos += lctBytes;

        int lzwMinCodeSize = u8(source, pos++);
        if (lzwMinCodeSize < 2 || lzwMinCodeSize > 8) {
            throw new CorruptImageException("Invalid GIF LZW minimum code size: " + lzwMinCodeSize);
        }

        long dataStart = pos;
        long dataEnd = skipSubBlocks(source, dataStart, allowIncomplete);
        if (dataEnd < 0) {
            return null;
        }
        return new FrameDescriptor(
                frameIndex, left, top, width, height, interlaced,
                gce.disposalMethod(), gce.hasTransparency(), gce.transparentIndex(),
                gce.durationNanos(), lzwMinCodeSize, lct, dataStart, dataEnd
        );
    }

    /// Walks a GIF sub-block chain starting at the first sub-block length byte.
    /// Returns the offset immediately after the terminating {@code 0x00} byte, or {@code -1} when
    /// {@code allowIncomplete} is true and the stream ends prematurely.
    public static long skipSubBlocks(MemorySegment source, long pos, boolean allowIncomplete) {
        long size = source.byteSize();
        while (true) {
            if (pos >= size) {
                if (allowIncomplete) return -1L;
                throw new CorruptImageException("Unterminated GIF sub-block chain");
            }
            int blockSize = u8(source, pos++);
            if (blockSize == 0) {
                return pos;
            }
            if (pos + blockSize > size) {
                if (allowIncomplete) return -1L;
                throw new CorruptImageException("Truncated GIF sub-block payload");
            }
            pos += blockSize;
        }
    }

    /// Builds an {@link ImageHeader} snapshot from scanned screen metadata and frame directory.
    public static ImageHeader buildHeader(
            ScreenDescriptor screen,
            int loopCount,
            List<FrameDescriptor> frames
    ) {
        boolean anyTransparency = false;
        boolean anyRestoreBackground = false;
        var entries = new ArrayList<ImageEntryHeader>(frames.size());
        for (int i = 0; i < frames.size(); i++) {
            var frame = frames.get(i);
            if (frame.hasTransparency()) {
                anyTransparency = true;
            }
            if (i + 1 < frames.size() && frame.disposalMethod() == DISPOSAL_RESTORE_BACKGROUND) {
                anyRestoreBackground = true;
            }
            AlphaMode frameAlpha = frame.hasTransparency() ? AlphaMode.STRAIGHT : AlphaMode.OPAQUE;
            int bits = frame.localColorTable() != null
                    ? bitsForPaletteLength(frame.localColorTable().length)
                    : (screen.hasGlobalColorTable() ? bitsForPaletteLength(screen.globalColorTableSize()) : 8);
            entries.add(new ImageEntryHeader(
                    frame.index(), frame.width(), frame.height(), PixelFormat.RGBA8_UNORM, frameAlpha, bits));
        }
        var first = frames.getFirst();
        boolean fullCover = first.left() == 0 && first.top() == 0
                && first.width() == screen.canvasWidth() && first.height() == screen.canvasHeight();
        AlphaMode headerAlpha = (!anyTransparency && !anyRestoreBackground && fullCover)
                ? AlphaMode.OPAQUE : AlphaMode.STRAIGHT;
        ContainerKind kind = frames.size() > 1 ? ContainerKind.ANIMATED : ContainerKind.SINGLE;
        return new ImageHeader(
                ImageFormat.GIF,
                kind,
                screen.canvasWidth(),
                screen.canvasHeight(),
                PixelFormat.RGBA8_UNORM,
                headerAlpha,
                ImageOrientation.NORMAL,
                ImageColorInfo.SRGB,
                frames.size(),
                loopCount,
                List.copyOf(entries),
                List.of()
        );
    }

    /// Returns bit depth (1..8) representing a palette length.
    private static int bitsForPaletteLength(int length) {
        int bits = 1;
        while ((1 << bits) < length && bits < 8) {
            bits++;
        }
        return bits;
    }

    /// Validates dimension and RGBA8 byte-size limits without integer overflow.
    private static void enforceDimensionAndPixelLimits(int width, int height, DecodeOptions options, String label) {
        if (width > options.maxDimension() || height > options.maxDimension()) {
            throw new ImageLimitExceededException(
                    label + " dimensions " + width + "x" + height
                            + " exceed limit of " + options.maxDimension());
        }
        long pixels = (long) width * (long) height;
        if (pixels > Long.MAX_VALUE / 4L) {
            throw new ImageLimitExceededException(label + " byte size overflows");
        }
        long rgbaBytes = pixels * 4L;
        if (rgbaBytes > options.maxPixelBytes()) {
            throw new ImageLimitExceededException(
                    label + " pixel buffer size " + rgbaBytes
                            + " exceeds limit of " + options.maxPixelBytes() + " bytes");
        }
    }

    /// Converts packed 24-bit RGB table entries into packed {@code 0xRRGGBBAA} opaque ints.
    private static int[] readColorTable(MemorySegment source, long offset, int count) {
        int[] palette = new int[count];
        long pos = offset;
        for (int i = 0; i < count; i++) {
            int r = u8(source, pos);
            int g = u8(source, pos + 1);
            int b = u8(source, pos + 2);
            pos += 3;
            palette[i] = (r << 24) | (g << 16) | (b << 8) | 0xFF;
        }
        return palette;
    }

    /// Reads an unsigned byte from {@code source}.
    static int u8(MemorySegment source, long offset) {
        return source.get(JAVA_BYTE, offset) & 0xFF;
    }

    /// Reads an unsigned 16-bit little-endian integer from {@code source}.
    private static int u16LE(MemorySegment source, long offset) {
        return u8(source, offset) | (u8(source, offset + 1) << 8);
    }

    /// Compares ASCII bytes at {@code offset} without allocating a string.
    private static boolean matchesBytes(MemorySegment source, long offset, byte[] expected) {
        if (offset + expected.length > source.byteSize()) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if (source.get(JAVA_BYTE, offset + i) != expected[i]) {
                return false;
            }
        }
        return true;
    }

    /// Throws {@link ImageDecodeCancelledException} if cooperative cancellation was requested.
    static void checkCancelled(CancellationToken token) {
        if (token.isCancelled()) {
            throw new ImageDecodeCancelledException("GIF decode cancelled");
        }
    }
}
