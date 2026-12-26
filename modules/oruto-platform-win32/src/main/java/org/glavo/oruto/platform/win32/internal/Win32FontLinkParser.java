package org.glavo.oruto.platform.win32.internal;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Decodes FontLink SystemLink values without loading any platform libraries.
@NotNullByDefault
public final class Win32FontLinkParser {
    /// No instances.
    private Win32FontLinkParser() {}

    /// Reads a little-endian REG_MULTI_SZ registry payload.
    public static @Unmodifiable List<String> parse(byte @Unmodifiable [] data) {
        return parse(new String(data, StandardCharsets.UTF_16LE));
    }

    /// Returns unique family names in preference order, ignoring optional scaling fields.
    public static @Unmodifiable List<String> parse(String multiSz) {
        var names = new LinkedHashSet<String>();
        for (var entry : multiSz.split("\0")) {
            if (entry.isEmpty()) break;
            var fields = entry.split(",", 3);
            if (fields.length >= 2 && !fields[0].isBlank() && !fields[1].isBlank()) names.add(fields[1].strip());
        }
        return List.copyOf(names);
    }
}
