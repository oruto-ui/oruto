package org.glavo.oruto.tui.widgets.tests;

import org.glavo.oruto.tui.TerminalCharWidth;
import org.jetbrains.annotations.NotNullByDefault;

/// Minimal ANSI/VT screen emulator decoding emitted CSI cursor moves, SGR codes, and UTF-8
/// back into a 2D character grid so tests assert real terminal output bytes.
@NotNullByDefault
final class VirtualAnsiScreen {
    /// Grid dimensions.
    private int cols;
    private int rows;
    /// Decoded codepoints (`0` marks continuation half of a wide character).
    private int[] cells;
    /// Current 0-based cursor position.
    private int cursorCol;
    private int cursorRow;
    /// Tracks whether any `2026h`/`2026l` synchronized output marker was observed.
    private boolean sawSyncStart;
    private boolean sawSyncEnd;

    /// Creates a blank screen filled with spaces.
    VirtualAnsiScreen(int cols, int rows) {
        this.cols = cols;
        this.rows = rows;
        this.cells = new int[cols * rows];
        clear();
    }

    /// Resizes the virtual grid and clears all cells.
    void resize(int newCols, int newRows) {
        this.cols = newCols;
        this.rows = newRows;
        this.cells = new int[newCols * newRows];
        cursorCol = 0;
        cursorRow = 0;
        clear();
    }

    /// Fills every cell with ASCII space.
    void clear() {
        java.util.Arrays.fill(cells, ' ');
    }

    /// Feeds a UTF-8 ANSI frame into the emulator.
    void feed(String ansi) {
        int i = 0;
        while (i < ansi.length()) {
            char ch = ansi.charAt(i);
            if (ch == '\u001b' && i + 1 < ansi.length()) {
                char next = ansi.charAt(i + 1);
                if (next == '[') {
                    int j = i + 2;
                    while (j < ansi.length() && !(ansi.charAt(j) >= 0x40 && ansi.charAt(j) <= 0x7E)) {
                        j++;
                    }
                    if (j < ansi.length()) {
                        String params = ansi.substring(i + 2, j);
                        char fin = ansi.charAt(j);
                        handleCsi(params, fin);
                        i = j + 1;
                        continue;
                    }
                } else if (next == ']') {
                    int bel = ansi.indexOf('\u0007', i + 2);
                    if (bel >= 0) {
                        i = bel + 1;
                        continue;
                    }
                }
            }
            int cp = ansi.codePointAt(i);
            i += Character.charCount(cp);
            if (cp >= 0x20) {
                putCodepoint(cp);
            }
        }
    }

    /// Handles CSI CUP cursor moves and synchronized-output markers.
    private void handleCsi(String params, char fin) {
        if (params.equals("?2026") && fin == 'h') {
            sawSyncStart = true;
            return;
        }
        if (params.equals("?2026") && fin == 'l') {
            sawSyncEnd = true;
            return;
        }
        if (fin == 'H') {
            int semi = params.indexOf(';');
            int row1 = semi < 0 ? 1 : parseOrDefault(params.substring(0, semi), 1);
            int col1 = semi < 0 ? 1 : parseOrDefault(params.substring(semi + 1), 1);
            cursorRow = Math.clamp(row1 - 1, 0, rows - 1);
            cursorCol = Math.clamp(col1 - 1, 0, cols - 1);
        }
    }

    /// Places a decoded codepoint at the current cursor position, handling wide glyphs.
    private void putCodepoint(int cp) {
        int w = TerminalCharWidth.cellWidth(cp);
        if (w == 0) return;
        if (cursorRow >= 0 && cursorRow < rows && cursorCol >= 0 && cursorCol < cols) {
            cells[cursorRow * cols + cursorCol] = cp;
            if (w == 2 && cursorCol + 1 < cols) {
                cells[cursorRow * cols + cursorCol + 1] = 0;
            }
        }
        cursorCol += w;
    }

    /// Returns the rendered text of one 0-based row (skipping wide continuation slots).
    String rowText(int row) {
        var sb = new StringBuilder(cols);
        int base = row * cols;
        for (int c = 0; c < cols; c++) {
            int cp = cells[base + c];
            if (cp != 0) sb.appendCodePoint(cp);
        }
        return sb.toString();
    }

    /// Returns all rows joined with newline characters.
    String fullText() {
        var sb = new StringBuilder(rows * (cols + 1));
        for (int r = 0; r < rows; r++) {
            if (r > 0) sb.append('\n');
            sb.append(rowText(r));
        }
        return sb.toString();
    }

    /// Finds the first `(col, row)` occurrence of {@code needle}, or `null` when absent.
    int @org.jetbrains.annotations.Nullable [] find(String needle) {
        for (int r = 0; r < rows; r++) {
            String line = rowText(r);
            int idx = line.indexOf(needle);
            if (idx >= 0) {
                return new int[]{idx, r};
            }
        }
        return null;
    }

    /// Whether `\u001b[?2026h` was observed.
    boolean sawSyncStart() { return sawSyncStart; }

    /// Whether `\u001b[?2026l` was observed.
    boolean sawSyncEnd() { return sawSyncEnd; }

    /// Parses a decimal integer or returns {@code fallback}.
    private static int parseOrDefault(String s, int fallback) {
        if (s.isEmpty()) return fallback;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
