package org.glavo.oruto.font;

import org.glavo.oruto.base.resource.VariationCoordinates;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.MemorySegment;

import static org.glavo.oruto.font.internal.Bytes.*;

/// Validated OpenType VORG records shared by all instances of a face.
@NotNullByDefault
final class VerticalOriginTable {
    /// Borrowed vertical origins and per-glyph overrides.
    private final MemorySegment vorg;

    /// Rejects incomplete directories and out-of-order glyph IDs.
    VerticalOriginTable(MemorySegment vorg, int glyphCount) {
        this.vorg = vorg;
        if (vorg.byteSize() < 8 || u16(vorg, 0) != 1 || u16(vorg, 2) != 0
                || vorg.byteSize() < 8 + 4L * u16(vorg, 6))
            throw new CorruptFontException("Invalid VORG header");
        int previous = -1;
        for (int i = 0; i < u16(vorg, 6); i++) {
            int id = u16(vorg, 8 + i * 4);
            if (id <= previous || id >= glyphCount) throw new CorruptFontException("Invalid VORG glyph index");
            previous = id;
        }
    }

    /// Applies the VVAR origin adjustment to the glyph override or default origin.
    int originY(int glyphId, @Nullable MemorySegment vvar, VariationCoordinates coords) {
        int base = s16(vorg, 4);
        int lo = 0, hi = u16(vorg, 6);
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            int offset = 8 + mid * 4;
            int id = u16(vorg, offset);
            if (glyphId == id) {
                base = s16(vorg, offset + 2);
                break;
            }
            if (glyphId < id) hi = mid;
            else lo = mid + 1;
        }
        if (!coords.isDefault() && vvar != null
                && vvar.byteSize() >= 24 && u32(vvar, 20) != 0) {
            base += VariationStore.mappedDelta(vvar, u32(vvar, 4),
                    u32(vvar, 20), glyphId, coords);
        }
        return base;
    }
}
