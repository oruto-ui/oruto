package org.glavo.oruto.font.internal.autohint;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.font.FontFace;
import org.jetbrains.annotations.Unmodifiable;

/// Representative outlines for measuring flat, rounded, baseline and descending edges.
@NotNullByDefault
public enum AutoHintScript {
    LATIN("THEZ", "OCQS", "xz", "roesc", "HEZLP", "O0oec", "pqgjy"),
    GREEK("\u0395\u0397\u03a4", "\u039f\u0398", "\u03c0\u03b9", "\u03bf\u03b5", "\u0395\u0397", "\u039f", "\u03c1\u03bc"),
    CYRILLIC("\u0415\u041d\u0422", "\u041e\u0421", "\u043d\u0445", "\u043e\u0435", "\u0415\u041d", "\u041e", "\u0440\u0443"),
    CJK("\u7684\u4e00\u56fd\u662f\u5728", "\u4ed6\u4eec\u4f60\u6765"),
    HANGUL("\uac00\ub098\ub2e4\ub77c", "\uac00\ub098\ub2e4\ub77c"),
    ARABIC("\u0627\u0625\u0644\u0622", "\u0633\u0635\u0642"),
    HEBREW("\u05d1\u05d3\u05d4\u05d7\u05db\u05dd", "\u05d1\u05d3\u05d4\u05d7\u05da"),
    INDIC("\u0915\u092e\u0924\u0928\u092a", "\u0915\u092e\u0924\u0928\u092a"),
    MONGOLIAN("", ""),
    DEFAULT("", "");

    /// Fixed reference sets in cap, x-height, baseline and descender order.
    final String @Unmodifiable [] references;

    /// Builds a profile with independent flat and rounded references.
    AutoHintScript(String... refs) { references = refs; }

    /// Profiles without a lowercase height use the same box references for both edge types.
    AutoHintScript(String top, String bottom) { this(top, top, "", "", bottom, bottom, ""); }

    /// Identifies scripts fitted on the explicit TrueType control polygon.
    public static boolean usesDeviceGrid(int script) {
        return script == LATIN.ordinal() || script == GREEK.ordinal() || script == CYRILLIC.ordinal()
                || script == CJK.ordinal() || script == HANGUL.ordinal()
                || script == HEBREW.ordinal() || script == ARABIC.ordinal();
    }

    /// Groups scripts with comparable horizontal stroke structure.
    private static AutoHintScript script(int cp) {
        return switch (Character.UnicodeScript.of(cp)) {
            case LATIN -> LATIN;
            case COMMON -> cp < 0x300 ? LATIN : DEFAULT;
            case GREEK -> GREEK;
            case CYRILLIC -> CYRILLIC;
            case HAN, HIRAGANA, KATAKANA, BOPOMOFO -> CJK;
            case HANGUL -> HANGUL;
            case ARABIC, SYRIAC, THAANA -> ARABIC;
            case HEBREW -> HEBREW;
            case DEVANAGARI, BENGALI, GURMUKHI, GUJARATI, TAMIL, TELUGU, KANNADA, MALAYALAM -> INDIC;
            case MONGOLIAN -> MONGOLIAN;
            default -> DEFAULT;
        };
    }

    /// Compact mapping shared by every variation of a face. Unencoded glyphs use the unique dominant script or the default profile.
    public static byte @Unmodifiable [] classify(FontFace face) {
        byte[] result = new byte[face.glyphCount()];
        var ids = new java.util.ArrayList<Integer>(result.length);
        for (int i = 1; i < result.length; i++) ids.add(i);
        int[] counts = new int[values().length];
        for (var entry : face.unicodeMappingsForGlyphs(ids).entrySet()) {
            int id = script(entry.getValue()).ordinal();
            result[entry.getKey()] = (byte) (id + 1);
            counts[id]++;
        }
        // The order of the reverse cmap is unspecified. A tie gives no evidence for one script.
        int dominant = DEFAULT.ordinal(), most = 0;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] < most) continue;
            dominant = counts[i] == most ? DEFAULT.ordinal() : i;
            most = counts[i];
        }
        // Contextual Mongolian forms often have no cmap entry in Latin-dominant faces.
        int fallback = dominant;
        if (counts[MONGOLIAN.ordinal()] != 0 && dominant != MONGOLIAN.ordinal()) fallback += counts.length;
        for (int i = 0; i < result.length; i++) result[i] = result[i] == 0 ? (byte) fallback : (byte) (result[i] - 1);
        return result;
    }
}
