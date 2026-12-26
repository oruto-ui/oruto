package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.text.unicode.GraphemeBreakClass.*;

/// Extended grapheme clusters (UAX #29). Offsets count UTF-16 code units.
@SuppressWarnings("exports")
@NotNullByDefault
public final class GraphemeBreaker {
    /// Previous break class, with zero reserved for start of text.
    private static final GraphemeBreakClass @Unmodifiable [] CLASSES = GraphemeBreakClass.values();
    /// Odd number of adjacent regional indicators.
    private static final int ODD = 32;
    /// Extended pictograph followed by zero or more extending marks.
    private static final int PICT = 64;
    /// A joiner after a pictographic prefix.
    private static final int JOINED = 128;
    /// Indic consonant prefix, before and after its first linker.
    private static final int BASE = 256, LINKED = 512;
    /// Boundary immediately before the consumed scalar.
    static final int BREAK = 1024;

    /// Static navigation only.
    private GraphemeBreaker() {}

    /// Carry across chunks that end on a code point boundary.
    @NotNullByDefault
    public static final class State {
        /// Prefix state, including RI parity and incomplete conjuncts.
        private int state;

        /// Starts a new text.
        public State() {}

        /// Consumes one code point and reports a boundary immediately before it.
        public boolean accept(int codepoint) {
            state = advance(state, codepoint);
            return (state & BREAK) != 0;
        }

        /// Discards the preceding prefix.
        public void reset() {
            state = 0;
        }
    }

    /// Packs the continuation and the GB1..GB999 decision in one word.
    static int advance(int state, int cp) {
        var b = UnicodeProperties.graphemeBreakClass(cp);
        int next = b.ordinal() + 1;
        if (b == REGIONAL_INDICATOR) next |= ~state & ODD;
        if (UnicodeProperties.isExtendedPictographic(cp)) next |= PICT;
        else if (b == EXTEND) next |= state & PICT;
        else if (b == ZWJ && (state & PICT) != 0) next |= JOINED;

        var indic = UnicodeProperties.indicConjunctBreak(cp);
        next |= switch (indic) {
            case CONSONANT -> BASE;
            case EXTEND -> state & (BASE | LINKED);
            case LINKER -> (state & (BASE | LINKED)) != 0 ? LINKED : 0;
            case NONE -> 0;
        };
        if (state == 0) return next | BREAK;
        var a = CLASSES[(state & 31) - 1];
        if (a == CR && b == LF) return next;
        if (control(a) || control(b)) return next | BREAK;
        if (a == L && (b == L || b == V || b == LV || b == LVT)
                || (a == LV || a == V) && (b == V || b == T)
                || (a == LVT || a == T) && b == T
                || b == EXTEND || b == ZWJ || b == SPACING_MARK || a == PREPEND
                || (state & LINKED) != 0 && indic == IndicConjunctBreak.CONSONANT
                || (state & JOINED) != 0 && UnicodeProperties.isExtendedPictographic(cp)
                || (state & ODD) != 0 && b == REGIONAL_INDICATOR) return next;
        return next | BREAK;
    }

    /// GB4 and GB5 precede mark attachment.
    private static boolean control(GraphemeBreakClass c) {
        return c == CONTROL || c == CR || c == LF;
    }

    /// Rejects out-of-range offsets and positions inside a surrogate pair.
    private static boolean scalarBoundary(CharSequence text, int i) {
        if (i < 0 || i > text.length()) throw new IndexOutOfBoundsException(i);
        return i == 0 || i == text.length() || !Character.isSurrogatePair(text.charAt(i - 1), text.charAt(i));
    }

    /// Reconstructs only the context needed by GB9c, GB11 and GB12/13.
    private static int context(CharSequence text, int end) {
        int p = end;
        while (p > 0) {
            int cp = Character.codePointBefore(text, p);
            p -= Character.charCount(cp);
            var c = UnicodeProperties.graphemeBreakClass(cp);
            if (c == REGIONAL_INDICATOR) {
                while (p > 0 && UnicodeProperties.graphemeBreakClass(Character.codePointBefore(text, p))
                        == REGIONAL_INDICATOR) p -= 2;
                break;
            }
            var incb = UnicodeProperties.indicConjunctBreak(cp);
            if (c != EXTEND && c != ZWJ && incb != IndicConjunctBreak.EXTEND
                    && incb != IndicConjunctBreak.LINKER) break;
        }
        int state = 0;
        while (p < end) {
            int cp = Character.codePointAt(text, p);
            state = advance(state, cp);
            p += Character.charCount(cp);
        }
        return state;
    }

    /// Tests an arbitrary insertion point, including both endpoints.
    public static boolean isBoundary(CharSequence text, int offset) {
        if (!scalarBoundary(text, offset)) return false;
        if (offset == 0 || offset == text.length()) return true;
        int cp = Character.codePointAt(text, offset);
        var c = UnicodeProperties.graphemeBreakClass(cp);
        if (c == EXTEND || c == ZWJ || c == SPACING_MARK) {
            return control(UnicodeProperties.graphemeBreakClass(Character.codePointBefore(text, offset)));
        }
        return (advance(context(text, offset), cp) & BREAK) != 0;
    }

    /// Returns the following stop, saturating at text length.
    public static int nextBoundary(CharSequence text, int offset) {
        int p = scalarBoundary(text, offset) ? offset : offset - 1;
        int state = context(text, p);
        while (p < text.length()) {
            int cp = Character.codePointAt(text, p);
            state = advance(state, cp);
            if (p > offset && (state & BREAK) != 0) break;
            p += Character.charCount(cp);
        }
        return p;
    }

    /// Returns the preceding stop, saturating at zero.
    public static int previousBoundary(CharSequence text, int offset) {
        int p = scalarBoundary(text, offset) ? offset : offset - 1;
        if (p < offset && isBoundary(text, p)) return p;
        while (p > 0) {
            int cp = Character.codePointBefore(text, p);
            int prev = p - Character.charCount(cp);
            if (UnicodeProperties.graphemeBreakClass(cp) == REGIONAL_INDICATOR) {
                int start = prev;
                while (start > 0 && UnicodeProperties.graphemeBreakClass(Character.codePointBefore(text, start))
                        == REGIONAL_INDICATOR) {
                    start -= 2;
                }
                int count = (prev - start) / 2;
                int target = (count & 1) == 0 ? prev : prev - 2;
                if (target > start || target == 0 || isBoundary(text, target)) return target;
                p = target;
                continue;
            }
            p = prev;
            if (isBoundary(text, p)) break;
        }
        return p;
    }
}
