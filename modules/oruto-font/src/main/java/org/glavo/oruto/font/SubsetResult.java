package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
import java.util.Map;

/// Standalone font and retained source identifiers. Glyph count includes empty preserved slots.
@NotNullByDefault
@SuppressWarnings("exports")
public record SubsetResult(byte @Unmodifiable [] sfntBytes, @Unmodifiable Map<Integer, Integer> oldToNewGlyphId,
                           int glyphCount) {
    public SubsetResult {
        sfntBytes = sfntBytes.clone();
        oldToNewGlyphId = Map.copyOf(oldToNewGlyphId);
    }

    /// Returns a defensive copy of the reconstructed font.
    @Override public byte @Unmodifiable [] sfntBytes() { return sfntBytes.clone(); }
}
