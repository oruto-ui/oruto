package org.glavo.oruto.tui;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;

/// Flat primitive-array terminal cell grid avoiding per-cell object allocations.
@SuppressWarnings("exports")
@NotNullByDefault
public final class CellBuffer {
    /// Bold / bright intensity attribute bit.
    public static final int ATTR_BOLD = 1;
    /// Dim / faint attribute bit.
    public static final int ATTR_DIM = 2;
    /// Italic attribute bit.
    public static final int ATTR_ITALIC = 4;
    /// Underline attribute bit.
    public static final int ATTR_UNDERLINE = 8;
    /// Reverse video attribute bit.
    public static final int ATTR_REVERSE = 16;
    /// Strikethrough attribute bit.
    public static final int ATTR_STRIKETHROUGH = 32;

    /// Trailing continuation half of a preceding wide glyph.
    public static final byte WIDTH_CONT = 0;
    /// Standard single-column glyph.
    public static final byte WIDTH_NORMAL = 1;
    /// Leading cell of a double-column glyph.
    public static final byte WIDTH_WIDE = 2;

    /// Grid width in columns.
    private int columns;
    /// Grid height in rows.
    private int rows;
    /// Unicode scalar value stored at each cell.
    int[] codepoints;
    /// Packed 24-bit `0x00RRGGBB` foreground color.
    int[] fgRgb;
    /// Packed 24-bit `0x00RRGGBB` background color.
    int[] bgRgb;
    /// Bitmask of `ATTR_*` flags.
    byte[] attrs;
    /// Cell width classification (`WIDTH_CONT`, `WIDTH_NORMAL`, `WIDTH_WIDE`).
    byte[] widthKind;

    /// Allocates a blank cell buffer filled with spaces.
    public CellBuffer(int columns, int rows) {
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("Invalid cell buffer size: " + columns + "x" + rows);
        }
        this.columns = columns;
        this.rows = rows;
        int n = Math.multiplyExact(columns, rows);
        this.codepoints = new int[n];
        this.fgRgb = new int[n];
        this.bgRgb = new int[n];
        this.attrs = new byte[n];
        this.widthKind = new byte[n];
        clear(0xFFFFFF, 0x000000);
    }

    /// Number of columns in the grid.
    public int columns() {
        return columns;
    }

    /// Number of rows in the grid.
    public int rows() {
        return rows;
    }

    /// Resizes backing arrays when dimensions change and clears contents.
    public void resize(int columns, int rows) {
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("Invalid cell buffer size: " + columns + "x" + rows);
        }
        if (this.columns == columns && this.rows == rows) {
            return;
        }
        this.columns = columns;
        this.rows = rows;
        int n = Math.multiplyExact(columns, rows);
        this.codepoints = new int[n];
        this.fgRgb = new int[n];
        this.bgRgb = new int[n];
        this.attrs = new byte[n];
        this.widthKind = new byte[n];
        clear(0xFFFFFF, 0x000000);
    }

    /// Clears every cell to a space with the specified RGB foreground and background.
    public void clear(int fg, int bg) {
        Arrays.fill(codepoints, ' ');
        Arrays.fill(fgRgb, fg & 0xFFFFFF);
        Arrays.fill(bgRgb, bg & 0xFFFFFF);
        Arrays.fill(attrs, (byte) 0);
        Arrays.fill(widthKind, WIDTH_NORMAL);
    }

    /// Copies all cell arrays from another buffer of identical dimensions.
    public void copyFrom(CellBuffer source) {
        if (columns != source.columns || rows != source.rows) {
            resize(source.columns, source.rows);
        }
        System.arraycopy(source.codepoints, 0, codepoints, 0, codepoints.length);
        System.arraycopy(source.fgRgb, 0, fgRgb, 0, fgRgb.length);
        System.arraycopy(source.bgRgb, 0, bgRgb, 0, bgRgb.length);
        System.arraycopy(source.attrs, 0, attrs, 0, attrs.length);
        System.arraycopy(source.widthKind, 0, widthKind, 0, widthKind.length);
    }

    /// Returns the Unicode scalar value at `(col, row)`.
    public int codepoint(int col, int row) {
        return codepoints[index(col, row)];
    }

    /// Returns the 24-bit `0x00RRGGBB` foreground color at `(col, row)`.
    public int fgRgb(int col, int row) {
        return fgRgb[index(col, row)];
    }

    /// Returns the 24-bit `0x00RRGGBB` background color at `(col, row)`.
    public int bgRgb(int col, int row) {
        return bgRgb[index(col, row)];
    }

    /// Returns the attribute bitmask at `(col, row)`.
    public int attrs(int col, int row) {
        return attrs[index(col, row)] & 0xFF;
    }

    /// Returns the width classification (`WIDTH_CONT`, `WIDTH_NORMAL`, `WIDTH_WIDE`) at `(col, row)`.
    public byte widthKind(int col, int row) {
        return widthKind[index(col, row)];
    }

    /// Writes one Unicode glyph at `(col, row)`, repairing any orphaned wide-character halves.
    public void putChar(int col, int row, int cp, int fg, int bg, int attrMask) {
        if (col < 0 || col >= columns || row < 0 || row >= rows) {
            return;
        }
        int w = TerminalCharWidth.cellWidth(cp);
        if (w == 0) {
            return;
        }
        int maskedFg = fg & 0xFFFFFF;
        int maskedBg = bg & 0xFFFFFF;
        byte maskedAttr = (byte) attrMask;

        if (w == 2 && col + 1 >= columns) {
            // Wide glyph cannot fit in the final column; clear it safely.
            clearOrphan(col, row, maskedFg, maskedBg);
            return;
        }

        // Clear left or right orphaned halves before writing the new cell(s).
        clearOrphan(col, row, maskedFg, maskedBg);
        int idx = row * columns + col;
        codepoints[idx] = cp;
        fgRgb[idx] = maskedFg;
        bgRgb[idx] = maskedBg;
        attrs[idx] = maskedAttr;

        if (w == 2) {
            clearOrphan(col + 1, row, maskedFg, maskedBg);
            widthKind[idx] = WIDTH_WIDE;
            int cont = idx + 1;
            codepoints[cont] = 0;
            fgRgb[cont] = maskedFg;
            bgRgb[cont] = maskedBg;
            attrs[cont] = maskedAttr;
            widthKind[cont] = WIDTH_CONT;
        } else {
            widthKind[idx] = WIDTH_NORMAL;
        }
    }

    /// Writes a UTF-8 string sequentially starting at `(col, row)`, stopping at the right edge.
    public int putText(int col, int row, String text, int fg, int bg, int attrMask) {
        if (row < 0 || row >= rows) {
            return col;
        }
        int cursor = col;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            int w = TerminalCharWidth.cellWidth(cp);
            if (w == 0) continue;
            if (cursor + w > columns) break;
            if (cursor >= 0) {
                putChar(cursor, row, cp, fg, bg, attrMask);
            }
            cursor += w;
        }
        return cursor;
    }

    /// Alpha-composites an sRGB color onto the background of cell `(col, row)`.
    public void blendBg(int col, int row, Color color) {
        if (col < 0 || col >= columns || row < 0 || row >= rows) {
            return;
        }
        float alpha = color.alpha();
        if (alpha <= 0f) {
            return;
        }
        int idx = row * columns + col;
        int src = packRgb(color);
        if (alpha >= 0.999f) {
            bgRgb[idx] = src;
        } else {
            bgRgb[idx] = blendRgb(bgRgb[idx], src, alpha);
        }
    }

    /// Alpha-composites an sRGB color onto the foreground of cell `(col, row)`.
    public int blendFg(int col, int row, Color color) {
        if (col < 0 || col >= columns || row < 0 || row >= rows) {
            return packRgb(color);
        }
        float alpha = color.alpha();
        int src = packRgb(color);
        if (alpha >= 0.999f) {
            return src;
        }
        if (alpha <= 0f) {
            return bgRgb[row * columns + col];
        }
        return blendRgb(bgRgb[row * columns + col], src, alpha);
    }

    /// Sets the glyph character at `(col, row)` while preserving existing colors and clearing wide orphans.
    public void putGlyphKeepColors(int col, int row, int cp, int fg, int attrMask) {
        if (col < 0 || col >= columns || row < 0 || row >= rows) {
            return;
        }
        int idx = row * columns + col;
        putChar(col, row, cp, fg, bgRgb[idx], attrMask);
    }

    /// Clears a cell and any matching wide-character partner so no torn half remains.
    private void clearOrphan(int col, int row, int fallbackFg, int fallbackBg) {
        int idx = row * columns + col;
        byte kind = widthKind[idx];
        if (kind == WIDTH_WIDE && col + 1 < columns && widthKind[idx + 1] == WIDTH_CONT) {
            setSpace(idx + 1, fallbackFg, bgRgb[idx + 1]);
        } else if (kind == WIDTH_CONT && col > 0 && widthKind[idx - 1] == WIDTH_WIDE) {
            setSpace(idx - 1, fallbackFg, bgRgb[idx - 1]);
        }
        if (kind != WIDTH_NORMAL) {
            setSpace(idx, fallbackFg, fallbackBg);
        }
    }

    /// Replaces one cell slot with a single-width space.
    private void setSpace(int idx, int fg, int bg) {
        codepoints[idx] = ' ';
        fgRgb[idx] = fg & 0xFFFFFF;
        bgRgb[idx] = bg & 0xFFFFFF;
        attrs[idx] = 0;
        widthKind[idx] = WIDTH_NORMAL;
    }

    /// Computes linear array index with bounds checking.
    private int index(int col, int row) {
        if (col < 0 || col >= columns || row < 0 || row >= rows) {
            throw new IndexOutOfBoundsException("Cell (" + col + ", " + row + ") outside " + columns + "x" + rows);
        }
        return row * columns + col;
    }

    /// Converts an Oruto color to packed 24-bit sRGB `0x00RRGGBB`.
    public static int packRgb(Color color) {
        Color srgb = color.space() == ColorSpace.SRGB ? color : color.toSrgb();
        int r = Math.round(Math.clamp(srgb.c0(), 0f, 1f) * 255f);
        int g = Math.round(Math.clamp(srgb.c1(), 0f, 1f) * 255f);
        int b = Math.round(Math.clamp(srgb.c2(), 0f, 1f) * 255f);
        return (r << 16) | (g << 8) | b;
    }

    /// Linearly blends packed sRGB `src` over `dst` using coverage `alpha` in `[0, 1]`.
    public static int blendRgb(int dst, int src, float alpha) {
        float inv = 1f - alpha;
        int r = Math.round(((dst >>> 16) & 0xFF) * inv + ((src >>> 16) & 0xFF) * alpha);
        int g = Math.round(((dst >>> 8) & 0xFF) * inv + ((src >>> 8) & 0xFF) * alpha);
        int b = Math.round((dst & 0xFF) * inv + (src & 0xFF) * alpha);
        return (Math.clamp(r, 0, 255) << 16)
                | (Math.clamp(g, 0, 255) << 8)
                | Math.clamp(b, 0, 255);
    }
}
