package org.glavo.oruto.terminal.internal;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.text.unicode.UnicodeProperties;

/// Terminal width of a leading scalar using the same Unicode version as text layout.
@NotNullByDefault
final class TerminalCharWidth {
    /// Static helper only.
    private TerminalCharWidth() {}

    /// Ambiguous characters occupy one cell. A following combining mark never advances the cursor.
    static int cellWidth(int cp) {
        if (cp < 127) return 1;
        if (cp < 160 || Character.getType(cp) == Character.FORMAT || UnicodeProperties.isCombiningMark(cp)) return 0;
        if (UnicodeProperties.isEmojiPresentation(cp)) return 2;
        return switch (UnicodeProperties.eastAsianWidth(cp)) {
            case F, W -> 2;
            default -> 1;
        };
    }
}
