package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Fast, allocation-free codepoint classifier for CJK micro-typography and hanging punctuation.
@NotNullByDefault
final class CJKTypography {
    /// Non-instantiable helper.
    private CJKTypography() {}

    /// Returns true for CJK ideographs, extensions, Hiragana, Katakana, and Bopomofo.
    static boolean isIdeograph(int cp) {
        return Character.isIdeographic(cp)
                || (cp >= 0x3040 && cp <= 0x30FF) // Hiragana & Katakana
                || (cp >= 0x3100 && cp <= 0x312F) // Bopomofo
                || (cp >= 0x31A0 && cp <= 0x31BF) // Bopomofo Extended
                || (cp >= 0x31F0 && cp <= 0x31FF) // Katakana Phonetic Extensions
                || (cp >= 0x3400 && cp <= 0x4DBF) // CJK Extension A
                || (cp >= 0x4E00 && cp <= 0x9FFF) // CJK Unified Ideographs
                || (cp >= 0xF900 && cp <= 0xFAFF) // CJK Compatibility Ideographs
                || (cp >= 0x20000 && cp <= 0x323AF);
    }

    /// Returns true for Latin letters and ASCII decimal digits.
    static boolean isAlphaNum(int cp) {
        return (cp >= '0' && cp <= '9')
                || (cp >= 'A' && cp <= 'Z')
                || (cp >= 'a' && cp <= 'z')
                || (cp >= 0x00C0 && cp <= 0x024F && Character.isLetter(cp));
    }

    /// Returns true when {@code 0.125 em} optical spacing should be inserted between {@code left} and {@code right}.
    static boolean needsAutospace(int left, int right) {
        return (isIdeograph(left) && isAlphaNum(right))
                || (isAlphaNum(left) && isIdeograph(right));
    }

    /// Returns true for full-width opening brackets and quotes eligible for leading trim.
    static boolean isFullwidthOpen(int cp) {
        return switch (cp) {
            case 0xFF08, // （
                 0x300C, // 「
                 0x300E, // 『
                 0x300A, // 《
                 0x3008, // 〈
                 0x3010, // 【
                 0x3014, // 〔
                 0x3016, // 〖
                 0x3018, // 〘
                 0x301A, // 〚
                 0xFF3B, // ［
                 0xFF5B  // ｛
                 -> true;
            default -> false;
        };
    }

    /// Returns true for full-width closing brackets and quotes eligible for trailing compression.
    static boolean isFullwidthClose(int cp) {
        return switch (cp) {
            case 0xFF09, // ）
                 0x300D, // 」
                 0x300F, // 』
                 0x300B, // 》
                 0x3009, // 〉
                 0x3011, // 】
                 0x3015, // 〕
                 0x3017, // 〗
                 0x3019, // 〙
                 0x301B, // 〛
                 0xFF3D, // ］
                 0xFF5D  // ｝
                 -> true;
            default -> false;
        };
    }

    /// Returns true for full-width stops and sentence/clause punctuation.
    static boolean isFullwidthStop(int cp) {
        return switch (cp) {
            case 0x3002, // 。
                 0x3001, // 、
                 0xFF0C, // ，
                 0xFF0E, // ．
                 0xFF01, // ！
                 0xFF1F, // ？
                 0xFF1A, // ：
                 0xFF1B  // ；
                 -> true;
            default -> false;
        };
    }

    /// Returns true for trailing punctuation eligible to hang past the line-end boundary.
    static boolean isHangingEnd(int cp) {
        return switch (cp) {
            case ',', '.', 0x3002, 0x3001, 0xFF0C, 0xFF0E,
                 0x201D, 0x2019, 0x300D, 0x300F, 0xFF09 -> true;
            default -> false;
        };
    }

    /// Returns true when {@code left} should have its trailing {@code 0.5 em} whitespace trimmed before {@code right}.
    static boolean shouldTrimTrailing(int left, int right) {
        return (isFullwidthClose(left) || isFullwidthStop(left))
                && (isFullwidthOpen(right) || isFullwidthClose(right));
    }

    /// Returns true when {@code right} should have its leading {@code 0.5 em} whitespace trimmed after {@code left}.
    static boolean shouldTrimLeadingAfter(int left, int right) {
        return isFullwidthOpen(right)
                && (isFullwidthOpen(left) || isFullwidthClose(left) || isFullwidthStop(left));
    }

    /// Returns true for ASCII space or non-breaking space affected by {@code wordSpacing}.
    static boolean isWordSpace(int cp) {
        return cp == ' ' || cp == '\u00A0';
    }
}
