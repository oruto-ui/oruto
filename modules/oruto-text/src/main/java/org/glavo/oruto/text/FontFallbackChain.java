package org.glavo.oruto.text;

import org.glavo.oruto.text.unicode.UnicodeProperties;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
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
    /// Range-restricted faces take precedence over ordinary fallback entries.
    private final @Nullable DynamicFontFallback preferred;
    /// Cached absence, distinct from an unused slot.
    private static final Object MISS = new Object();
    /// Number of non-ASCII slots.
    private static final int CACHE_CAPACITY = 2048;
    /// Wraps probes within the non-ASCII table.
    private static final int CACHE_MASK = CACHE_CAPACITY - 1;
    /// Reset before exceeding half occupancy.
    private static final int MAX_CACHE_ENTRIES = CACHE_CAPACITY / 2;
    /// Four presentation and provider combinations per ASCII character.
    private @Nullable Object @Nullable [] asciiCache;
    /// Encoded non-ASCII codepoints and lookup flags.
    private int @Nullable [] cacheKeys;
    /// Font entries, misses or unused slots, guarded by this chain.
    private @Nullable Object @Nullable [] cacheValues;
    /// Occupied non-ASCII slots, including misses.
    private int cacheSize;

    /// Copies the caller's priority list.
    public FontFallbackChain(List<FontEntry> fonts) {
        this(fonts, null);
    }

    /// Consults the provider only when no fixed entry covers the character.
    public FontFallbackChain(List<FontEntry> fonts, @Nullable DynamicFontFallback dynamic) {
        this(fonts, dynamic, null);
    }

    /// A preferred resolver can supply lazy CSS faces before ordinary fallback.
    public FontFallbackChain(List<FontEntry> fonts, @Nullable DynamicFontFallback dynamic,
                             @Nullable DynamicFontFallback preferred) {
        this.preferred = preferred;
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
        if (preferred != null) {
            var match = lookup(codepoint, preferColorEmoji, preferred, true);
            if (match != null) return match;
        }
        @Nullable FontEntry first = null;
        for (int i = 0; i < entries.size(); i++) {
            var font = entries.get(i);
            int gid = font.face().glyphId(codepoint);
            if (gid == 0) continue;
            if (color(font, gid) == preferColorEmoji) return font;
            if (first == null) first = font;
        }
        if (first != null) {
            if (preferColorEmoji && dynamic != null) {
                var match = lookup(codepoint, true, dynamic, false);
                if (match != null && color(match, match.face().glyphId(codepoint))) return match;
            }
            return first;
        }
        var match = dynamic == null ? null : lookup(codepoint, preferColorEmoji, dynamic, false);
        return match == null ? entries.getFirst() : match;
    }

    /// Spreads adjacent codepoints across the table.
    private static int mix(int key) {
        key ^= key >>> 16;
        key *= 0x85ebca6b;
        return key ^ (key >>> 13);
    }

    /// Rejects providers that return a face without the requested glyph.
    private static @Nullable FontEntry discover(int cp, boolean emoji, DynamicFontFallback resolver) {
        @Nullable var found = resolver.resolve(cp, emoji);
        return found != null && found.face().glyphId(cp) != 0 ? found : null;
    }

    /// Serializes discovery and caches both matches and misses across layout threads.
    private synchronized @Nullable FontEntry lookup(int cp, boolean emoji, DynamicFontFallback resolver, boolean priority) {
        if (cp >= 0 && cp < 128) {
            if (asciiCache == null) asciiCache = new @Nullable Object[128 * 4];
            int index = (cp << 2) | (emoji ? 1 : 0) | (priority ? 2 : 0);
            @Nullable Object cached = asciiCache[index];
            if (cached != null) return cached == MISS ? null : (FontEntry) cached;
            @Nullable var found = discover(cp, emoji, resolver);
            asciiCache[index] = found == null ? MISS : found;
            return found;
        }

        // Only Unicode codepoints leave the flag bits available.
        if (!Character.isValidCodePoint(cp)) return discover(cp, emoji, resolver);
        if (cacheValues == null) {
            cacheKeys = new int[CACHE_CAPACITY];
            cacheValues = new @Nullable Object[CACHE_CAPACITY];
        }
        int key = (emoji ? ~cp : cp) ^ (priority ? 0x40000000 : 0);
        var keys = Objects.requireNonNull(cacheKeys);
        int home = mix(key) & CACHE_MASK;
        int slot = home;
        while (true) {
            @Nullable Object cached = cacheValues[slot];
            if (cached == null) break;
            if (keys[slot] == key) return cached == MISS ? null : (FontEntry) cached;
            slot = (slot + 1) & CACHE_MASK;
        }

        @Nullable var found = discover(cp, emoji, resolver);
        if (cacheSize >= MAX_CACHE_ENTRIES) {
            Arrays.fill(cacheValues, null);
            cacheSize = 0;
        }
        // Discovery can reenter this chain, filling or clearing slots before insertion.
        slot = home;
        while (cacheValues[slot] != null && keys[slot] != key) slot = (slot + 1) & CACHE_MASK;
        if (cacheValues[slot] == null) cacheSize++;
        keys[slot] = key;
        cacheValues[slot] = found == null ? MISS : found;
        return found;
    }

    /// Mixed faces can contain monochrome and color glyphs.
    private static boolean color(FontEntry font, int glyph) {
        var face = font.face();
        return face.hasColorOutlines() && face.hasColorGlyph(glyph)
                || face.hasBitmapStrikes() && face.hasBitmapGlyph(glyph);
    }

    /// Selects one face for the grapheme, honoring text presentation before emoji defaults.
    FontEntry cluster(String text, int start, int end, boolean rtl) {
        int first = text.codePointAt(start);
        if (end - start == Character.charCount(first)) return resolve(rtl ? UnicodeProperties.bidiMirror(first) : first);
        if (HangulShaper.form(first) == HangulShaper.L || first >= 0xac00 && first <= 0xd7a3) {
            int composed = HangulShaper.compose(text, start, end);
            if (composed != 0) {
                var font = resolve(composed);
                if (font.face().glyphId(composed) != 0) return font;
            }
        }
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
        var lazy = preferred == null ? null : lookup(first, emoji, preferred, true);
        fonts:
        for (int i = lazy == null ? 0 : -1; i < entries.size(); i++) {
            var font = i < 0 ? java.util.Objects.requireNonNull(lazy) : entries.get(i);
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
