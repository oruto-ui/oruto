package org.glavo.oruto.text;

import org.jetbrains.annotations.*;

/// Southeast Asian and Tibetan decomposition and stacking rules.
@NotNullByDefault
final class UseShaper {
    private UseShaper() {}

    static boolean supported(int cp) {
        return cp >= 0xd80 && cp <= 0x109f || cp >= 0x1780 && cp <= 0x17ff
                || cp >= 0xa9e0 && cp <= 0xa9ff || cp >= 0xaa60 && cp <= 0xaa7f;
    }

    static boolean stacker(int cp) {
        return cp == 0x1039 || cp == 0x17d2 || cp == 0xdca;
    }

    static int split(int cp) {
        return switch (cp) {
            case 0xe33 -> 0x0e4d0e32;
            case 0xeb3 -> 0x0ecd0eb2;
            default -> 0;
        };
    }

    /// Thai and Lao leading vowels belong to the next syllable.
    static boolean leadingVowel(int cp) {
        return cp >= 0xe40 && cp <= 0xe44 || cp >= 0xec0 && cp <= 0xec4;
    }
}
