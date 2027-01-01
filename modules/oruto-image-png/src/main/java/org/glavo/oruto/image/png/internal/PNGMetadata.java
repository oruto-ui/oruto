package org.glavo.oruto.image.png.internal;

import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.base.color.CICP;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.image.png.internal.PNG.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;

/// Validated image properties independent of the lifetime of an input prefix.
@NotNullByDefault
public final class PNGMetadata {
    /// Physical pixel density reported by {@code pHYs}.
    @NotNullByDefault
    public record PhysicalDimensions(long pixelsPerUnitX, long pixelsPerUnitY, boolean meters) {}

    /// Maximum expanded ICC payload.
    private static final int PROFILE_LIMIT = 4 * 1024 * 1024;
    /// Maximum expanded textual metadata payload (defends against zip bombs).
    private static final int TEXT_LIMIT = 1024 * 1024;
    /// Upper bound on APNG frame count from {@code acTL}.
    private static final int MAX_APNG_FRAMES = 100_000;
    /// Big-endian unsigned 16-bit layout.
    private static final java.lang.foreign.ValueLayout.OfShort SHORT =
            JAVA_SHORT_UNALIGNED.withOrder(java.nio.ByteOrder.BIG_ENDIAN);

    /// Encoded dimensions in pixels.
    int width, height;
    /// Sample depth and color type from IHDR.
    int depth, type;
    /// Number of bits per stored pixel.
    int bits;
    /// Whether the stream uses the seven Adam7 passes.
    boolean interlaced;
    /// Packed RGB triples, empty before PLTE.
    byte @Unmodifiable [] palette = new byte[0];
    /// Transparency key or indexed alpha values.
    byte @Unmodifiable [] transparency = new byte[0];
    /// Unique recognized ancillary chunks.
    private final Set<Integer> seen = new HashSet<>();
    /// Highest priority explicit color encoding.
    private @Nullable CICP cicp;
    /// Expanded read-only ICC bytes.
    private @Nullable MemorySegment profile;
    /// Gamma hint for untagged linear data.
    private boolean linear;
    /// Optional mastering display volume from {@code mDCv}.
    private @Nullable HDRStaticMetadata.MasteringDisplay masteringDisplay;
    /// Optional content light level info from {@code cLLi}.
    private float maxCLL;
    /// Optional frame-average light level info from {@code cLLi}.
    private float maxFALL;
    /// Whether {@code cLLi} was parsed.
    private boolean hasCLLI;
    /// Optional physical pixel density from {@code pHYs}.
    private @Nullable PhysicalDimensions physicalDimensions;
    /// Borrowed Exif range, if present.
    private @Nullable AuxiliaryItemDescriptor exif;
    /// Borrowed {@code pHYs} descriptor, if present.
    private @Nullable AuxiliaryItemDescriptor physDescriptor;
    /// Parsed textual metadata entries from {@code tEXt}, {@code zTXt}, and {@code iTXt}.
    private final Map<String, String> textEntries = new LinkedHashMap<>();

    /// Whether an {@code acTL} chunk was encountered.
    private boolean hasACTL;
    /// Declared animation frame count.
    private int numFrames;
    /// Declared loop count ({@code 0} means infinite).
    private int numPlays;
    /// Expected next APNG sequence number across {@code fcTL} and {@code fdAT}.
    private int nextSeq;
    /// Whether frame 0 uses {@code IDAT} (true when an {@code fcTL} appeared before {@code IDAT}).
    private boolean idatIsFrameZero;
    /// Verified APNG frames in display order.
    private final List<APNGFrameControl> apngFrames = new ArrayList<>();

    /// Reads a positive unsigned dimension within Java's supported range.
    private static int dimension(int value) {
        if (value < 0) {
            throw new ImageLimitExceededException("PNG dimension exceeds integer range");
        }
        require(value != 0, "Zero PNG dimension");
        return value;
    }

    /// Reads an unsigned 16-bit big-endian value.
    private static int u16(MemorySegment data, long offset) {
        return Short.toUnsignedInt(data.get(SHORT, offset));
    }

    /// Checks the legal combinations of color model, sample depth and methods.
    private void readDimensions(MemorySegment data) {
        require(data.byteSize() == 13, "Invalid IHDR length");
        width = dimension(data.get(INT, 0));
        height = dimension(data.get(INT, 4));
        depth = data.get(JAVA_BYTE, 8) & 255;
        type = data.get(JAVA_BYTE, 9) & 255;
        int channels = switch (type) {
            case 0, 3 -> 1;
            case 2 -> 3;
            case 4 -> 2;
            case 6 -> 4;
            default -> throw new CorruptImageException("Invalid PNG color type");
        };
        require(depth == 8 || (depth == 16 && type != 3)
                || ((depth == 1 || depth == 2 || depth == 4) && (type == 0 || type == 3)),
                "Invalid PNG bit depth");
        bits = channels * depth;
        require(data.get(JAVA_BYTE, 10) == 0 && data.get(JAVA_BYTE, 11) == 0, "Invalid PNG methods");
        int method = data.get(JAVA_BYTE, 12);
        require(method == 0 || method == 1, "Invalid PNG interlace method");
        interlaced = method == 1;
    }

    /// Applies a verified non-image chunk and enforces its position.
    void accept(int tag, MemorySegment data, long offset, boolean afterData, CancellationToken token) {
        long length = data.byteSize();
        switch (tag) {
            case IHDR -> readDimensions(data);
            case PLTE -> {
                require(!afterData && palette.length == 0 && transparency.length == 0 && type != 0 && type != 4,
                        "Invalid PLTE placement");
                require(length >= 3 && length <= 768 && length % 3 == 0
                        && (type != 3 || length / 3 <= (1 << depth)), "Invalid palette size");
                palette = data.toArray(JAVA_BYTE);
            }
            case TRNS -> {
                require(!afterData && transparency.length == 0, "Invalid tRNS placement");
                require(switch (type) {
                    case 0 -> length == 2;
                    case 2 -> length == 6;
                    case 3 -> length >= 1 && length <= palette.length / 3;
                    default -> false;
                }, "Invalid PNG transparency");
                transparency = data.toArray(JAVA_BYTE);
                if (type != 3) {
                    for (int i = 0; i < length; i += 2) {
                        require(key(i) < (1 << depth), "Transparency key exceeds bit depth");
                    }
                }
            }
            case ACTL -> {
                require(!afterData && !hasACTL && length == 8, "Invalid or duplicate acTL");
                long frames = Integer.toUnsignedLong(data.get(INT, 0));
                require(frames > 0, "APNG numFrames must be positive");
                if (frames > MAX_APNG_FRAMES) {
                    throw new ImageLimitExceededException("APNG numFrames exceeds limit");
                }
                long plays = Integer.toUnsignedLong(data.get(INT, 4));
                numFrames = (int) frames;
                numPlays = plays > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) plays;
                hasACTL = true;
            }
            case FCTL -> acceptFCTL(data, afterData);
            case FDAT -> acceptFDAT(data, offset, afterData);
            case EXIF -> {
                require(exif == null, "Duplicate eXIf");
                exif = new AuxiliaryItemDescriptor(AuxiliaryKind.RAW_METADATA, "application/x-exif",
                        offset, length, -1, "eXIf");
            }
            case PHYS -> {
                require(!afterData && seen.add(tag) && length == 9, "Invalid or duplicate pHYs");
                long ppuX = Integer.toUnsignedLong(data.get(INT, 0));
                long ppuY = Integer.toUnsignedLong(data.get(INT, 4));
                int unit = data.get(JAVA_BYTE, 8) & 255;
                require(unit == 0 || unit == 1, "Invalid pHYs unit specifier");
                physicalDimensions = new PhysicalDimensions(ppuX, ppuY, unit == 1);
                physDescriptor = new AuxiliaryItemDescriptor(AuxiliaryKind.RAW_METADATA, "application/x-png-phys",
                        offset, length, -1, "pHYs");
            }
            case TEXT -> parseTEXT(data);
            case ZTXT -> parseZTXT(data, token);
            case ITXT -> parseITXT(data, token);
            case CICP, ICCP, SRGB, GAMA, CHRM, MDCV, CLLI -> {
                require(!afterData && palette.length == 0 && seen.add(tag), "Misplaced or duplicate PNG color chunk");
                switch (tag) {
                    case CICP -> {
                        require(length == 4 && (data.get(JAVA_BYTE, 3) & 255) <= 1, "Invalid cICP");
                        cicp = new CICP(data.get(JAVA_BYTE, 0) & 255, data.get(JAVA_BYTE, 1) & 255,
                                data.get(JAVA_BYTE, 2) & 255, data.get(JAVA_BYTE, 3) == 1);
                    }
                    case ICCP -> profile = readCompressed(data, nameEnd(data, 79), PROFILE_LIMIT,
                            "iCCP", token);
                    case SRGB -> require(length == 1 && (data.get(JAVA_BYTE, 0) & 255) <= 3, "Invalid sRGB");
                    case GAMA -> {
                        require(length == 4, "Invalid gAMA");
                        int gamma = data.get(INT, 0);
                        linear = gamma >= 99500 && gamma <= 100500;
                    }
                    case CHRM -> require(length == 32, "Invalid cHRM");
                    case MDCV -> {
                        require(length == 24 || length == 32, "Invalid mDCv length");
                        // Standard PNG 3rd Edition mDCv is 24 bytes (8 u16 chromaticities + 2 u32 luminances).
                        float rx = u16(data, 0) * 0.00002f;
                        float ry = u16(data, 2) * 0.00002f;
                        float gx = u16(data, 4) * 0.00002f;
                        float gy = u16(data, 6) * 0.00002f;
                        float bx = u16(data, 8) * 0.00002f;
                        float by = u16(data, 10) * 0.00002f;
                        float wx = u16(data, 12) * 0.00002f;
                        float wy = u16(data, 14) * 0.00002f;
                        float maxLum = Integer.toUnsignedLong(data.get(INT, 16)) * 0.0001f;
                        float minLum = Integer.toUnsignedLong(data.get(INT, 20)) * 0.0001f;
                        masteringDisplay = new HDRStaticMetadata.MasteringDisplay(
                                rx, ry, gx, gy, bx, by, wx, wy, maxLum, minLum);
                    }
                    case CLLI -> {
                        require(length == 8, "Invalid cLLi length");
                        maxCLL = Integer.toUnsignedLong(data.get(INT, 0)) * 0.0001f;
                        maxFALL = Integer.toUnsignedLong(data.get(INT, 4)) * 0.0001f;
                        hasCLLI = true;
                    }
                }
            }
            default -> require((tag & 0x20000000) != 0, "Unknown critical PNG chunk");
        }
    }

    /// Validates an APNG {@code fcTL} chunk and records the frame descriptor.
    private void acceptFCTL(MemorySegment data, boolean afterData) {
        if (!hasACTL) return; // Per APNG spec, ignore fcTL if acTL is absent.
        require(data.byteSize() == 26, "Invalid fcTL length");
        int seq = data.get(INT, 0);
        require(seq == nextSeq, "Invalid APNG fcTL sequence number");
        nextSeq++;
        if (!afterData) {
            require(apngFrames.isEmpty(), "Multiple fcTL chunks before IDAT");
            idatIsFrameZero = true;
        } else if (!apngFrames.isEmpty()) {
            require(apngFrames.getLast().hasData(), "Previous APNG frame missing data");
        }
        int fw = dimension(data.get(INT, 4));
        int fh = dimension(data.get(INT, 8));
        long xOff = Integer.toUnsignedLong(data.get(INT, 12));
        long yOff = Integer.toUnsignedLong(data.get(INT, 16));
        require(xOff + fw <= width && yOff + fh <= height, "APNG subframe exceeds canvas bounds");
        if (!afterData) {
            require(xOff == 0 && yOff == 0 && fw == width && fh == height,
                    "APNG frame 0 using IDAT must match full canvas");
        }
        int delayNum = u16(data, 20);
        int delayDen = u16(data, 22);
        int disposeOp = data.get(JAVA_BYTE, 24) & 255;
        int blendOp = data.get(JAVA_BYTE, 25) & 255;
        require(disposeOp <= DISPOSE_PREVIOUS, "Invalid APNG disposeOp");
        require(blendOp <= BLEND_OVER, "Invalid APNG blendOp");
        require(apngFrames.size() < numFrames, "APNG exceeds declared numFrames");
        apngFrames.add(new APNGFrameControl(
                apngFrames.size(), fw, fh, (int) xOff, (int) yOff, delayNum, delayDen, disposeOp, blendOp));
    }

    /// Validates an APNG {@code fdAT} chunk and appends its compressed payload slice.
    private void acceptFDAT(MemorySegment data, long payloadOffset, boolean afterData) {
        if (!hasACTL) return;
        require(afterData && data.byteSize() >= 4, "Invalid fdAT placement or length");
        int seq = data.get(INT, 0);
        require(seq == nextSeq, "Invalid APNG fdAT sequence number");
        nextSeq++;
        require(!apngFrames.isEmpty(), "fdAT without preceding fcTL");
        int frameIndex = apngFrames.size() - 1;
        require(!(idatIsFrameZero && frameIndex == 0), "fdAT cannot append to IDAT frame 0");
        apngFrames.getLast().addDataRange(payloadOffset + 4, (int) (data.byteSize() - 4));
    }

    /// Records a verified {@code IDAT} chunk slice for animation frame 0 when {@code fcTL} preceded {@code IDAT}.
    void recordIdatForAPNG(long payloadOffset, int length) {
        if (hasACTL && idatIsFrameZero && !apngFrames.isEmpty()) {
            apngFrames.getFirst().addDataRange(payloadOffset, length);
        }
    }

    /// Verifies completeness of all declared APNG frames at {@code IEND}.
    void verifyAPNGEnd() {
        if (!hasACTL) return;
        require(apngFrames.size() == numFrames, "APNG frame count does not match acTL");
        for (var frame : apngFrames) {
            require(frame.hasData(), "APNG frame missing compressed payload");
        }
    }

    /// Returns whether this stream contains a valid animated PNG sequence.
    public boolean hasAnimation() {
        return hasACTL && !apngFrames.isEmpty();
    }

    /// Returns whether {@code IDAT} serves as animation frame 0.
    public boolean idatIsFrameZero() {
        return idatIsFrameZero;
    }

    /// Returns verified APNG frame descriptors in display order.
    public @Unmodifiable List<APNGFrameControl> apngFrames() {
        return List.copyOf(apngFrames);
    }

    /// Returns parsed physical pixel dimensions from {@code pHYs}, or null if absent.
    public @Nullable PhysicalDimensions physicalDimensions() {
        return physicalDimensions;
    }

    /// Returns parsed textual metadata entries ({@code tEXt}, {@code zTXt}, {@code iTXt}).
    public @Unmodifiable Map<String, String> textEntries() {
        return Map.copyOf(textEntries);
    }

    /// Finds the null terminator following a Latin-1 keyword.
    private static int nameEnd(MemorySegment data, int maxLen) {
        int end = 0;
        while (end <= maxLen && end < data.byteSize() && data.get(JAVA_BYTE, end) != 0) {
            end++;
        }
        require(end >= 1 && end <= maxLen && end < data.byteSize(), "Invalid PNG keyword length");
        return end;
    }

    /// Parses an uncompressed Latin-1 {@code tEXt} chunk.
    private void parseTEXT(MemorySegment data) {
        int nul = nameEnd(data, 79);
        byte[] keyBytes = data.asSlice(0, nul).toArray(JAVA_BYTE);
        long textLen = data.byteSize() - (nul + 1L);
        if (textLen > TEXT_LIMIT) throw new ImageLimitExceededException("PNG tEXt exceeds limit");
        byte[] valBytes = data.asSlice(nul + 1L, textLen).toArray(JAVA_BYTE);
        textEntries.put(new String(keyBytes, StandardCharsets.ISO_8859_1),
                new String(valBytes, StandardCharsets.ISO_8859_1));
    }

    /// Parses a compressed Latin-1 {@code zTXt} chunk with bounded inflation.
    private void parseZTXT(MemorySegment data, CancellationToken token) {
        int nul = nameEnd(data, 79);
        byte[] keyBytes = data.asSlice(0, nul).toArray(JAVA_BYTE);
        var expanded = readCompressed(data, nul, TEXT_LIMIT, "zTXt", token);
        textEntries.put(new String(keyBytes, StandardCharsets.ISO_8859_1),
                new String(expanded.toArray(JAVA_BYTE), StandardCharsets.ISO_8859_1));
    }

    /// Parses an international UTF-8 {@code iTXt} chunk (uncompressed or zlib-compressed).
    private void parseITXT(MemorySegment data, CancellationToken token) {
        int nul = nameEnd(data, 79);
        byte[] keyBytes = data.asSlice(0, nul).toArray(JAVA_BYTE);
        require(data.byteSize() > nul + 2L, "Truncated iTXt header");
        int compFlag = data.get(JAVA_BYTE, nul + 1L) & 255;
        int compMethod = data.get(JAVA_BYTE, nul + 2L) & 255;
        require((compFlag == 0 || compFlag == 1) && compMethod == 0, "Invalid iTXt compression flags");
        long pos = nul + 3L;
        while (pos < data.byteSize() && data.get(JAVA_BYTE, pos) != 0) pos++;
        require(pos < data.byteSize(), "Missing iTXt language tag terminator");
        pos++;
        while (pos < data.byteSize() && data.get(JAVA_BYTE, pos) != 0) pos++;
        require(pos < data.byteSize(), "Missing iTXt translated keyword terminator");
        pos++;
        String key = new String(keyBytes, StandardCharsets.ISO_8859_1);
        if (compFlag == 0) {
            long textLen = data.byteSize() - pos;
            if (textLen > TEXT_LIMIT) throw new ImageLimitExceededException("PNG iTXt exceeds limit");
            byte[] val = data.asSlice(pos, textLen).toArray(JAVA_BYTE);
            textEntries.put(key, new String(val, StandardCharsets.UTF_8));
        } else {
            var expanded = inflateBounded(data, pos, TEXT_LIMIT, "iTXt", token);
            textEntries.put(key, new String(expanded.toArray(JAVA_BYTE), StandardCharsets.UTF_8));
        }
    }

    /// Returns an original-depth transparency key.
    int key(int offset) {
        return (transparency[offset] & 255) << 8 | (transparency[offset + 1] & 255);
    }

    /// Expands a named zlib payload ({@code iCCP}/{@code zTXt}) starting after the keyword NUL byte.
    private static MemorySegment readCompressed(MemorySegment data, int nameNul, int limit,
                                                String label, CancellationToken token) {
        require(data.byteSize() > nameNul + 2L && data.get(JAVA_BYTE, nameNul + 1L) == 0,
                "Invalid " + label + " compression method");
        return inflateBounded(data, nameNul + 2L, limit, label, token);
    }

    /// Inflates zlib bytes starting at {@code startOffset} with a strict expanded byte cap.
    private static MemorySegment inflateBounded(MemorySegment data, long startOffset, int limit,
                                                String label, CancellationToken token) {
        long offset = startOffset;
        var result = new ByteArrayOutputStream();
        byte[] input = new byte[8192], output = new byte[8192];
        var inflater = new Inflater();
        try {
            while (!inflater.finished()) {
                check(token);
                if (inflater.needsInput() && offset < data.byteSize()) {
                    int count = (int) Math.min(input.length, data.byteSize() - offset);
                    MemorySegment.copy(data, JAVA_BYTE, offset, input, 0, count);
                    inflater.setInput(input, 0, count);
                    offset += count;
                }
                int maxOut = Math.min(output.length, limit - result.size() + 1);
                int n = inflater.inflate(output, 0, maxOut);
                require(n > 0 || inflater.finished() || (inflater.needsInput() && offset < data.byteSize()),
                        "Incomplete " + label + " stream");
                if (result.size() + n > limit) {
                    throw new ImageLimitExceededException(label + " exceeds decompressed size limit");
                }
                result.write(output, 0, n);
            }
            require(inflater.getRemaining() == 0 && offset == data.byteSize(), "Extra " + label + " data");
            return MemorySegment.ofArray(result.toByteArray()).asReadOnly();
        } catch (DataFormatException invalid) {
            throw new CorruptImageException("Invalid " + label + " stream");
        } finally {
            inflater.end();
        }
    }

    /// Builds a subframe-scoped metadata clone reusing palette, transparency, and color type.
    public PNGMetadata subframe(int subWidth, int subHeight) {
        var sub = new PNGMetadata();
        sub.width = subWidth;
        sub.height = subHeight;
        sub.depth = depth;
        sub.type = type;
        sub.bits = bits;
        sub.interlaced = interlaced;
        sub.palette = palette;
        sub.transparency = transparency;
        sub.cicp = cicp;
        sub.profile = profile;
        sub.linear = linear;
        return sub;
    }

    /// Resolves cICP before ICC, sRGB and gamma while carrying HDR static metadata.
    private ImageColorInfo color() {
        @Nullable HDRStaticMetadata hdr = masteringDisplay == null && !hasCLLI
                ? null
                : new HDRStaticMetadata(masteringDisplay, maxCLL, maxFALL);
        if (cicp != null) {
            for (var space : ColorSpace.values()) {
                if (space.cicp().equals(cicp)) {
                    return new ImageColorInfo(space, cicp, profile, false, hdr);
                }
            }
            return new ImageColorInfo(null, cicp, profile, false, hdr);
        }
        if (profile != null) {
            return new ImageColorInfo(null, null, profile, false, hdr);
        }
        if (hdr != null) {
            var base = linear && !seen.contains(SRGB) ? ImageColorInfo.LINEAR_SRGB : ImageColorInfo.SRGB;
            return new ImageColorInfo(base.colorSpace(), base.cicp(), base.iccProfile(), false, hdr);
        }
        return linear && !seen.contains(SRGB) ? ImageColorInfo.LINEAR_SRGB : ImageColorInfo.SRGB;
    }

    /// Snapshots metadata available at this point in the stream.
    public ImageHeader header() {
        require(type != 3 || palette.length > 0, "Missing PLTE");
        boolean alpha = type == 4 || type == 6 || transparency.length > 0;
        PixelFormat format = depth == 16 ? PixelFormat.RGBA16_UNORM
                : type == 0 && !alpha ? PixelFormat.R8_UNORM : PixelFormat.RGBA8_UNORM;
        var aux = new ArrayList<AuxiliaryItemDescriptor>(2);
        if (exif != null) aux.add(exif);
        if (physDescriptor != null) aux.add(physDescriptor);
        if (hasACTL && !apngFrames.isEmpty()) {
            var entries = new ArrayList<ImageEntryHeader>(apngFrames.size());
            for (var f : apngFrames) {
                entries.add(new ImageEntryHeader(f.index, f.width, f.height, format,
                        alpha ? AlphaMode.STRAIGHT : AlphaMode.OPAQUE, bits));
            }
            return new ImageHeader(ImageFormat.PNG, ContainerKind.ANIMATED, width, height, format,
                    alpha ? AlphaMode.STRAIGHT : AlphaMode.OPAQUE, ImageOrientation.NORMAL, color(),
                    apngFrames.size(), numPlays, List.copyOf(entries), List.copyOf(aux));
        }
        return new ImageHeader(ImageFormat.PNG, ContainerKind.SINGLE, width, height, format,
                alpha ? AlphaMode.STRAIGHT : AlphaMode.OPAQUE, ImageOrientation.NORMAL, color(),
                1, 0, List.of(), List.copyOf(aux));
    }
}
