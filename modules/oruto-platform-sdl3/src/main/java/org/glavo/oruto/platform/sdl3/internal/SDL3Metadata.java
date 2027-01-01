package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.util.List;
import java.util.TreeSet;
import org.glavo.oruto.nativeabi.ForeignMetadataJSON;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/// Canonical GraalVM native-image foreign metadata for {@code oruto-platform-sdl3}.
@NotNullByDefault
public final class SDL3Metadata {
    /// Registered downcall compact signatures covering {@code SDL3Bindings} (32-bit and 64-bit {@code size_t}).
    private static final @Unmodifiable List<String> DOWN = List.of(
            "c", "ci", "ciiipiipi", "cip", "cipc", "cipl", "cipp", "cp", "cpc", "cpi", "cpii",
            "cpp", "cppi", "cppp", "cpppi", "cpppp", "cppppi", "cppppl", "cpssi", "fi", "fipf",
            "fp", "i", "ii", "ip", "ipp", "l", "lipl", "lp", "p", "pi", "piiipi", "pp", "ppiiii",
            "ppiiiil", "ppipi", "ppp", "s", "sp", "v", "vi", "vp", "vpp", "vppp", "vppppc",
            "vppppip", "vppppipc");
    /// Registered upcall compact signatures covering clipboard, file dialog, titlebar, and tray callbacks.
    private static final @Unmodifiable List<String> UP = List.of("ippp", "pppp", "vp", "vpp", "vppi");

    /// Static metadata only.
    private SDL3Metadata() {}

    /// Maps a compact signature character to its FFM {@link MemoryLayout}.
    private static MemoryLayout layout(char code) {
        return switch (code) {
            case 'p' -> ADDRESS;
            case 'l' -> JAVA_LONG;
            case 'i' -> JAVA_INT;
            case 's' -> JAVA_SHORT;
            case 'c' -> JAVA_BYTE;
            case 'f' -> JAVA_FLOAT;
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
        var up = new TreeSet<String>();
        for (String code : UP) {
            up.add(ForeignMetadataJSON.formatUpcall(descriptor(code)));
        }
        return ForeignMetadataJSON.document(List.copyOf(down), List.copyOf(up));
    }
}
