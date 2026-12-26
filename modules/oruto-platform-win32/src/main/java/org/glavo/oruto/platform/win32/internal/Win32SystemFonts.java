package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.font.FontIndexCache;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.font.SystemFontDescriptor;
import org.glavo.oruto.spi.font.SystemFontProvider;
import java.lang.foreign.Arena;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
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
        try (var arena = Arena.ofConfined();
             @Nullable var key = Win32Registry.open(0x80000002, SYSTEM_LINK, arena)) {
            if (key == null) return Map.of();
            var name = arena.allocate(32_768, 2);
            var length = arena.allocate(JAVA_INT);
            for (int index = 0; ; index++) {
                length.set(JAVA_INT, 0, 16_384);
                if (RegEnumValueW.number(key.handle, index, name, length, NULL, NULL, NULL, NULL) != 0) break;
                try (var temp = Arena.ofConfined()) {
                    @Nullable var data = key.strings(name, temp);
                    if (data == null) continue;
                    var chain = Win32FontLinkParser.parse(data.toArray(JAVA_BYTE));
                    if (!chain.isEmpty()) links.put(name.getString(0, UTF_16LE), chain);
                }
            }
        }
        return Map.copyOf(links);
    }
}
