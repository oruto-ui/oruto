package org.glavo.oruto.image.png.internal;

import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.base.color.Cicp;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.util.*;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.image.png.internal.PNG.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Validated image properties independent of the lifetime of an input prefix.
@NotNullByDefault
public final class PNGMetadata {
    /// Maximum expanded ICC payload.
    private static final int PROFILE_LIMIT = 4 * 1024 * 1024;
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
    private @Nullable Cicp cicp;
    /// Expanded read-only ICC bytes.
    private @Nullable MemorySegment profile;
    /// Gamma hint for untagged linear data.
    private boolean linear;
    /// Borrowed Exif range, if present.
    private @Nullable AuxiliaryItemDescriptor exif;

    /// Reads a positive unsigned dimension within Java's supported range.
    private static int dimension(int value) {
        if (value < 0) {
            throw new ImageLimitExceededException("PNG dimension exceeds integer range");
        }
        require(value != 0, "Zero PNG dimension");
        return value;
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
            case EXIF -> {
                require(exif == null, "Duplicate eXIf");
                exif = new AuxiliaryItemDescriptor(AuxiliaryKind.RAW_METADATA, "application/x-exif",
                        offset, length, -1, "eXIf");
            }
            case CICP, ICCP, SRGB, GAMA, CHRM -> {
                require(!afterData && palette.length == 0 && seen.add(tag), "Misplaced or duplicate PNG color chunk");
                switch (tag) {
                    case CICP -> {
                        require(length == 4 && (data.get(JAVA_BYTE, 3) & 255) <= 1, "Invalid cICP");
                        cicp = new Cicp(data.get(JAVA_BYTE, 0) & 255, data.get(JAVA_BYTE, 1) & 255,
                                data.get(JAVA_BYTE, 2) & 255, data.get(JAVA_BYTE, 3) == 1);
                    }
                    case ICCP -> profile = readProfile(data, token);
                    case SRGB -> require(length == 1 && (data.get(JAVA_BYTE, 0) & 255) <= 3, "Invalid sRGB");
                    case GAMA -> {
                        require(length == 4, "Invalid gAMA");
                        int gamma = data.get(INT, 0);
                        linear = gamma >= 99500 && gamma <= 100500;
                    }
                    case CHRM -> require(length == 32, "Invalid cHRM");
                }
            }
            default -> require((tag & 0x20000000) != 0, "Unknown critical PNG chunk");
        }
    }

    /// Returns an original-depth transparency key.
    int key(int offset) {
        return (transparency[offset] & 255) << 8 | (transparency[offset + 1] & 255);
    }

    /// Expands an ICC profile in bounded blocks and rejects trailing compressed bytes.
    private static MemorySegment readProfile(MemorySegment data, CancellationToken token) {
        int name = 0;
        while (name < 80 && name < data.byteSize() && data.get(JAVA_BYTE, name) != 0) {
            name++;
        }
        require(name >= 1 && name <= 79 && data.byteSize() > name + 2 && data.get(JAVA_BYTE, name + 1) == 0,
                "Invalid iCCP name or compression method");
        long offset = name + 2L;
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
                int n = inflater.inflate(output, 0, Math.min(output.length, PROFILE_LIMIT - result.size() + 1));
                require(n > 0 || inflater.finished() || (inflater.needsInput() && offset < data.byteSize()),
                        "Incomplete iCCP stream");
                if (result.size() + n > PROFILE_LIMIT) {
                    throw new ImageLimitExceededException("ICC profile exceeds 4 MiB");
                }
                result.write(output, 0, n);
            }
            require(inflater.getRemaining() == 0 && offset == data.byteSize(), "Extra iCCP data");
            return MemorySegment.ofArray(result.toByteArray()).asReadOnly();
        } catch (DataFormatException invalid) {
            throw new CorruptImageException("Invalid iCCP stream");
        } finally {
            inflater.end();
        }
    }

    /// Resolves cICP before ICC, sRGB and gamma without discarding the profile.
    private ImageColorInfo color() {
        if (cicp != null) {
            for (var space : ColorSpace.values()) {
                if (space.cicp().equals(cicp)) {
                    return new ImageColorInfo(space, cicp, profile, false);
                }
            }
            return new ImageColorInfo(null, cicp, profile, false);
        }
        if (profile != null) {
            return new ImageColorInfo(null, null, profile, false);
        }
        return linear && !seen.contains(SRGB) ? ImageColorInfo.LINEAR_SRGB : ImageColorInfo.SRGB;
    }

    /// Snapshots metadata available at this point in the stream.
    public ImageHeader header() {
        require(type != 3 || palette.length > 0, "Missing PLTE");
        boolean alpha = type == 4 || type == 6 || transparency.length > 0;
        PixelFormat format = depth == 16 ? PixelFormat.RGBA16_UNORM
                : type == 0 && !alpha ? PixelFormat.R8_UNORM : PixelFormat.RGBA8_UNORM;
        return new ImageHeader(ImageFormat.PNG, ContainerKind.SINGLE, width, height, format,
                alpha ? AlphaMode.STRAIGHT : AlphaMode.OPAQUE, ImageOrientation.NORMAL, color(),
                1, 0, List.of(), exif == null ? List.of() : List.of(exif));
    }
}
