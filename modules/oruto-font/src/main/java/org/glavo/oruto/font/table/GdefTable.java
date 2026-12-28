package org.glavo.oruto.font.table;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Glyph definitions and mark filtering sets over a borrowed GDEF table.
@NotNullByDefault
public final class GdefTable {
    /// Complete read-only table.
    private final MemorySegment data;

    /// Accepts GDEF version 1.x.
    public GdefTable(MemorySegment table) {
        data = table.asReadOnly();
        require(u16(data, 0) == 1);
        int minor = u16(data, 2);
        range(data, 0, minor >= 3 ? 18 : minor >= 2 ? 14 : 12);
    }

    /// Reads an optional ClassDef reference.
    private int classify(int field, int glyph) {
        int off = u16(data, field);
        return off == 0 ? 0 : OpenTypeLayout.glyphClass(data, off, glyph);
    }

    /// Whether the font supplies a glyph class definition.
    public boolean hasGlyphClasses() { return u16(data, 4) != 0; }

    /// Returns 0 for unclassified, 1 for base, 2 for ligature, 3 for mark and 4 for component.
    public int glyphClass(int glyphId) {
        return classify(4, glyphId);
    }

    /// Mark attachment class or zero.
    public int markAttachmentClass(int glyphId) {
        return classify(10, glyphId);
    }

    /// Whether a mark glyph set directory is present.
    public boolean hasMarkGlyphSets() {
        return u16(data, 2) >= 2 && u16(data, 12) != 0;
    }

    /// Returns false for missing sets or uncovered glyphs.
    public boolean isInMarkGlyphSet(int setIndex, int glyphId) {
        if (!hasMarkGlyphSets()) return false;
        int p = u16(data, 12);
        require(u16(data, p) == 1);
        if (setIndex < 0 || setIndex >= u16(data, p + 2)) return false;
        int coverage = offset(data, p, u32(data, p + 4 + setIndex * 4));
        return OpenTypeLayout.coverageIndex(data, coverage, glyphId) >= 0;
    }
}
