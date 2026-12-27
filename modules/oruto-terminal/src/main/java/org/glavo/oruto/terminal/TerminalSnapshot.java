package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.terminal.internal.TerminalBuffer;
import org.glavo.oruto.terminal.internal.TerminalLine;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import java.util.*;

/// Stable viewport and guest state captured together. Cell coordinates are zero-based (column, row).
@SuppressWarnings("exports")
@NotNullByDefault
public final class TerminalSnapshot {
    /// Frozen rows shared across unchanged revisions.
    private final TerminalLine @Unmodifiable [] lines;
    /// Rows newly copied for this revision.
    private final BitSet dirty = new BitSet();
    /// Link dictionary at capture time.
    private final @Unmodifiable Map<Integer, TerminalHyperlink> links;
    /// Wire-ordered underline styles.
    private static final TerminalUnderlineStyle @Unmodifiable [] UNDERLINES = TerminalUnderlineStyle.values();
    /// Captured columns.
    private final int columns;
    /// Captured rows.
    private final int rows;
    /// Captured scrollback size.
    private final int scrollbackSize;
    /// Captured cursor col.
    private final int cursorCol;
    /// Captured cursor row.
    private final int cursorRow;
    /// Captured kitty flags.
    private final int kittyFlags;
    /// Captured origin row.
    private final long originRow;
    /// Captured first row.
    private final long firstRow;
    /// Captured cursor style.
    private final TerminalCursorStyle cursorStyle;
    /// Captured title.
    private final String title;
    /// Captured working directory.
    private final String workingDirectory;
    /// Captured progress.
    private final TerminalProgress progress;
    /// Captured command markers.
    private final @Unmodifiable List<TerminalCommandMarker> commandMarkers;
    /// Captured cursor visible.
    private final boolean cursorVisible;
    /// Captured alternate.
    private final boolean alternate;
    /// Captured bracketed paste.
    private final boolean bracketedPaste;
    /// Captured focus reporting.
    private final boolean focusReporting;
    /// Captured application cursor.
    private final boolean applicationCursor;
    /// Captured mouse press.
    private final boolean mousePress;
    /// Captured mouse drag.
    private final boolean mouseDrag;
    /// Captured mouse motion.
    private final boolean mouseMotion;
    /// Captured sgr mouse.
    private final boolean sgrMouse;
    /// Captured synchronized output.
    private final boolean synchronizedOutput;
    /// Captured report scheme.
    private final boolean reportScheme;

    /// Captures only visible rows under the session lock.
    TerminalSnapshot(TerminalBuffer buffer, long requested) {
        var s = buffer.screen;
        columns = s.columns;
        rows = s.rows;
        originRow = s.origin;
        firstRow = Math.clamp(requested, originRow, s.first());
        scrollbackSize = s.history();
        lines = new TerminalLine[rows];
        for (int i = 0; i < rows; i++) {
            var line = s.line(firstRow + i);
            if (line.dirty()) dirty.set(i);
            lines[i] = line.snapshot();
        }
        links = Map.copyOf(buffer.links);
        cursorCol = s.x;
        long y = s.first() + s.y - firstRow;
        cursorRow = y >= rows ? -1 : (int) y;
        cursorStyle = buffer.cursorStyle;
        kittyFlags = s.kitty;
        title = buffer.title;
        workingDirectory = buffer.cwd;
        progress = buffer.progress;
        commandMarkers = List.copyOf(s.markers);
        cursorVisible = buffer.cursorVisible;
        alternate = buffer.alternate();
        bracketedPaste = buffer.bracketedPaste;
        focusReporting = buffer.focusReporting;
        applicationCursor = buffer.applicationCursor;
        mousePress = buffer.mousePress;
        mouseDrag = buffer.mouseDrag;
        mouseMotion = buffer.mouseMotion;
        sgrMouse = buffer.sgrMouse;
        synchronizedOutput = buffer.sync;
        reportScheme = buffer.reportScheme;
    }

    /// Returns the columns.
    public int columns() { return columns; }
    /// Returns the rows.
    public int rows() { return rows; }
    /// Returns the scrollback size.
    public int scrollbackSize() { return scrollbackSize; }
    /// Returns the cursor col.
    public int cursorCol() { return cursorCol; }
    /// Returns the cursor row, or -1 when outside this viewport.
    public int cursorRow() { return cursorRow; }
    /// Returns the kitty flags.
    public int kittyFlags() { return kittyFlags; }
    /// Returns the origin row.
    public long originRow() { return originRow; }
    /// Returns the first row.
    public long firstRow() { return firstRow; }
    /// Returns the cursor style.
    public TerminalCursorStyle cursorStyle() { return cursorStyle; }
    /// Returns the title.
    public String title() { return title; }
    /// Returns the working directory.
    public String workingDirectory() { return workingDirectory; }
    /// Returns the progress.
    public TerminalProgress progress() { return progress; }
    /// Returns the command markers.
    public @Unmodifiable List<TerminalCommandMarker> commandMarkers() { return commandMarkers; }
    /// Returns the cursor visible.
    public boolean cursorVisible() { return cursorVisible; }
    /// Returns the alternate.
    public boolean alternate() { return alternate; }
    /// Returns the bracketed paste.
    public boolean bracketedPaste() { return bracketedPaste; }
    /// Returns the focus reporting.
    public boolean focusReporting() { return focusReporting; }
    /// Returns the application cursor.
    public boolean applicationCursor() { return applicationCursor; }
    /// Returns the mouse press.
    public boolean mousePress() { return mousePress; }
    /// Returns the mouse drag.
    public boolean mouseDrag() { return mouseDrag; }
    /// Returns the mouse motion.
    public boolean mouseMotion() { return mouseMotion; }
    /// Returns the sgr mouse.
    public boolean sgrMouse() { return sgrMouse; }
    /// Returns the synchronized output.
    public boolean synchronizedOutput() { return synchronizedOutput; }
    /// Returns the report scheme.
    public boolean reportScheme() { return reportScheme; }

    /// Whether this row was updated since its previous snapshot.
    public boolean dirty(int row) { return dirty.get(row); }

    /// Whether text continues on the next physical line.
    public boolean softWrapped(int row) { return lines[row].softWrapped; }

    /// Scalar or sentinel (zero for a blank, -1 for a wide continuation, lower for a cluster).
    public int codepoint(int col, int row) { return lines[row].codepoints[col]; }

    /// Complete cluster, or an empty string for a wide continuation.
    public String grapheme(int col, int row) { return lines[row].text(col); }

    /// Hyperlink retained for this cell, if any.
    public @Nullable TerminalHyperlink hyperlink(int col, int row) {
        int id = (int) (lines[row].attrs[col] >>> 16);
        return id == 0 ? null : links.get(id);
    }

    /// Whether the cell requests bold rendering.
    public boolean bold(int x, int y) { return (lines[y].attrs[x] & 1) != 0; }
    /// Whether the cell requests dim rendering.
    public boolean dim(int x, int y) { return (lines[y].attrs[x] & 2) != 0; }
    /// Whether the cell requests italic rendering.
    public boolean italic(int x, int y) { return (lines[y].attrs[x] & 4) != 0; }
    /// Whether the cell requests blink rendering.
    public boolean blink(int x, int y) { return (lines[y].attrs[x] & 8) != 0; }
    /// Whether the cell requests inverse rendering.
    public boolean inverse(int x, int y) { return (lines[y].attrs[x] & 16) != 0; }
    /// Whether the cell requests hidden rendering.
    public boolean hidden(int x, int y) { return (lines[y].attrs[x] & 32) != 0; }
    /// Whether the cell requests strikethrough rendering.
    public boolean strikethrough(int x, int y) { return (lines[y].attrs[x] & 64) != 0; }

    /// Underline shape.
    public TerminalUnderlineStyle underline(int x, int y) { return UNDERLINES[(int) (lines[y].attrs[x] >> 7) & 7]; }

    /// Whether the cell inherits its background.
    public boolean defaultBackground(int x, int y) { return (lines[y].attrs[x] & (3 << 12)) == 0; }

    /// Foreground before inverse video.
    public Color foreground(int x, int y, TerminalColorScheme scheme) {
        return scheme.resolve(lines[y].attrs[x] >> 10, lines[y].fg[x], scheme.foreground());
    }

    /// Background before inverse video.
    public Color background(int x, int y, TerminalColorScheme scheme) {
        return scheme.resolve(lines[y].attrs[x] >> 12, lines[y].bg[x], scheme.background());
    }

    /// Explicit underline color or the inherited text color.
    public Color underlineColor(int x, int y, TerminalColorScheme scheme) {
        return scheme.resolve(lines[y].attrs[x] >> 14, lines[y].ul[x], foreground(x, y, scheme));
    }

    /// Visible text without erased right margins, joining soft wraps.
    public String text() {
        var out = new StringBuilder();
        for (int y = 0; y < rows; y++) {
            if (y > 0 && !softWrapped(y - 1)) out.append('\n');
            int end = columns;
            while (end > 0 && codepoint(end - 1, y) == 0) end--;
            for (int x = 0; x < end; x++) out.append(grapheme(x, y));
        }
        return out.toString();
    }
}
