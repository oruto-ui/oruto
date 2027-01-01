package org.glavo.oruto.tui.nativeio.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.util.List;
import java.util.TreeSet;
import org.glavo.oruto.nativeabi.ForeignMetadataJSON;
import org.glavo.oruto.nativeabi.ForeignMetadataJSON.Options;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// Canonical GraalVM native-image foreign metadata for {@code oruto-tui-native}.
@NotNullByDefault
public final class TUINativeMetadata {
    /// Registered downcall signatures with optional {@code :V2} ({@code firstVariadicArg=2}).
    private static final @Unmodifiable List<String> DOWN = List.of(
            "ii", "iiip", "iilp:V2", "iip", "iipii", "ip", "ipi", "ipii", "ipli", "ipp",
            "ippipp", "lipl", "pi", "ppiip");

    /// Static metadata only.
    private TUINativeMetadata() {}

    /// Maps a compact signature character to its FFM {@link MemoryLayout}.
    private static MemoryLayout layout(char code) {
        return switch (code) {
            case 'p' -> ADDRESS;
            case 'l' -> JAVA_LONG;
            case 'i' -> JAVA_INT;
            default -> throw new IllegalArgumentException("Unsupported signature character: " + code);
        };
    }

    /// Formats one compact entry into its canonical JSON line.
    private static String format(String entry) {
        int sep = entry.indexOf(':');
        String code = sep < 0 ? entry : entry.substring(0, sep);
        Options options = sep < 0 ? Options.NONE : Options.VARIADIC_AFTER_TWO;
        var args = code.substring(1).chars().mapToObj(c -> layout((char) c)).toArray(MemoryLayout[]::new);
        var fd = FunctionDescriptor.of(layout(code.charAt(0)), args);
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
