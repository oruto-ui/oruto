package org.glavo.oruto.font.color;

import org.jetbrains.annotations.*;

import java.util.Arrays;

/// Decoded UTF-8 artwork shared by an inclusive OpenType glyph range.
@NotNullByDefault
public record SvgGlyphDocument(int startGlyphId, int endGlyphId, byte @Unmodifiable [] xmlUtf8) {
    /// Takes a snapshot of the document bytes.
    public SvgGlyphDocument {
        if (startGlyphId < 0 || endGlyphId < startGlyphId || endGlyphId > 65535)
            throw new IllegalArgumentException("Invalid SVG glyph range");
        xmlUtf8 = xmlUtf8.clone();
    }

    /// Returns a private copy of the XML.
    @Override public byte @Unmodifiable [] xmlUtf8() { return xmlUtf8.clone(); }

    /// Compares ranges and decoded contents.
    @Override public boolean equals(@Nullable Object other) {
        return other instanceof SvgGlyphDocument d && startGlyphId == d.startGlyphId
                && endGlyphId == d.endGlyphId && Arrays.equals(xmlUtf8, d.xmlUtf8);
    }

    /// Includes the decoded contents.
    @Override public int hashCode() {
        return 31 * (31 * startGlyphId + endGlyphId) + Arrays.hashCode(xmlUtf8);
    }
}
