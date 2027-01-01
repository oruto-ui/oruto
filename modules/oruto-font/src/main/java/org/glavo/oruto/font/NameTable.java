package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;

import static org.glavo.oruto.font.internal.Bytes.*;

/// Selects and decodes Unicode records from a borrowed OpenType name table.
@NotNullByDefault
final class NameTable {
    /// Static table reader.
    private NameTable() {
    }

    /// Both scanners and full faces prefer the typographic family.
    static @Nullable String familyName(@Nullable MemorySegment names) {
        @Nullable String value = name(names, 16);
        return value == null || value.isBlank() ? name(names, 1) : value;
    }

    /// Malformed alternate records do not disqualify an otherwise usable family.
    static @Unmodifiable List<String> localizedFamilies(@Nullable MemorySegment names) {
        if (names == null) return List.of();
        int count = u16(names, 2), storage = u16(names, 4);
        range(names, 6, 12L * count);
        var families = new LinkedHashSet<String>();
        for (int i = 0; i < count; i++) {
            int p = 6 + i * 12;
            int id = u16(names, p + 6);
            if ((id != 1 && id != 16) || nameRank(names, p) == 0) continue;
            int length = u16(names, p + 8), start = storage + u16(names, p + 10);
            if ((length & 1) != 0 || start + length > names.byteSize()) continue;
            var text = decodeName(names, start, length);
            if (!text.isBlank()) families.add(text);
        }
        return List.copyOf(families);
    }

    /// Shared name decoder used by metadata-only scans.
    static @Nullable String name(@Nullable MemorySegment names, int nameId) {
        if (names == null) return null;
        int count = u16(names, 2), storage = u16(names, 4), best = -1, score = 0;
        range(names, 6, 12L * count);
        for (int i = 0; i < count; i++) {
            int p = 6 + i * 12;
            if (u16(names, p + 6) != nameId) continue;
            int rank = nameRank(names, p);
            if (rank == 0) continue;
            if (u16(names, p + 4) == 0x409) rank++;
            if (rank > score) {
                score = rank;
                best = p;
            }
        }
        if (best < 0) return null;
        int length = u16(names, best + 8);
        require(length % 2 == 0);
        return decodeName(names, storage + u16(names, best + 10), length);
    }

    /// Windows Unicode records outrank generic Unicode records.
    private static int nameRank(MemorySegment names, int p) {
        int platform = u16(names, p), encoding = u16(names, p + 2);
        return platform == 3 && (encoding == 1 || encoding == 10) ? 3 : platform == 0 ? 1 : 0;
    }

    /// Detaches only the selected string from the file mapping.
    private static String decodeName(MemorySegment names, int start, int length) {
        var text = slice(names, start, length);
        return new String(text.toArray(ValueLayout.JAVA_BYTE), StandardCharsets.UTF_16BE);
    }
}
