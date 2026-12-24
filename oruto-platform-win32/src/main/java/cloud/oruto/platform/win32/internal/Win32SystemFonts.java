package cloud.oruto.platform.win32.internal;

import cloud.oruto.font.FontIndexCache;
import cloud.oruto.spi.font.SystemFontCatalog;
import cloud.oruto.spi.font.SystemFontDescriptor;
import cloud.oruto.spi.font.SystemFontProvider;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static cloud.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;

/// Reads the machine's font links and both system and per-user font directories.
@NotNullByDefault
public final class Win32SystemFonts {
    /// REG_MULTI_SZ source-family values.
    private static final String SYSTEM_LINK = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion\\FontLink\\SystemLink";

    /// No instances.
    private Win32SystemFonts() {}

    /// Returns detached font metadata even when registry enumeration is unavailable.
    public static SystemFontProvider discover() {
        var entries = FontIndexCache.systemDefault().scan(SystemFontCatalog.windowsDirectories().toArray(Path[]::new));
        var fonts = entries.stream().map(e -> new SystemFontDescriptor(e.familyName(),
                Math.clamp(e.style().weightClass(), 1, 1000), e.style().italic() || e.style().oblique(),
                e.style().monospace(),
                e.filePath(), e.faceIndex(), e.unicodeRangeLo(), e.unicodeRangeHi(), e.codePageRange(),
                e.variable(), e.colorOutlines(), e.colorBitmaps(), e.localizedFamilies())).toList();
        return new SystemFontCatalog(fonts, links());
    }

    /// Enumerates read-only machine links with the documented 16,383-character value name limit.
    private static @Unmodifiable Map<String, @Unmodifiable List<String>> links() {
        var links = new LinkedHashMap<String, List<String>>();
        try (var arena = Arena.ofConfined()) {
            var handle = arena.allocate(ADDRESS);
            if (RegOpenKeyExW.number(MemorySegment.ofAddress(0x80000002), arena.allocateFrom(SYSTEM_LINK, UTF_16LE),
                    0, 1, handle) != 0) return Map.of();
            var key = handle.get(ADDRESS, 0);
            try {
                var name = arena.allocate(32_768, 2);
                var length = arena.allocate(JAVA_INT);
                for (int index = 0; ; index++) {
                    length.set(JAVA_INT, 0, 16_384);
                    if (RegEnumValueW.number(key, index, name, length, NULL, NULL, NULL, NULL) != 0) break;
                    var chain = read(key, name);
                    if (!chain.isEmpty()) links.put(name.getString(0, UTF_16LE), chain);
                }
            } finally {
                RegCloseKey.number(key);
            }
        }
        return Map.copyOf(links);
    }

    /// Ignores unsupported types and values that change size while being read.
    private static @Unmodifiable List<String> read(MemorySegment key, MemorySegment name) {
        try (var arena = Arena.ofConfined()) {
            var bytes = arena.allocate(JAVA_INT);
            if (RegGetValueW.number(key, NULL, name, 0x20, NULL, NULL, bytes) != 0) return List.of();
            int size = bytes.get(JAVA_INT, 0);
            if (size < 2 || size > 1_048_576 || size % 2 != 0) return List.of();
            var data = arena.allocate(size, 2);
            if (RegGetValueW.number(key, NULL, name, 0x20, NULL, data, bytes) != 0) return List.of();
            return Win32FontLinkParser.parse(data.asSlice(0, bytes.get(JAVA_INT, 0)).toArray(JAVA_BYTE));
        }
    }
}
