package org.glavo.oruto.font.color;

import org.jetbrains.annotations.*;

import java.util.Arrays;

/// Decoded UTF-8 artwork shared by an inclusive OpenType glyph range.
@NotNullByDefault
public record SVGGlyphDocument(int startGlyphId, int endGlyphId, byte @Unmodifiable [] xmlUTF8) {
    /// Takes a snapshot of the document bytes.
    public SVGGlyphDocument {
        if (startGlyphId < 0 || endGlyphId < startGlyphId || endGlyphId > 65535)
            throw new IllegalArgumentException("Invalid SVG glyph range");
        xmlUTF8 = xmlUTF8.clone();
    }

    /// Returns a private copy of the XML.
    @Override public byte @Unmodifiable [] xmlUTF8() { return xmlUTF8.clone(); }

    /// Compares ranges and decoded contents.
    @Override public boolean equals(@Nullable Object other) {
        return other instanceof SVGGlyphDocument d && startGlyphId == d.startGlyphId
                && endGlyphId == d.endGlyphId && Arrays.equals(xmlUTF8, d.xmlUTF8);
    }

    /// Includes the decoded contents.
    @Override public int hashCode() {
        return 31 * (31 * startGlyphId + endGlyphId) + Arrays.hashCode(xmlUTF8);
    }
}
