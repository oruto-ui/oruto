package org.glavo.oruto.font.color;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed payload with strike-local pixel metrics.
@SuppressWarnings("exports")
@NotNullByDefault
public record GlyphBitmap(int glyphId, int ppem, int width, int height, float originOffsetX,
                          float originOffsetY, GlyphBitmapFormat format, MemorySegment data) {
    /// Restricts access to reads for the lifetime of the source font.
    public GlyphBitmap {
        data = data.asReadOnly();
    }
}
