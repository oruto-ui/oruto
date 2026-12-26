package org.glavo.oruto.tui;

import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java Unicode East Asian cell-width estimator for terminal grids.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TerminalCharWidth {
    /// Static helper only.
    private TerminalCharWidth() {}

    /// Returns {@code 0} for combining/control characters, {@code 2} for wide CJK/fullwidth glyphs, and {@code 1} otherwise.
    public static int cellWidth(int cp) {
        if (cp <= 0 || cp == 0x7F || (cp < 0x20) || (cp >= 0x80 && cp < 0xA0)) {
            return 0;
        }
        // Fast path for printable ASCII.
        if (cp < 0x7F) {
            return 1;
        }
        // Fast path for box drawing, block elements, geometric shapes, and Braille patterns.
        if (cp >= 0x2500 && cp <= 0x28FF) {
            return 1;
        }
        if (isZeroWidth(cp)) {
            return 0;
        }
        if (isWide(cp)) {
            return 2;
        }
        return 1;
    }

    /// Identifies non-spacing combining marks and zero-width format characters.
    private static boolean isZeroWidth(int cp) {
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK
                || type == Character.ENCLOSING_MARK
                || type == Character.FORMAT;
    }

    /// Identifies East Asian Wide (W) and Fullwidth (F) ranges plus common wide emoji blocks.
    private static boolean isWide(int cp) {
        return (cp >= 0x1100 && cp <= 0x115F)     // Hangul Jamo init. consonants
                || (cp >= 0x2329 && cp <= 0x232A) // Angle brackets
                || (cp >= 0x2E80 && cp <= 0x303E) // CJK Radicals .. Symbols & Punctuation
                || (cp >= 0x3040 && cp <= 0x33FF) // Hiragana, Katakana, Bopomofo, Hangul Compat., CJK Compat.
                || (cp >= 0x3400 && cp <= 0x4DBF) // CJK Unified Ideographs Extension A
                || (cp >= 0x4E00 && cp <= 0x9FFF) // CJK Unified Ideographs
                || (cp >= 0xA000 && cp <= 0xA4CF) // Yi Syllables & Radicals
                || (cp >= 0xAC00 && cp <= 0xD7A3) // Hangul Syllables
                || (cp >= 0xF900 && cp <= 0xFAFF) // CJK Compatibility Ideographs
                || (cp >= 0xFE10 && cp <= 0xFE19) // Vertical Forms
                || (cp >= 0xFE30 && cp <= 0xFE6F) // CJK Compatibility Forms & Small Variants
                || (cp >= 0xFF01 && cp <= 0xFF60) // Fullwidth Forms
                || (cp >= 0xFFE0 && cp <= 0xFFE6) // Fullwidth Symbol Variants
                || (cp >= 0x1F300 && cp <= 0x1F64F) // Misc Symbols, Pictographs & Emoticons
                || (cp >= 0x1F680 && cp <= 0x1F6FF) // Transport & Map Symbols
                || (cp >= 0x1F900 && cp <= 0x1F9FF) // Supplemental Symbols & Pictographs
                || (cp >= 0x1FA70 && cp <= 0x1FAFF) // Symbols & Pictographs Extended-A
                || (cp >= 0x20000 && cp <= 0x2FFFD) // CJK Extensions B-F
                || (cp >= 0x30000 && cp <= 0x3FFFD); // CJK Extensions G-I
    }
}
