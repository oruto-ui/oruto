package org.glavo.oruto.terminal.pty.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.StructLayout;
import java.util.List;
import java.util.TreeSet;
import org.glavo.oruto.nativeabi.ForeignMetadataJSON;
import org.glavo.oruto.nativeabi.ForeignMetadataJSON.Options;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/// Canonical GraalVM native-image foreign metadata for {@code oruto-terminal-pty}.
@NotNullByDefault
public final class TerminalPTYMetadata {
    /// Win32 {@code COORD} struct layout passed by value.
    private static final StructLayout COORD = MemoryLayout.structLayout(JAVA_SHORT, JAVA_SHORT);
    /// Registered downcall signatures with optional {@code :C} (captureCallState) or {@code :V2} (firstVariadicArg=2).
    private static final @Unmodifiable List<String> DOWN = List.of(
            "iQppip", "ii", "ii:C", "iii", "iiii:V2", "iilp:V2", "iipi:C", "iipl", "ip", "ip:C",
            "ipQ", "ipi", "ipii", "ipii:C", "ipiip", "ipiipipp", "ipilplpp", "ipipii", "ipipis",
            "ipli:C", "ipp", "ippipp:C", "ipppi", "ippppiipppp:C", "ipppppp", "ips", "lipl:C",
            "pi", "vp");

    /// Static metadata only.
    private TerminalPTYMetadata() {}

    /// Maps a compact signature character to its FFM {@link MemoryLayout}.
    private static MemoryLayout layout(char code) {
        return switch (code) {
            case 'p' -> ADDRESS;
            case 'l' -> JAVA_LONG;
            case 'i' -> JAVA_INT;
            case 's' -> JAVA_SHORT;
            case 'Q' -> COORD;
            default -> throw new IllegalArgumentException("Unsupported signature character: " + code);
        };
    }

    /// Formats one compact entry into its canonical JSON line.
    private static String format(String entry) {
        int sep = entry.indexOf(':');
        String code = sep < 0 ? entry : entry.substring(0, sep);
        Options options = sep < 0 ? Options.NONE
                : entry.endsWith(":C") ? Options.CAPTURE_CALL_STATE : Options.VARIADIC_AFTER_TWO;
        var args = code.substring(1).chars().mapToObj(c -> layout((char) c)).toArray(MemoryLayout[]::new);
        var fd = code.charAt(0) == 'v'
                ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(code.charAt(0)), args);
        return ForeignMetadataJSON.formatDowncall(fd, options);
    }

    /// Generates canonical {@code reachability-metadata.json} content via {@link ForeignMetadataJSON}.
    public static String metadata() {
        var down = new TreeSet<String>();
        for (String entry : DOWN) {
            down.add(format(entry));
        }
        return ForeignMetadataJSON.document(List.copyOf(down), List.of());
    }
}
