package org.glavo.oruto.image.system.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.StructLayout;
import java.util.List;
import java.util.TreeSet;
import org.glavo.oruto.nativeabi.ForeignMetadataJSON;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// Canonical GraalVM native-image foreign metadata for {@code oruto-image-system}.
@NotNullByDefault
public final class ImageSystemMetadata {
    /// CoreGraphics {@code CGRect} struct layout ({@code x, y, width, height}).
    private static final StructLayout CG_RECT = MemoryLayout.structLayout(
            JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE);
    /// Registered downcall compact signatures matching WIC, ImageIO, and AImageDecoder.
    private static final @Unmodifiable List<String> DOWN = List.of(
            "ip", "ipi", "ipii", "ipip", "iplp", "ipp", "ippi", "ippiip", "ippipp", "ippll",
            "ippp", "ipppip", "ipppipdi", "lp", "p", "pp", "ppllllpi", "pplp", "ppp", "pppl",
            "v", "vp", "vpRp");

    /// Static metadata only.
    private ImageSystemMetadata() {}

    /// Maps a compact signature character to its FFM {@link MemoryLayout}.
    private static MemoryLayout layout(char code) {
        return switch (code) {
            case 'p' -> ADDRESS;
            case 'l' -> JAVA_LONG;
            case 'i' -> JAVA_INT;
            case 'd' -> JAVA_DOUBLE;
            case 'R' -> CG_RECT;
            default -> throw new IllegalArgumentException("Unsupported signature character: " + code);
        };
    }

    /// Parses one compact signature into its {@link FunctionDescriptor}.
    private static FunctionDescriptor descriptor(String code) {
        var args = code.substring(1).chars().mapToObj(c -> layout((char) c)).toArray(MemoryLayout[]::new);
        return code.charAt(0) == 'v'
                ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(code.charAt(0)), args);
    }

    /// Generates canonical {@code reachability-metadata.json} content via {@link ForeignMetadataJSON}.
    public static String metadata() {
        var down = new TreeSet<String>();
        for (String code : DOWN) {
            down.add(ForeignMetadataJSON.formatDowncall(descriptor(code)));
        }
        return ForeignMetadataJSON.document(List.copyOf(down), List.of());
    }
}
