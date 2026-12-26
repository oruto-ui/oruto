package org.glavo.oruto.text;

import org.jetbrains.annotations.*;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.base.resource.GlyphOrientation;

/// Modern syllable composition and positional forms for uncomposed and historic Jamo.
@NotNullByDefault
final class HangulShaper {
    static final int L = 512, V = 1024, T = 2048;

    private HangulShaper() {}

    static int form(int cp) {
        if (cp >= 0x1100 && cp <= 0x115f || cp >= 0xa960 && cp <= 0xa97c) return L;
        if (cp >= 0x1160 && cp <= 0x11a7 || cp >= 0xd7b0 && cp <= 0xd7c6) return V;
        if (cp >= 0x11a8 && cp <= 0x11ff || cp >= 0xd7cb && cp <= 0xd7fb) return T;
        return 0;
    }

    /// Returns the modern syllable or zero for a sequence requiring positional forms.
    static int compose(String text, int start, int end) {
        int base = text.charAt(start), i = start + 1;
        if (base >= 0x1100 && base <= 0x1112 && i < end) {
            int vowel = text.charAt(i++) - 0x1161;
            if (vowel < 0 || vowel >= 21) return 0;
            base = 0xac00 + ((base - 0x1100) * 21 + vowel) * 28;
        }
        if (base < 0xac00 || base > 0xd7a3) return 0;
        if (i < end && (base - 0xac00) % 28 == 0) {
            int trailing = text.charAt(i) - 0x11a7;
            if (trailing > 0 && trailing < 28) {
                base += trailing;
                i++;
            }
        }
        return i == end ? base : 0;
    }

    static void map(ShapingBuffer b, FontFace face, String s, int start, int end, int mask, GlyphOrientation o) {
        int last = end;
        while (last > start && (s.charAt(last - 1) == 0x302e || s.charAt(last - 1) == 0x302f)) last--;
        for (int i = last; i < end; i++) b.add(face.glyphId(s.charAt(i)), start, end, 1, mask, o);
        if (last == start) return;
        int syllable = compose(s, start, last);
        if (syllable != 0 && face.glyphId(syllable) != 0) {
            b.add(face.glyphId(syllable), start, end, 1, mask, o);
            return;
        }
        for (int i = start; i < last;) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp >= 0xac00 && cp <= 0xd7a3 && face.glyphId(cp) == 0) {
                int n = cp - 0xac00;
                b.add(face.glyphId(0x1100 + n / 588), start, end, 1, mask | L, o);
                b.add(face.glyphId(0x1161 + n / 28 % 21), start, end, 1, mask | V, o);
                if (n % 28 != 0) b.add(face.glyphId(0x11a7 + n % 28), start, end, 1, mask | T, o);
            } else if (!org.glavo.oruto.text.unicode.UnicodeProperties.isDefaultIgnorable(cp))
                b.add(face.glyphId(cp), start, end, 1, mask | form(cp), o);
        }
    }
}
