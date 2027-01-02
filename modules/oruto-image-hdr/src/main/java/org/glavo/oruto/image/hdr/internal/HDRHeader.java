package org.glavo.oruto.image.hdr.internal;

import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import org.glavo.oruto.image.CorruptImageException;
import org.glavo.oruto.image.ImageOrientation;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Parsed Radiance HDR header metadata and pixel-stream start offset.
@NotNullByDefault
public record HDRHeader(int width, int height, ImageOrientation orientation, boolean isXYZE,
                        double exposure, long dataOffset) {
    /// Magic prefix for Radiance picture files.
    private static final byte[] MAGIC_RADIANCE = "#?RADIANCE".getBytes(StandardCharsets.US_ASCII);
    /// Shorter magic prefix for RGBE picture files.
    private static final byte[] MAGIC_RGBE = "#?RGBE".getBytes(StandardCharsets.US_ASCII);
    /// Upper bound on total ASCII header bytes including the resolution line.
    public static final int MAX_HEADER_BYTES = 64 * 1024;
    /// Format identifier for RGBE scanlines.
    private static final String FORMAT_RGBE = "32-bit_rle_rgbe";
    /// Format identifier for CIE XYZE scanlines.
    private static final String FORMAT_XYZE = "32-bit_rle_xyze";

    /// Checks whether {@code prefix} starts with {@code #?RADIANCE} or {@code #?RGBE}.
    public static boolean matchesSignature(MemorySegment prefix) {
        return matchesPrefix(prefix, MAGIC_RADIANCE) || matchesPrefix(prefix, MAGIC_RGBE);
    }

    /// Tests whether {@code segment} starts with the exact bytes in {@code magic}.
    private static boolean matchesPrefix(MemorySegment segment, byte[] magic) {
        if (segment.byteSize() < magic.length) {
            return false;
        }
        for (int i = 0; i < magic.length; i++) {
            if (segment.get(JAVA_BYTE, i) != magic[i]) {
                return false;
            }
        }
        return true;
    }

    /// Parses the ASCII header and resolution line from {@code source} without allocating pixel buffers.
    public static HDRHeader parse(MemorySegment source) {
        if (!matchesSignature(source)) {
            throw new CorruptImageException("Invalid Radiance HDR signature");
        }
        var reader = new HDRReader(source);
        // Consume the rest of the signature line.
        reader.readHeaderLine(MAX_HEADER_BYTES);

        boolean isXYZE = false;
        double exposure = 1.0;
        while (true) {
            int remaining = MAX_HEADER_BYTES - (int) Math.min(MAX_HEADER_BYTES, reader.position());
            if (remaining <= 0) {
                throw new CorruptImageException("Radiance HDR header exceeds maximum size");
            }
            String line = reader.readHeaderLine(remaining);
            if (line.isEmpty()) {
                break;
            }
            if (line.charAt(0) == '#') {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String key = stripASCII(line.substring(0, eq));
            String value = stripASCII(line.substring(eq + 1));
            if (key.equalsIgnoreCase("FORMAT")) {
                if (value.equals(FORMAT_RGBE)) {
                    isXYZE = false;
                } else if (value.equals(FORMAT_XYZE)) {
                    isXYZE = true;
                } else {
                    throw new CorruptImageException("Unsupported Radiance HDR format: " + value);
                }
            } else if (key.equalsIgnoreCase("EXPOSURE")) {
                double factor = parsePositiveDouble(value, "EXPOSURE");
                exposure *= factor;
                if (!Double.isFinite(exposure) || !(exposure > 0.0)) {
                    throw new CorruptImageException("Invalid cumulative Radiance HDR EXPOSURE");
                }
            } else if (key.equalsIgnoreCase("GAMMA")) {
                parsePositiveDouble(value, "GAMMA");
            } else if (key.equalsIgnoreCase("PRIMARIES")) {
                validatePrimaries(value);
            }
        }

        int remaining = MAX_HEADER_BYTES - (int) Math.min(MAX_HEADER_BYTES, reader.position());
        if (remaining <= 0) {
            throw new CorruptImageException("Radiance HDR header exceeds maximum size");
        }
        String resolution = stripASCII(reader.readHeaderLine(remaining));
        return parseResolution(resolution, isXYZE, exposure, reader.position());
    }

    /// Parses the Radiance resolution string immediately following the blank header line.
    private static HDRHeader parseResolution(String line, boolean isXYZE, double exposure, long dataOffset) {
        String[] tokens = splitASCIIWhitespace(line);
        if (tokens.length != 4) {
            throw new CorruptImageException("Invalid Radiance HDR resolution line: " + line);
        }
        String axis1 = tokens[0];
        int len1 = parseDimension(tokens[1]);
        String axis2 = tokens[2];
        int len2 = parseDimension(tokens[3]);

        // In Radiance, the first axis counts scanlines (stored height) and the second counts pixels per scanline
        // (stored width). ImageOrientation maps stored (sx, sy) coordinates to canonical top-down left-to-right order.
        ImageOrientation orientation = switch (axis1) {
            case "-Y" -> switch (axis2) {
                case "+X" -> ImageOrientation.NORMAL;
                case "-X" -> ImageOrientation.FLIP_HORIZONTAL;
                default -> throw new CorruptImageException("Invalid Radiance HDR axis pair: " + line);
            };
            case "+Y" -> switch (axis2) {
                case "-X" -> ImageOrientation.ROTATE_180;
                case "+X" -> ImageOrientation.FLIP_VERTICAL;
                default -> throw new CorruptImageException("Invalid Radiance HDR axis pair: " + line);
            };
            case "+X" -> switch (axis2) {
                case "-Y" -> ImageOrientation.TRANSPOSE;
                case "+Y" -> ImageOrientation.ROTATE_270_CW;
                default -> throw new CorruptImageException("Invalid Radiance HDR axis pair: " + line);
            };
            case "-X" -> switch (axis2) {
                case "-Y" -> ImageOrientation.ROTATE_90_CW;
                case "+Y" -> ImageOrientation.TRANSVERSE;
                default -> throw new CorruptImageException("Invalid Radiance HDR axis pair: " + line);
            };
            default -> throw new CorruptImageException("Invalid Radiance HDR axis pair: " + line);
        };
        return new HDRHeader(len2, len1, orientation, isXYZE, exposure, dataOffset);
    }

    /// Parses a strictly positive ASCII decimal dimension within signed 32-bit range.
    private static int parseDimension(String token) {
        if (token.isEmpty()) {
            throw new CorruptImageException("Empty Radiance HDR dimension");
        }
        long value = 0;
        for (int i = 0; i < token.length(); i++) {
            char ch = token.charAt(i);
            if (ch < '0' || ch > '9') {
                throw new CorruptImageException("Invalid Radiance HDR dimension: " + token);
            }
            value = value * 10 + (ch - '0');
            if (value > Integer.MAX_VALUE) {
                throw new CorruptImageException("Radiance HDR dimension exceeds integer range: " + token);
            }
        }
        if (value <= 0) {
            throw new CorruptImageException("Radiance HDR dimension must be positive: " + token);
        }
        return (int) value;
    }

    /// Parses a strictly positive finite floating-point metadata value.
    private static double parsePositiveDouble(String value, String name) {
        double parsed;
        try {
            parsed = Double.parseDouble(value);
        } catch (NumberFormatException failure) {
            var error = new CorruptImageException("Invalid Radiance HDR " + name + ": " + value);
            error.initCause(failure);
            throw error;
        }
        if (!Double.isFinite(parsed) || !(parsed > 0.0)) {
            throw new CorruptImageException("Radiance HDR " + name + " must be finite and positive: " + value);
        }
        return parsed;
    }

    /// Validates that a {@code PRIMARIES} line contains exactly 8 finite chromaticity numbers.
    private static void validatePrimaries(String value) {
        String[] tokens = splitASCIIWhitespace(value);
        if (tokens.length != 8) {
            throw new CorruptImageException("Invalid Radiance HDR PRIMARIES: " + value);
        }
        for (String token : tokens) {
            double parsed;
            try {
                parsed = Double.parseDouble(token);
            } catch (NumberFormatException failure) {
                var error = new CorruptImageException("Invalid Radiance HDR PRIMARIES value: " + token);
                error.initCause(failure);
                throw error;
            }
            if (!Double.isFinite(parsed)) {
                throw new CorruptImageException("Non-finite Radiance HDR PRIMARIES value: " + token);
            }
        }
    }

    /// Trims leading and trailing ASCII space and tab characters.
    private static String stripASCII(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && isASCIIWhitespace(s.charAt(start))) {
            start++;
        }
        while (end > start && isASCIIWhitespace(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(start, end);
    }

    /// Splits a string on runs of ASCII whitespace characters.
    private static String[] splitASCIIWhitespace(String s) {
        int n = s.length();
        int count = 0;
        int i = 0;
        while (i < n) {
            while (i < n && isASCIIWhitespace(s.charAt(i))) {
                i++;
            }
            if (i < n) {
                count++;
                while (i < n && !isASCIIWhitespace(s.charAt(i))) {
                    i++;
                }
            }
        }
        String[] result = new String[count];
        int index = 0;
        i = 0;
        while (i < n) {
            while (i < n && isASCIIWhitespace(s.charAt(i))) {
                i++;
            }
            int start = i;
            while (i < n && !isASCIIWhitespace(s.charAt(i))) {
                i++;
            }
            if (i > start) {
                result[index++] = s.substring(start, i);
            }
        }
        return result;
    }

    /// Reports whether {@code ch} is ASCII space, tab, or carriage return.
    private static boolean isASCIIWhitespace(char ch) {
        return ch == ' ' || ch == '\t' || ch == '\r';
    }
}
