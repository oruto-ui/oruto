package org.glavo.oruto.media.system.internal;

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

/// Canonical GraalVM native-image foreign metadata for {@code oruto-media-system}.
@NotNullByDefault
public final class MediaSystemMetadata {
    /// Registered downcall compact signatures ({@code T} denotes {@link Calls#TIME}).
    private static final @Unmodifiable List<String> DOWN = List.of(
            "Tdi", "Tpp", "cppT", "dp", "i", "iii", "ip", "ipd", "ipdiiilil", "ipi", "ipip",
            "ipipipiippp", "ipipp", "ipl", "ipp", "ippi", "ippiiip", "ippipp", "ippp", "ipppp",
            "ippppp", "l", "lp", "lpp", "lpppppi", "p", "pp", "ppi", "ppl", "ppp", "pppTp",
            "pppi", "pppl", "pppp", "ppppp", "v", "vp", "vpd", "vpi", "vpl", "vpp", "vppTTT",
            "vppc", "vppf", "vppi", "vppl", "vppp", "vpppp");
    /// Registered upcall compact signatures.
    private static final @Unmodifiable List<String> UP = List.of("ip", "ipili", "ippp", "vppp");

    /// Static metadata only.
    private MediaSystemMetadata() {}

    /// Maps a compact signature character to its FFM {@link MemoryLayout}.
    private static MemoryLayout layout(char code) {
        return switch (code) {
            case 'p' -> ADDRESS;
            case 'l' -> JAVA_LONG;
            case 'i' -> JAVA_INT;
            case 'c' -> JAVA_BYTE;
            case 'f' -> JAVA_FLOAT;
            case 'd' -> JAVA_DOUBLE;
            case 'T' -> Calls.TIME;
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
