package org.glavo.oruto.gpu.gl.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.util.List;
import java.util.TreeSet;
import org.glavo.oruto.nativeabi.ForeignMetadataJSON;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/// Canonical GraalVM native-image foreign metadata for {@code oruto-gpu-gl}.
@NotNullByDefault
public final class GLMetadata {
    /// Registered downcall compact signatures covering {@code GLBindings}, {@code WGLPlatform}, and {@code EGLPlatform}.
    private static final @Unmodifiable List<String> DOWN = List.of(
            "i", "ii", "iip", "ip", "ipi", "ipip", "ipp", "ippip", "ippp", "ipppip", "ipppipp", "ipppp",
            "pi", "pii", "pipp", "pippiiiiipppp", "pp", "ppii", "pppp", "ppppp", "sp", "v", "vc", "vcccc",
            "vd", "vf", "vffff", "vi", "vii", "viii", "viiicip", "viiii", "viiiii", "viiiiiiiiii",
            "viiiiiiiip", "viiiiiip", "viiill", "viiip", "viilll", "viip", "viipi", "viipp", "viippp",
            "villp", "vilpi", "vip", "vp", "vpiiii");

    /// Static metadata only.
    private GLMetadata() {}

    /// Maps a compact signature character to its FFM {@link MemoryLayout}.
    private static MemoryLayout layout(char code) {
        return switch (code) {
            case 'p' -> ADDRESS;
            case 'l' -> JAVA_LONG;
            case 'i' -> JAVA_INT;
            case 's' -> JAVA_SHORT;
            case 'c' -> JAVA_BYTE;
            case 'f' -> JAVA_FLOAT;
            case 'd' -> JAVA_DOUBLE;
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
