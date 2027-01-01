package org.glavo.oruto.audio.system.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.util.List;
import java.util.TreeSet;
import org.glavo.oruto.nativeabi.ForeignMetadataJSON;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// Canonical GraalVM native-image foreign metadata for {@code oruto-audio-system}.
@NotNullByDefault
public final class AudioSystemMetadata {
    /// Registered downcall compact signatures (including signatures delegated to {@code Win32Downcalls}).
    private static final @Unmodifiable List<String> DOWN = List.of(
            "ip", "ipc", "ipi", "ipii", "ipiillpp", "ipiip", "ipiipp", "ipip", "ipp", "ippi",
            "ippii", "ippil", "ippip", "ippipp", "ipplp", "ippp", "ipppp", "ipppppip", "ipppppp",
            "lpp", "lppl", "ppiip", "ppp", "pppipppppp", "v", "vp", "vpi");
    /// Registered upcall compact signatures.
    private static final @Unmodifiable List<String> UP = List.of("vppp");

    /// Static metadata only.
    private AudioSystemMetadata() {}

    /// Maps a compact signature character to its FFM {@link MemoryLayout}.
    private static MemoryLayout layout(char code) {
        return switch (code) {
            case 'p' -> ADDRESS;
            case 'l' -> JAVA_LONG;
            case 'i' -> JAVA_INT;
            case 'c' -> JAVA_BYTE;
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
