package org.glavo.oruto.tui;

import org.glavo.oruto.tui.spi.TerminalColorProfile;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Computes minimal synchronized ANSI/VT UTF-8 diffs between consecutive {@link CellBuffer} frames.
@SuppressWarnings("exports")
@NotNullByDefault
public final class AnsiCellDiffer {
    /// Begins synchronized output mode so compliant terminals present frames tear-free.
    private static final byte[] SYNC_START = "\u001b[?2026h".getBytes(StandardCharsets.US_ASCII);
    /// Ends synchronized output mode.
    private static final byte[] SYNC_END = "\u001b[?2026l".getBytes(StandardCharsets.US_ASCII);
    /// Standard 16 ANSI color palette in packed sRGB for nearest-color fallback.
    private static final int @Unmodifiable [] ANSI_16_RGB = {
            0x000000, 0x800000, 0x008000, 0x808000, 0x000080, 0x800080, 0x008080, 0xC0C0C0,
            0x808080, 0xFF0000, 0x00FF00, 0xFFFF00, 0x0000FF, 0xFF00FF, 0x00FFFF, 0xFFFFFF
    };
    /// Six-level RGB cube values used by the xterm 256-color palette (indices 16..231).
    private static final int @Unmodifiable [] CUBE_LEVELS = {0, 95, 135, 175, 215, 255};

    /// Last emitted cell state.
    private final CellBuffer front;
    /// Reusable output buffer avoiding per-frame byte stream allocations.
    private final ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
    /// Scratch buffer for encoding one Unicode codepoint to UTF-8.
    private final byte[] utf8Scratch = new byte[4];
    /// Target color fidelity.
    private final TerminalColorProfile colorProfile;
    /// Forces full repaint on the next {@link #diff(CellBuffer)} call.
    private boolean fullRedraw = true;

    /// Creates a differ targeting the requested terminal dimensions and color profile.
    public AnsiCellDiffer(int columns, int rows, TerminalColorProfile colorProfile) {
        this.front = new CellBuffer(columns, rows);
        this.colorProfile = Objects.requireNonNull(colorProfile, "colorProfile");
    }

    /// Active color fidelity.
    public TerminalColorProfile colorProfile() {
        return colorProfile;
    }

    /// Resizes the retained front buffer and forces a full redraw on the next diff.
    public void resize(int columns, int rows) {
        if (front.columns() != columns || front.rows() != rows) {
            front.resize(columns, rows);
            fullRedraw = true;
        }
    }

    /// Marks every cell dirty so the next frame repaints the entire viewport.
    public void invalidateAll() {
        fullRedraw = true;
    }

    /// Computes minimal ANSI delta bytes from the front buffer to {@code back} and updates the front buffer.
    /// Returns an empty array when no cell changed and {@link #invalidateAll()} was not requested.
    public byte[] diff(CellBuffer back) {
        int cols = back.columns();
        int rows = back.rows();
        if (front.columns() != cols || front.rows() != rows) {
            front.resize(cols, rows);
            fullRedraw = true;
        }

        out.reset();
        boolean force = fullRedraw;
        boolean emittedAny = false;
        int curRow = -1;
        int curCol = -1;
        int curFg = -1;
        int curBg = -1;
        int curAttrs = -1;

        for (int row = 0; row < rows; row++) {
            int rowBase = row * cols;
            for (int col = 0; col < cols; col++) {
                int idx = rowBase + col;
                byte width = back.widthKind[idx];
                if (width == CellBuffer.WIDTH_CONT) {
                    continue;
                }
                int cp = back.codepoints[idx];
                int fg = back.fgRgb[idx];
                int bg = back.bgRgb[idx];
                int attr = back.attrs[idx] & 0xFF;

                boolean changed = force
                        || cp != front.codepoints[idx]
                        || fg != front.fgRgb[idx]
                        || bg != front.bgRgb[idx]
                        || attr != (front.attrs[idx] & 0xFF)
                        || width != front.widthKind[idx];
                if (!changed) {
                    continue;
                }

                if (!emittedAny) {
                    out.write(SYNC_START, 0, SYNC_START.length);
                    emittedAny = true;
                }

                if (row != curRow || col != curCol) {
                    writeCursorMove(row + 1, col + 1);
                    curRow = row;
                    curCol = col;
                }

                if (attr != curAttrs || fg != curFg || bg != curBg) {
                    writeSgr(fg, bg, attr, curFg, curBg, curAttrs);
                    curFg = fg;
                    curBg = bg;
                    curAttrs = attr;
                }

                writeCodepointUtf8(cp == 0 ? ' ' : cp);
                curCol += (width == CellBuffer.WIDTH_WIDE) ? 2 : 1;
            }
        }

        front.copyFrom(back);
        fullRedraw = false;

        if (!emittedAny) {
            return new byte[0];
        }
        // Reset active attributes before closing synchronized output so terminals stay clean.
        writeAscii("\u001b[0m");
        out.write(SYNC_END, 0, SYNC_END.length);
        return out.toByteArray();
    }

    /// Emits a 1-based CSI CUP cursor move sequence.
    private void writeCursorMove(int row1, int col1) {
        out.write('\u001b');
        out.write('[');
        writeInt(row1);
        out.write(';');
        writeInt(col1);
        out.write('H');
    }

    /// Emits minimal SGR attribute and color codes matching the active {@link TerminalColorProfile}.
    private void writeSgr(int fg, int bg, int attr, int curFg, int curBg, int curAttrs) {
        boolean needReset = curAttrs < 0 || (curAttrs & ~attr) != 0;
        boolean started = false;
        out.write('\u001b');
        out.write('[');
        if (needReset) {
            out.write('0');
            started = true;
            curAttrs = 0;
            curFg = -1;
            curBg = -1;
        }
        int addAttrs = attr & ~curAttrs;
        if ((addAttrs & CellBuffer.ATTR_BOLD) != 0) { started = writeParam(started, 1); }
        if ((addAttrs & CellBuffer.ATTR_DIM) != 0) { started = writeParam(started, 2); }
        if ((addAttrs & CellBuffer.ATTR_ITALIC) != 0) { started = writeParam(started, 3); }
        if ((addAttrs & CellBuffer.ATTR_UNDERLINE) != 0) { started = writeParam(started, 4); }
        if ((addAttrs & CellBuffer.ATTR_REVERSE) != 0) { started = writeParam(started, 7); }
        if ((addAttrs & CellBuffer.ATTR_STRIKETHROUGH) != 0) { started = writeParam(started, 9); }

        if (colorProfile != TerminalColorProfile.MONOCHROME) {
            if (fg != curFg) {
                started = writeColorParam(started, fg, false);
            }
            if (bg != curBg) {
                started = writeColorParam(started, bg, true);
            }
        }
        out.write('m');
    }

    /// Emits a foreground or background color parameter downgraded for {@link #colorProfile}.
    private boolean writeColorParam(boolean started, int rgb, boolean background) {
        if (started) out.write(';');
        int r = (rgb >>> 16) & 0xFF;
        int g = (rgb >>> 8) & 0xFF;
        int b = rgb & 0xFF;
        switch (colorProfile) {
            case TRUECOLOR -> {
                writeInt(background ? 48 : 38);
                out.write(';');
                out.write('2');
                out.write(';');
                writeInt(r);
                out.write(';');
                writeInt(g);
                out.write(';');
                writeInt(b);
            }
            case ANSI_256 -> {
                writeInt(background ? 48 : 38);
                out.write(';');
                out.write('5');
                out.write(';');
                writeInt(toAnsi256(r, g, b));
            }
            case ANSI_16 -> {
                int idx = toAnsi16(r, g, b);
                int base = background ? (idx < 8 ? 40 : 100) : (idx < 8 ? 30 : 90);
                writeInt(base + (idx & 7));
            }
            case MONOCHROME -> {}
        }
        return true;
    }

    /// Maps 24-bit RGB to the nearest xterm 256-color index (6x6x6 cube + 24 grayscale ramp).
    public static int toAnsi256(int r, int g, int b) {
        // Check grayscale ramp candidate first.
        int avg = (r + g + b) / 3;
        int grayIdx;
        int grayRgb;
        if (avg < 8) {
            grayIdx = 16;
            grayRgb = 0;
        } else if (avg > 248) {
            grayIdx = 231;
            grayRgb = 255;
        } else {
            int step = Math.clamp(Math.round((avg - 8) / 10f), 0, 23);
            grayIdx = 232 + step;
            grayRgb = 8 + step * 10;
        }
        int grayDist = distSq(r, g, b, grayRgb, grayRgb, grayRgb);

        // Compare against nearest 6x6x6 color cube entry.
        int ri = nearestCubeIndex(r);
        int gi = nearestCubeIndex(g);
        int bi = nearestCubeIndex(b);
        int cubeIdx = 16 + 36 * ri + 6 * gi + bi;
        int cubeDist = distSq(r, g, b, CUBE_LEVELS[ri], CUBE_LEVELS[gi], CUBE_LEVELS[bi]);

        return grayDist < cubeDist ? grayIdx : cubeIdx;
    }

    /// Maps 24-bit RGB to the nearest classic 16-color ANSI palette index.
    public static int toAnsi16(int r, int g, int b) {
        int best = 0;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < ANSI_16_RGB.length; i++) {
            int c = ANSI_16_RGB[i];
            int d = distSq(r, g, b, (c >>> 16) & 0xFF, (c >>> 8) & 0xFF, c & 0xFF);
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }

    /// Finds the closest index into {@link #CUBE_LEVELS}.
    private static int nearestCubeIndex(int value) {
        int best = 0;
        int bestDiff = Math.abs(value - CUBE_LEVELS[0]);
        for (int i = 1; i < CUBE_LEVELS.length; i++) {
            int diff = Math.abs(value - CUBE_LEVELS[i]);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = i;
            }
        }
        return best;
    }

    /// Squared Euclidean distance in sRGB space.
    private static int distSq(int r1, int g1, int b1, int r2, int g2, int b2) {
        int dr = r1 - r2;
        int dg = g1 - g2;
        int db = b1 - b2;
        return dr * dr + dg * dg + db * db;
    }

    /// Appends one semicolon-separated integer parameter.
    private boolean writeParam(boolean started, int value) {
        if (started) out.write(';');
        writeInt(value);
        return true;
    }

    /// Appends a non-negative base-10 integer without allocating strings.
    private void writeInt(int value) {
        if (value >= 100) {
            out.write('0' + (value / 100));
            value %= 100;
            out.write('0' + (value / 10));
            out.write('0' + (value % 10));
        } else if (value >= 10) {
            out.write('0' + (value / 10));
            out.write('0' + (value % 10));
        } else {
            out.write('0' + value);
        }
    }

    /// Appends an ASCII literal string.
    private void writeAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            out.write(s.charAt(i));
        }
    }

    /// Encodes one Unicode codepoint directly into UTF-8 bytes without allocating strings.
    private void writeCodepointUtf8(int cp) {
        if (cp < 0x80) {
            out.write(cp);
        } else if (cp < 0x800) {
            utf8Scratch[0] = (byte) (0xC0 | (cp >>> 6));
            utf8Scratch[1] = (byte) (0x80 | (cp & 0x3F));
            out.write(utf8Scratch, 0, 2);
        } else if (cp < 0x10000) {
            utf8Scratch[0] = (byte) (0xE0 | (cp >>> 12));
            utf8Scratch[1] = (byte) (0x80 | ((cp >>> 6) & 0x3F));
            utf8Scratch[2] = (byte) (0x80 | (cp & 0x3F));
            out.write(utf8Scratch, 0, 3);
        } else {
            utf8Scratch[0] = (byte) (0xF0 | (cp >>> 18));
            utf8Scratch[1] = (byte) (0x80 | ((cp >>> 12) & 0x3F));
            utf8Scratch[2] = (byte) (0x80 | ((cp >>> 6) & 0x3F));
            utf8Scratch[3] = (byte) (0x80 | (cp & 0x3F));
            out.write(utf8Scratch, 0, 4);
        }
    }
}
