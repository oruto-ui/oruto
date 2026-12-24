package cloud.oruto.text;

import cloud.oruto.text.unicode.UnicodeProperties;
import java.util.LinkedHashMap;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Ordered fonts with optional lazy fallback. Missing characters use the primary face's .notdef.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FontFallbackChain {
    /// Nonempty snapshot in priority order.
    private final @Unmodifiable List<FontEntry> entries;
    /// Fallback outside the fixed chain, when configured.
    private final @Nullable DynamicFontFallback dynamic;
    /// Bounded lazy discoveries, including misses.
    private final LinkedHashMap<Integer, @Nullable FontEntry> cache = new LinkedHashMap<>();

    /// Copies the caller's priority list.
    public FontFallbackChain(List<FontEntry> fonts) {
        this(fonts, null);
    }

    /// Consults the provider only when no fixed entry covers the character.
    public FontFallbackChain(List<FontEntry> fonts, @Nullable DynamicFontFallback dynamic) {
        entries = List.copyOf(fonts);
        if (entries.isEmpty()) throw new IllegalArgumentException("Empty font chain");
        this.dynamic = dynamic;
    }

    /// Creates a chain with the primary face first.
    public static FontFallbackChain of(FontEntry... fonts) {
        return new FontFallbackChain(List.of(fonts));
    }

    /// Returns the immutable priority list.
    public @Unmodifiable List<FontEntry> entries() {
        return entries;
    }

    /// Resolves using the Unicode default presentation.
    public FontEntry resolve(int codepoint) {
        return resolve(codepoint, UnicodeProperties.isEmojiPresentation(codepoint));
    }

    /// Prefers the requested presentation among covering faces.
    public FontEntry resolve(int codepoint, boolean preferColorEmoji) {
        @Nullable FontEntry first = null;
        for (int i = 0; i < entries.size(); i++) {
            var font = entries.get(i);
            int gid = font.face().glyphId(codepoint);
            if (gid == 0) continue;
            if (color(font, gid) == preferColorEmoji) return font;
            if (first == null) first = font;
        }
        if (first != null) return first;
        return dynamic == null ? entries.getFirst() : discover(codepoint, preferColorEmoji);
    }

    /// A single lookup populates both positive and negative cache entries across layout threads.
    private synchronized FontEntry discover(int cp, boolean emoji) {
        int key = emoji ? ~cp : cp;
        @Nullable FontEntry found = cache.get(key);
        if (found == null && !cache.containsKey(key) && dynamic != null) {
            found = dynamic.resolve(cp, emoji);
            if (found != null && found.face().glyphId(cp) == 0) found = null;
            if (cache.size() >= 1024) cache.pollFirstEntry();
            cache.put(key, found);
        }
        return found == null ? entries.getFirst() : found;
    }

    /// Mixed faces can contain monochrome and color glyphs.
    private static boolean color(FontEntry font, int glyph) {
        var face = font.face();
        return face.hasColorOutlines() && face.hasColorGlyph(glyph)
                || face.hasBitmapStrikes() && face.findBitmapGlyph(glyph, 16f) != null;
    }

    /// Selects one face for the grapheme, honoring text presentation before emoji defaults.
    FontEntry cluster(String text, int start, int end, boolean rtl) {
        int first = text.codePointAt(start);
        if (end - start == Character.charCount(first)) return resolve(rtl ? UnicodeProperties.bidiMirror(first) : first);
        boolean emoji = UnicodeProperties.isEmojiPresentation(first);
        int selector = 0;
        for (int p = start; p < end;) {
            int cp = text.codePointAt(p);
            if (cp == 0xfe0e) {
                selector = cp;
                emoji = false;
                break;
            }
            if (cp == 0xfe0f) selector = cp;
            if (cp == 0xfe0f || cp == 0x200d || cp == 0x20e3 || cp >= 0x1f3fb && cp <= 0x1f3ff) emoji = true;
            p += Character.charCount(cp);
        }
        if (rtl) first = UnicodeProperties.bidiMirror(first);
        @Nullable FontEntry covering = null;
        fonts:
        for (int i = 0; i < entries.size(); i++) {
            var font = entries.get(i);
            int gid = selector == 0 ? font.face().glyphId(first) : font.face().glyphId(first, selector);
            if (gid == 0) continue;
            for (int p = start + Character.charCount(first); p < end;) {
                int cp = text.codePointAt(p);
                p += Character.charCount(cp);
                if (!UnicodeProperties.isDefaultIgnorable(cp)
                        && font.face().glyphId(rtl ? UnicodeProperties.bidiMirror(cp) : cp) == 0) continue fonts;
            }
            if (emoji && (font.face().hasColorOutlines() || font.face().hasBitmapStrikes())
                    || color(font, gid) == emoji) return font;
            if (covering == null) covering = font;
        }
        return covering == null ? resolve(first, emoji) : covering;
    }
}
