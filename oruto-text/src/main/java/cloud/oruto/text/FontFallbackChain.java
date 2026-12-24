package cloud.oruto.text;

import cloud.oruto.text.unicode.UnicodeProperties;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Ordered fonts. Missing characters use the primary face's .notdef.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FontFallbackChain {
    /// Nonempty snapshot in priority order.
    private final @Unmodifiable List<FontEntry> entries;

    /// Copies the caller's priority list.
    public FontFallbackChain(List<FontEntry> fonts) {
        entries = List.copyOf(fonts);
        if (entries.isEmpty()) throw new IllegalArgumentException("Empty font chain");
    }

    /// Creates a chain with the primary face first.
    public static FontFallbackChain of(FontEntry... fonts) {
        return new FontFallbackChain(List.of(fonts));
    }

    /// Returns the immutable priority list.
    public @Unmodifiable List<FontEntry> entries() {
        return entries;
    }

    /// Selects the first covering face without allocating a result.
    public FontEntry resolve(int codepoint) {
        for (int i = 0; i < entries.size(); i++) {
            var font = entries.get(i);
            if (font.face().glyphId(codepoint) != 0) return font;
        }
        return entries.getFirst();
    }

    /// Prefer a single face covering all visible characters of one grapheme,
    /// selecting a color emoji face when the cluster requests emoji presentation (U+FE0F).
    FontEntry cluster(String text, int start, int end, boolean rtl) {
        int first = text.codePointAt(start);
        if (rtl) first = UnicodeProperties.bidiMirror(first);
        if (end - start == Character.charCount(first)) return resolve(first);
        boolean emojiPresentation = false;
        for (int p = start; p < end;) {
            int cp = text.codePointAt(p);
            if (cp == 0xFE0F) {
                emojiPresentation = true;
                break;
            }
            p += Character.charCount(cp);
        }
        if (emojiPresentation) {
            for (int i = 0; i < entries.size(); i++) {
                var font = entries.get(i);
                int gid = font.face().glyphId(first, 0xFE0F);
                if (gid != 0 && (font.face().hasColorGlyph(gid) || font.face().findBitmapGlyph(gid, 16f) != null)) {
                    return font;
                }
            }
        }
        fonts:
        for (int i = 0; i < entries.size(); i++) {
            var font = entries.get(i);
            for (int p = start; p < end;) {
                int cp = text.codePointAt(p);
                p += Character.charCount(cp);
                if (!UnicodeProperties.isDefaultIgnorable(cp)
                        && font.face().glyphId(rtl ? UnicodeProperties.bidiMirror(cp) : cp) == 0) continue fonts;
            }
            return font;
        }
        return resolve(first);
    }
}
