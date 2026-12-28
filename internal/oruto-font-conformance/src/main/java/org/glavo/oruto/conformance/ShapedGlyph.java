package org.glavo.oruto.conformance;

import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;
/// A visual-order glyph with scalar cluster index and Y-up positions in font units.
@NotNullByDefault
public record ShapedGlyph(int id, int cluster, int xAdvance, int yAdvance, int xOffset, int yOffset) {
    /// Compact HarfBuzz serialization for mismatch diagnostics.
    @Override public String toString() {
        return id + "=" + cluster + (xOffset == 0 && yOffset == 0 ? "" : "@" + xOffset + "," + yOffset)
                + "+" + xAdvance + (yAdvance == 0 ? "" : "," + yAdvance);
    }
}
