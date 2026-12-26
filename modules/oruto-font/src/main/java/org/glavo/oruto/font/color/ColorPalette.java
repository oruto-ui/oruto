package org.glavo.oruto.font.color;

import static org.glavo.oruto.font.internal.Bytes.*;
import org.glavo.oruto.base.color.Color;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed CPAL view. Palette entries use straight sRGB.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ColorPalette {
    /// Read-only table.
    private final MemorySegment data;
    /// Optional palette types array.
    private final long types;

    /// Checks the directory and color array.
    public ColorPalette(MemorySegment table) {
        data = table.asReadOnly();
        int version = u16(data, 0);
        require(version <= 1);
        range(data, 12, 2L * paletteCount() + version * 12);
        range(data, u32(data, 8), 4L * u16(data, 6));
        types = version == 0 ? 0 : u32(data, 12 + paletteCount() * 2);
        if (types != 0) range(data, types, 4L * paletteCount());
    }

    /// Number of selectable palettes.
    public int paletteCount() { return u16(data, 4); }

    /// Entries per palette.
    public int colorCount() { return u16(data, 2); }

    /// Decodes one BGRA record.
    public Color color(int paletteIndex, int colorIndex) {
        int first = u16(data, 12 + 2 * index(paletteIndex, paletteCount()));
        long p = u32(data, 8) + 4L * index(first + index(colorIndex, colorCount()), u16(data, 6));
        return Color.srgb8(u8(data, p+2), u8(data, p+1), u8(data, p), u8(data, p+3));
    }

    /// Returns the optional background hints.
    private int flags(int i) {
        index(i, paletteCount());
        return types == 0 ? 0 : word(data, types + i * 4L);
    }

    /// Explicitly suitable for light surfaces.
    public boolean isUsableWithLightBackground(int i) { return (flags(i) & 1) != 0; }

    /// Explicitly suitable for dark surfaces.
    public boolean isUsableWithDarkBackground(int i) { return (flags(i) & 2) != 0; }
}
