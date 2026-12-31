package org.glavo.oruto.core.control;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.WordBoundaryStyle;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure text-normalization, grapheme, and word-boundary helpers for {@link TextInput}.
@NotNullByDefault
final class TextInputEditing {
    /// Static helper namespace only.
    private TextInputEditing() {}

    /// Collapses line breaks so single-line inputs never expand vertically on multi-line paste.
    static String singleLine(String value) {
        if (value.indexOf('\n') < 0 && value.indexOf('\r') < 0) return value;
        return value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
    }

    /// Maps a UTF-16 offset in raw text into the normalized single-line text after CRLF collapses.
    static int mapCollapsedOffset(String raw, int offset, int maxLength) {
        int clamped = Math.clamp(offset, 0, raw.length());
        int mapped = clamped;
        for (int i = 0; i + 1 < clamped; i++) {
            if (raw.charAt(i) == '\r' && raw.charAt(i + 1) == '\n') {
                mapped--;
                i++;
            }
        }
        return Math.clamp(mapped, 0, maxLength);
    }

    /// Returns selection rectangles safely clamped to the active layout's UTF-16 span.
    static List<Rect> clampedSelectionRects(TextLayoutResult layout, int lo, int hi) {
        int maxOffset = layout.lines().isEmpty() ? 0 : layout.lines().getLast().endUTF16();
        int a = Math.clamp(lo, 0, maxOffset);
        int b = Math.clamp(hi, 0, maxOffset);
        return a < b ? layout.selectionRects(a, b) : List.of();
    }

    /// Removes ISO control characters other than CR/LF line breaks normalized separately by singleLine.
    static String stripControls(String value) {
        boolean clean = true;
        for (int i = 0; i < value.length();) {
            int cp = value.codePointAt(i);
            if (cp != '\r' && cp != '\n' && Character.isISOControl(cp)) {
                clean = false;
                break;
            }
            i += Character.charCount(cp);
        }
        if (clean) return value;
        var out = new StringBuilder(value.length());
        for (int i = 0; i < value.length();) {
            int cp = value.codePointAt(i);
            if (cp == '\r' || cp == '\n' || !Character.isISOControl(cp)) out.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    /// Classifies code points for contiguous double-click word selection.
    static int wordClass(int cp) {
        if (Character.isWhitespace(cp)) return 0;
        if (Character.isLetterOrDigit(cp) || cp == '_') return 1;
        return 2;
    }

    /// Finds the preceding word boundary offset in committed text.
    static int wordLeft(String document, boolean password, int offset) {
        if (password) return 0;
        int p = offset;
        while (p > 0) {
            int prev = GraphemeBreaker.previousBoundary(document, p);
            if (!Character.isWhitespace(document.codePointAt(prev))) break;
            p = prev;
        }
        while (p > 0) {
            int prev = GraphemeBreaker.previousBoundary(document, p);
            int cp = document.codePointAt(prev);
            if (Character.isWhitespace(cp) || !Character.isLetterOrDigit(cp)) {
                if (p == offset) return prev;
                break;
            }
            p = prev;
        }
        return p;
    }

    /// Finds the following word boundary offset using {@link WordBoundaryStyle#NEXT_WORD_START}.
    static int wordRight(String document, boolean password, int offset) {
        return wordRight(document, password, offset, WordBoundaryStyle.NEXT_WORD_START);
    }

    /// Finds the following word boundary offset using the supplied {@link WordBoundaryStyle}.
    static int wordRight(String document, boolean password, int offset, WordBoundaryStyle style) {
        if (password) return document.length();
        int p = offset, len = document.length();
        if (style == WordBoundaryStyle.WORD_END) {
            while (p < len && Character.isWhitespace(document.codePointAt(p))) {
                p = GraphemeBreaker.nextBoundary(document, p);
            }
            if (p < len) {
                int cp = document.codePointAt(p);
                if (!Character.isLetterOrDigit(cp)) {
                    return GraphemeBreaker.nextBoundary(document, p);
                }
                while (p < len) {
                    int next = document.codePointAt(p);
                    if (Character.isWhitespace(next) || !Character.isLetterOrDigit(next)) break;
                    p = GraphemeBreaker.nextBoundary(document, p);
                }
            }
            return p;
        }
        while (p < len) {
            int cp = document.codePointAt(p);
            if (Character.isWhitespace(cp) || !Character.isLetterOrDigit(cp)) {
                if (p == offset) p = GraphemeBreaker.nextBoundary(document, p);
                break;
            }
            p = GraphemeBreaker.nextBoundary(document, p);
        }
        while (p < len && Character.isWhitespace(document.codePointAt(p))) {
            p = GraphemeBreaker.nextBoundary(document, p);
        }
        return p;
    }

    /// Counts whole graphemes in the given prefix.
    static int clusters(String value, int limit) {
        int count = 0;
        for (int i = 0; i < limit; i = GraphemeBreaker.nextBoundary(value, i)) count++;
        return count;
    }

    /// Selects the contiguous same-class token at {@code caret} without crossing whitespace boundaries.
    static void selectWordAt(TextInput input, int caret) {
        String doc = input.text();
        int len = doc.length();
        if (len == 0) {
            input.select(0, 0);
            return;
        }
        int probe = caret >= len ? GraphemeBreaker.previousBoundary(doc, len) : caret;
        int cls = wordClass(doc.codePointAt(probe));
        int a = probe;
        while (a > 0) {
            int prev = GraphemeBreaker.previousBoundary(doc, a);
            if (wordClass(doc.codePointAt(prev)) != cls) break;
            a = prev;
        }
        int b = GraphemeBreaker.nextBoundary(doc, probe);
        while (b < len) {
            if (wordClass(doc.codePointAt(b)) != cls) break;
            b = GraphemeBreaker.nextBoundary(doc, b);
        }
        input.select(a, b);
    }

    /// Moves the caret one grapheme left or collapses an active selection to its start.
    static void moveCharLeft(TextInput input) {
        int start = input.selectionStartUTF16();
        int p = start < input.selectionEndUTF16() ? start : GraphemeBreaker.previousBoundary(input.text(), start);
        input.select(p, p);
    }

    /// Extends or shrinks the selection one grapheme left from its moving edge.
    static void selectCharLeft(TextInput input) {
        int focus = input.selectionAnchor() == input.selectionStartUTF16()
                ? input.selectionEndUTF16() : input.selectionStartUTF16();
        input.selectDirectional(input.selectionAnchor(), GraphemeBreaker.previousBoundary(input.text(), focus));
    }

    /// Moves the caret one grapheme right or collapses an active selection to its end.
    static void moveCharRight(TextInput input) {
        int end = input.selectionEndUTF16();
        int p = input.selectionStartUTF16() < end ? end : GraphemeBreaker.nextBoundary(input.text(), end);
        input.select(p, p);
    }

    /// Extends or shrinks the selection one grapheme right from its moving edge.
    static void selectCharRight(TextInput input) {
        int focus = input.selectionAnchor() == input.selectionStartUTF16()
                ? input.selectionEndUTF16() : input.selectionStartUTF16();
        input.selectDirectional(input.selectionAnchor(), GraphemeBreaker.nextBoundary(input.text(), focus));
    }

    /// Moves the caret to the start of the previous word.
    static void moveWordLeft(TextInput input) {
        int focus = input.selectionAnchor() == input.selectionStartUTF16()
                ? input.selectionEndUTF16() : input.selectionStartUTF16();
        int next = wordLeft(input.text(), input.isPassword(), focus);
        input.select(next, next);
    }

    /// Extends the selection to the start of the previous word.
    static void selectWordLeft(TextInput input) {
        int focus = input.selectionAnchor() == input.selectionStartUTF16()
                ? input.selectionEndUTF16() : input.selectionStartUTF16();
        input.selectDirectional(input.selectionAnchor(), wordLeft(input.text(), input.isPassword(), focus));
    }

    /// Moves the caret to the next word boundary according to {@link Environment#PLATFORM_BEHAVIOR}.
    static void moveWordRight(TextInput input) {
        int focus = input.selectionAnchor() == input.selectionStartUTF16()
                ? input.selectionEndUTF16() : input.selectionStartUTF16();
        var style = input.environment().get(Environment.PLATFORM_BEHAVIOR).wordBoundaryStyle();
        int next = wordRight(input.text(), input.isPassword(), focus, style);
        input.select(next, next);
    }

    /// Extends the selection to the next word boundary according to {@link Environment#PLATFORM_BEHAVIOR}.
    static void selectWordRight(TextInput input) {
        int focus = input.selectionAnchor() == input.selectionStartUTF16()
                ? input.selectionEndUTF16() : input.selectionStartUTF16();
        var style = input.environment().get(Environment.PLATFORM_BEHAVIOR).wordBoundaryStyle();
        input.selectDirectional(input.selectionAnchor(), wordRight(input.text(), input.isPassword(), focus, style));
    }

    /// Deletes the active selection or the previous grapheme cluster.
    static void deleteCharLeft(TextInput input) {
        int start = input.selectionStartUTF16(), end = input.selectionEndUTF16();
        if (start < end || start > 0) {
            input.replace(start < end ? start : GraphemeBreaker.previousBoundary(input.text(), start), end, "");
        }
    }

    /// Deletes the active selection or the next grapheme cluster.
    static void deleteCharRight(TextInput input) {
        int start = input.selectionStartUTF16(), end = input.selectionEndUTF16();
        if (start < end || end < input.documentLength()) {
            input.replace(start, start < end ? end : GraphemeBreaker.nextBoundary(input.text(), end), "");
        }
    }

    /// Deletes the active selection or the preceding word.
    static void deleteWordLeft(TextInput input) {
        int start = input.selectionStartUTF16(), end = input.selectionEndUTF16();
        if (start < end) input.replace(start, end, "");
        else if (start > 0) input.replace(wordLeft(input.text(), input.isPassword(), start), start, "");
    }

    /// Deletes the active selection or the following word.
    static void deleteWordRight(TextInput input) {
        int start = input.selectionStartUTF16(), end = input.selectionEndUTF16();
        if (start < end) input.replace(start, end, "");
        else if (end < input.documentLength()) {
            var style = input.environment().get(Environment.PLATFORM_BEHAVIOR).wordBoundaryStyle();
            input.replace(end, wordRight(input.text(), input.isPassword(), end, style), "");
        }
    }

    /// Deletes from the selection start through the end of the line.
    static void killToEnd(TextInput input) {
        int start = input.selectionStartUTF16(), len = input.documentLength();
        if (start < len) input.replace(start, len, "");
    }
}
