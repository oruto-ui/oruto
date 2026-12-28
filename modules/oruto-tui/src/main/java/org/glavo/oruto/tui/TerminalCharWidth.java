package org.glavo.oruto.tui;

import org.glavo.oruto.text.unicode.UnicodeProperties;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java Unicode East Asian cell-width helper delegating to {@link UnicodeProperties#terminalCellWidth(int)}.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TerminalCharWidth {
    /// Static helper only.
    private TerminalCharWidth() {}

    /// Returns {@code 0} for combining/control/format characters, {@code 2} for wide CJK/fullwidth/emoji glyphs,
    /// and {@code 1} otherwise.
    public static int cellWidth(int cp) {
        return UnicodeProperties.terminalCellWidth(cp);
    }
}
