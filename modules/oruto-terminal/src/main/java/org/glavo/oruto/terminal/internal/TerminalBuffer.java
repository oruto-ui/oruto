package org.glavo.oruto.terminal.internal;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.terminal.*;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import org.glavo.oruto.text.unicode.UnicodeProperties;
import org.jetbrains.annotations.Nullable;
import java.util.*;

/// Writer-owned terminal state. Absolute rows survive normal scrolling and history eviction.
@NotNullByDefault
public final class TerminalBuffer {
    /// Independent grid, history, margins and input state for one screen.
    @NotNullByDefault
    public static final class Screen {
        /// Physical storage, allocated lazily for retained history.
        private final @Nullable TerminalLine[] ring;
        /// Index of the oldest physical row.
        private int head;
        /// Count of retained rows including the display.
        private int size;
        /// Oldest retained absolute row.
        public long origin;
        /// Grid dimensions.
        public final int columns, rows;
        /// Cursor in the active viewport.
        public int x, y;
        /// Inclusive scroll margins.
        int top, bottom;
        /// Cursor and rendition saved by DECSC.
        private int savedX, savedY, savedFg, savedBg, savedUl;
        /// Saved rendition flags.
        private long savedAttrs;
        /// Current rendition and hyperlink.
        long attrs;
        /// Current color channels.
        int fg, bg, ul;
        /// Cursor has just filled the right margin.
        boolean pending;
        /// Guest keyboard protocol flags.
        public int kitty;
        /// Independent kitty flag stack.
        final ArrayDeque<Integer> stack = new ArrayDeque<>();
        /// Retained command boundaries.
        public final ArrayDeque<TerminalCommandMarker> markers = new ArrayDeque<>();
        /// Streaming cluster context, including regional indicator parity and emoji joiners.
        final GraphemeBreaker.State clusters = new GraphemeBreaker.State();
        /// Horizontal tab stops.
        final BitSet tabs = new BitSet();

        /// Starts with an empty allocation and default margins.
        Screen(int columns, int rows, int history) {
            this.columns = columns;
            this.rows = rows;
            bottom = rows - 1;
            ring = new TerminalLine[Math.addExact(history, rows)];
            for (int i = 8; i < columns; i += 8) tabs.set(i);
        }

        /// Number of rows above the display.
        public int history() { return size - rows; }

        /// Absolute first display row.
        public long first() { return origin + history(); }

        /// Returns a retained row.
        public TerminalLine line(long absolute) {
            long pos = absolute - origin;
            if (pos < 0 || pos >= size) throw new IndexOutOfBoundsException();
            return Objects.requireNonNull(ring[(head + (int) pos) % ring.length]);
        }

        /// Screen-relative row.
        TerminalLine row(int index) { return line(first() + index); }

        /// Exchanges a display row for region scrolling.
        private void assign(int index, TerminalLine line) { ring[(head + history() + index) % ring.length] = line; }

        /// Adds a row, recycling the oldest allocation at capacity.
        private TerminalLine append() {
            int index = (head + size) % ring.length;
            @Nullable var line = ring[index];
            if (line == null) ring[index] = line = new TerminalLine(columns);
            else line.erase(0, columns, 0, 0);
            if (size < ring.length) size++;
            else {
                origin++;
                head = (head + 1) % ring.length;
                while (!markers.isEmpty() && markers.getFirst().absoluteRow() < origin) markers.removeFirst();
            }
            return line;
        }

        /// Ensures the viewport is fully populated.
        Screen fill() {
            while (size < rows) append();
            return this;
        }

        /// Moves within the viewport and cancels delayed wrap.
        void move(int col, int row) {
            clusters.reset();
            x = Math.clamp(col, 0, columns - 1);
            y = Math.clamp(row, 0, rows - 1);
            pending = false;
        }

        /// Saves the pen, including the active hyperlink.
        void save() {
            savedX = x;
            savedY = y;
            savedAttrs = attrs;
            savedFg = fg;
            savedBg = bg;
            savedUl = ul;
        }

        /// Restores saved coordinates within the current dimensions.
        void restore() {
            move(savedX, savedY);
            attrs = savedAttrs;
            fg = savedFg;
            bg = savedBg;
            ul = savedUl;
        }

        /// Positive distances scroll toward the top, negative toward the bottom.
        void scroll(int from, int distance, boolean keep) {
            if (from > bottom) return;
            int count = Math.min(bottom - from + 1, Math.abs(distance));
            while (count-- > 0) {
                TerminalLine blank;
                if (distance > 0 && keep && from == 0 && bottom == rows - 1) {
                    blank = append();
                } else if (distance > 0) {
                    blank = row(from);
                    for (int i = from; i < bottom; i++) assign(i, row(i + 1));
                    assign(bottom, blank);
                } else {
                    blank = row(bottom);
                    for (int i = bottom; i > from; i--) assign(i, row(i - 1));
                    assign(from, blank);
                }
                blank.erase(0, columns, attrs, bg);
            }
        }

        /// Advances one row within the current margins.
        void index(boolean reverse) {
            pending = false;
            if (reverse && y == top) scroll(top, -1, false);
            else if (!reverse && y == bottom) scroll(top, 1, true);
            else move(x, y + (reverse ? -1 : 1));
        }

        /// Erases a portion of the viewport or the retained history.
        void erase(int mode, boolean display) {
            if (mode == 3 && display) {
                while (size > rows) {
                    ring[head] = null;
                    head = (head + 1) % ring.length;
                    size--;
                    origin++;
                }
                markers.removeIf(m -> m.absoluteRow() < origin);
                return;
            }
            if (mode < 0 || mode > 2) return;
            int first = display && mode != 0 ? 0 : y;
            int last = display && mode != 1 ? rows - 1 : y;
            for (int i = first; i <= last; i++) {
                row(i).erase(i == y && mode == 0 ? x : 0, i == y && mode == 1 ? x + 1 : columns, attrs, bg);
            }
            pending = false;
        }

        /// Shifts a character range without leaving orphan wide-cell halves.
        void shift(int amount, boolean insert) {
            pending = false;
            int n = Math.min(columns - x, amount);
            var line = row(y);
            if (line.codepoints[x] == -1) line.erase(x, x + 1, attrs, bg);
            int cut = insert ? columns - n : x + n;
            if (cut < columns && line.codepoints[cut] == -1) line.erase(cut, cut + 1, attrs, bg);
            line.copy(line, insert ? x : x + n, insert ? x + n : x, columns - x - n);
            if (insert) line.erase(x, x + n, attrs, bg);
            else line.erase(columns - n, columns, attrs, bg);
        }

        /// Rewraps soft lines, preserving cell channels, wide pairs and cursor position.
        Screen resize(int width, int height, int history) {
            var next = new Screen(width, height, history);
            next.origin = origin;
            next.kitty = kitty;
            next.stack.addAll(stack);
            next.attrs = attrs;
            next.fg = fg;
            next.bg = bg;
            next.ul = ul;
            next.savedX = savedX;
            next.savedY = savedY;
            next.savedAttrs = savedAttrs;
            next.savedFg = savedFg;
            next.savedBg = savedBg;
            next.savedUl = savedUl;
            next.tabs.clear(0, Math.min(columns, width));
            for (int i = tabs.nextSetBit(0); i >= 0 && i < width; i = tabs.nextSetBit(i + 1)) next.tabs.set(i);
            int limit = size;
            while (limit > history() + y + 1 && line(origin + limit - 1).end() == 0) limit--;
            int out = 0;
            var target = next.append();
            long cursor = next.origin;
            var iterator = markers.iterator();
            @Nullable var marker = iterator.hasNext() ? iterator.next() : null;
            for (int i = 0; i < limit; i++) {
                var src = line(origin + i);
                while (marker != null && marker.absoluteRow() == origin + i) {
                    next.markers.add(new TerminalCommandMarker(next.origin + next.size - 1, marker.state(), marker.exitCode()));
                    marker = iterator.hasNext() ? iterator.next() : null;
                }
                int pos = i == history() + y ? x + (pending ? 1 : 0) : -1;
                int end = Math.max(src.end(), pos);
                for (int j = 0; j <= end;) {
                    int span = j + 1 < end && src.codepoints[j + 1] == -1 ? 2 : 1;
                    if (j < end && out + span > width) {
                        target.wrap();
                        target = next.append();
                        out = 0;
                    }
                    if (pos == j || span == 2 && pos == j + 1) {
                        cursor = next.origin + next.size - 1;
                        next.x = Math.min(out + pos - j, width - 1);
                        next.pending = out == width;
                    }
                    if (j == end) break;
                    target.copy(src, j, out, span);
                    out += span;
                    j += span;
                }
                if (!src.softWrapped && i + 1 < limit) {
                    target = next.append();
                    out = 0;
                }
            }
            next.fill();
            next.y = Math.clamp(cursor - next.first(), 0, height - 1);
            return next;
        }
    }

    /// Maximum number of lines retained above the primary screen.
    private final int history;
    /// Primary display retained while alternate content is visible.
    private Screen primary;
    /// Currently addressed display.
    public Screen screen;
    /// Active DEC input and presentation modes.
    public boolean applicationCursor, mousePress, mouseDrag, mouseMotion, sgrMouse, focusReporting,
            bracketedPaste, sync, reportScheme, insert, originMode;
    /// Default enabled modes.
    public boolean wrap = true, cursorVisible = true;
    /// Current cursor shape.
    public TerminalCursorStyle cursorStyle = TerminalCursorStyle.BLINKING_BLOCK;
    /// Window and directory metadata.
    public String title = "", cwd = "";
    /// Last task update.
    public TerminalProgress progress = new TerminalProgress(TerminalProgress.State.HIDDEN, 0);
    /// Bounded link dictionary in recently accessed order.
    public final Map<Integer, TerminalHyperlink> links = new LinkedHashMap<>(32, .75f, true);
    /// Next nonzero 20-bit link identity.
    private int linkId;

    /// Creates a primary grid with bounded scrollback.
    public TerminalBuffer(int columns, int rows, int history) {
        checkSize(columns, rows);
        if (history < 0) throw new IllegalArgumentException("Negative history");
        this.history = history;
        primary = screen = new Screen(columns, rows, history).fill();
    }

    /// Rejects degenerate dimensions.
    private static void checkSize(int columns, int rows) {
        if (columns < 2 || rows < 1 || (long) columns * rows > 16_777_216) {
            throw new IllegalArgumentException("Invalid terminal grid");
        }
    }

    /// Restores both input and display defaults on RIS.
    void reset() {
        primary = screen = new Screen(primary.columns, primary.rows, history).fill();
        applicationCursor = mousePress = mouseDrag = mouseMotion = sgrMouse = focusReporting = false;
        bracketedPaste = sync = reportScheme = insert = originMode = false;
        wrap = cursorVisible = true;
        cursorStyle = TerminalCursorStyle.BLINKING_BLOCK;
        links.clear();
    }

    /// Whether history is hidden by an alternate screen.
    public boolean alternate() { return screen != primary; }

    /// Selects a clean alternate display or restores the complete primary display.
    void alternate(boolean enable) {
        if (enable == alternate()) return;
        screen = enable ? new Screen(primary.columns, primary.rows, 0).fill() : primary;
    }

    /// Resizes both displays while retaining logical lines.
    public void resize(int columns, int rows) {
        checkSize(columns, rows);
        if (screen.columns == columns && screen.rows == rows) return;
        boolean alt = alternate();
        primary = primary.resize(columns, rows, history);
        screen = alt ? screen.resize(columns, rows, 0) : primary;
    }

    /// Assigns a hyperlink to subsequently printed cells, or closes the current link.
    void link(String params, String uri) {
        screen.attrs &= 0xffff;
        if (uri.isEmpty()) return;
        if (links.size() >= 1024) links.remove(links.keySet().iterator().next());
        linkId = linkId % 0xfffff + 1;
        links.put(linkId, new TerminalHyperlink(linkId, uri, params.isEmpty() ? null : params));
        screen.attrs |= (long) linkId << 16;
    }

    /// Prints a scalar, applying delayed wrap, zero-width combining and wide-cell boundaries.
    void print(int cp) {
        var s = screen;
        var line = s.row(s.y);
        int prev = s.pending ? s.x : s.x - 1;
        if (prev >= 0 && line.codepoints[prev] == -1) prev--;
        int width = UnicodeProperties.terminalCellWidth(cp);
        if (cp < 127) s.clusters.reset();
        boolean continuation = cp >= 127 && !s.clusters.accept(cp);
        if (width == 0 || continuation) {
            if (prev >= 0) {
                line.combine(prev, cp);
                // Emoji presentation and keycap selectors can widen an initially narrow scalar.
                if ((cp == 0xfe0f || cp == 0x20e3) && !s.pending && s.x == prev + 1) {
                    line.set(s.x++, -1, s.attrs, s.fg, s.bg, s.ul);
                    s.pending = s.x == s.columns;
                    if (s.pending) s.x--;
                }
            }
            return;
        }
        if (s.pending || s.x + width > s.columns) {
            if (wrap) {
                line.wrap();
                s.index(false);
                s.x = 0;
                line = s.row(s.y);
                if (cp >= 127) {
                    s.clusters.reset();
                    s.clusters.accept(cp);
                }
            } else s.x = s.columns - width;
        }
        if (insert) s.shift(width, true);
        if (line.codepoints[s.x] == -1 || s.x + width < s.columns && line.codepoints[s.x + width] == -1) {
            line.erase(s.x, s.x + width, 0, 0);
        }
        line.set(s.x++, cp, s.attrs, s.fg, s.bg, s.ul);
        if (width == 2) line.set(s.x++, -1, s.attrs, s.fg, s.bg, s.ul);
        s.pending = s.x == s.columns;
        if (s.pending) s.x--;
    }

    /// Copies an inclusive range, joining wrapped text and retaining rectangular padding.
    public String select(long a, int x, long b, int y, boolean rectangular) {
        var s = screen;
        if (a > b || a == b && x > y) return select(b, y, a, x, rectangular);
        var out = new StringBuilder();
        long last = Math.min(b, s.first() + s.rows - 1);
        for (long row = Math.max(a, s.origin); row <= last; row++) {
            var line = s.line(row);
            int left = Math.max(0, rectangular ? Math.min(x, y) : row == a ? x : 0);
            int right = Math.min(s.columns - 1, rectangular ? Math.max(x, y) : row == b ? y : s.columns - 1);
            if (!rectangular) right = Math.min(right, line.end() - 1);
            if (left <= right && line.codepoints[left] == -1) left--;
            for (int i = left; i <= right; i++) out.append(line.text(i));
            if (row < last && (rectangular || !line.softWrapped)) out.append('\n');
        }
        return out.toString();
    }
}
