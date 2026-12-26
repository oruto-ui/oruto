package org.glavo.oruto.font;

import java.lang.foreign.MemorySegment;
import java.util.HashSet;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Borrowed SFNT or TTC storage. Keep the backing bytes alive and unchanged.
/// Concurrent readers require a shared segment.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FontCollection {
    /// Read-only view including all TTC faces and shared tables.
    private final MemorySegment data;
    /// Number of offset tables.
    private final int count;
    /// True for a TTC even when it contains only one face.
    private final boolean collection;

    /// Validates each directory, including those of unselected faces.
    private FontCollection(MemorySegment source) {
        data = source.asReadOnly();
        collection = word(data, 0) == 0x74746366;
        if (collection) {
            int version = word(data, 4);
            if (version != 0x10000 && version != 0x20000) throw new UnsupportedFontException("Unknown TTC version");
            count = word(data, 8);
            require(count > 0);
            long end = 12 + 4L * count;
            range(data, 0, end);
            if (version == 0x20000) {
                range(data, end, 12);
                range(data, u32(data, end + 8), u32(data, end + 4));
            }
        } else {
            count = 1;
        }
        var seen = collection ? new HashSet<Long>() : null;
        for (int i = 0; i < count; i++) {
            long p = directory(i);
            if (seen != null && !seen.add(p)) continue;
            int version = word(data, p);
            if (version != 0x10000 && version != 0x74727565 && version != 0x4F54544F) {
                throw new CorruptFontException("Invalid SFNT signature");
            }
            int n = u16(data, p + 4);
            require(n > 0 && n <= 4096);
            range(data, p, 12 + 16L * n);
            for (int j = 0; j < n; j++) {
                long record = p + 12 + 16L * j;
                range(data, u32(data, record + 8), u32(data, record + 12));
            }
        }
    }

    /// Validates container offsets without copying table bytes.
    public static FontCollection parse(MemorySegment data) {
        return new FontCollection(switch (word(data, 0)) {
            case 0x774f4646 -> org.glavo.oruto.font.internal.Woff1Decoder.decode(data);
            case 0x774f4632 -> org.glavo.oruto.font.internal.Woff2Decoder.decode(data);
            default -> data;
        });
    }

    /// Number of faces in directory order.
    public int faceCount() {
        return count;
    }

    /// TTC offsets are relative to the beginning of the file.
    long directory(int i) {
        return collection ? u32(data, 12 + 4L * i) : 0;
    }

    /// Opens a lightweight view of the selected face.
    public FontFace face(int index) {
        Objects.checkIndex(index, count);
        return new FontFace(data, directory(index), index);
    }

    /// Decoded SFNT or TTC storage for directory scans.
    MemorySegment data() { return data; }
}
