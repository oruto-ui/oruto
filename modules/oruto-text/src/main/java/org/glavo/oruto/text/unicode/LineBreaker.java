package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.text.unicode.LineBreakClass.*;
import static org.glavo.oruto.text.unicode.UnicodeProperties.*;

/// UAX #14 with grapheme-safe wrapping and optional SA dictionary tailoring.
@SuppressWarnings("exports")
@NotNullByDefault
public final class LineBreaker {
    /// Static traversal only.
    private LineBreaker() {}

    /// Streams legal UTF-16 stops including the mandatory end of text.
    public static void forEachBreak(CharSequence text, ComplexLineBreakProvider provider, BreakSink sink) {
        int state = 0, ri = 0, left = -1, prior = -1;
        LineBreakClass a = BK, prev = BK, nonSpace = BK;
        boolean numeric = false, numericClose = false, openingQuote = false, joiner = false;
        for (int p = 0; p < text.length();) {
            int cp = Character.codePointAt(text, p);
            int next = p + Character.charCount(cp);
            state = GraphemeBreaker.advance(state, cp);
            var b = resolve(cp);
            boolean attached = (b == CM || b == ZWJ) && !hard(a) && a != SP && a != ZW;
            boolean endsWithJoiner = b == ZWJ;
            if (!attached) {
                if (b == CM || b == ZWJ) b = AL;
                if (p > 0 && (state & GraphemeBreaker.BREAK) != 0) {
                    if (hard(a)) sink.accept(p, BreakOpportunity.MANDATORY);
                    else if (!protectedBoundary(text, p) && !hard(b) && b != SP && b != ZW && (nonSpace == ZW || !joiner
                            && allowed(text, provider, p, next, prior, left, cp, prev, a, b, nonSpace,
                                    openingQuote, numeric || numericClose, ri))) {
                        sink.accept(p, BreakOpportunity.ALLOWED);
                    }
                }
                if (b != SP) {
                    nonSpace = b;
                    openingQuote = b == QU && isInitialQuote(cp)
                            && (hard(a) || a == OP || a == QU || a == GL || a == SP || a == ZW);
                }
                numericClose = numeric && (b == CL || b == CP);
                numeric = b == NU || numeric && (b == SY || b == IS);
                ri = b == RI ? ri + 1 : 0;
                prior = left;
                left = cp;
                prev = a;
                a = b;
            }
            joiner = endsWithJoiner;
            p = next;
        }
        sink.accept(text.length(), BreakOpportunity.MANDATORY);
    }

    /// LB1, retaining SA letters until dictionary dispatch.
    private static LineBreakClass resolve(int cp) {
        var value = lineBreakClass(cp);
        return switch (value) {
            case AI, SG, XX -> AL;
            case CJ -> NS;
            case SA -> isCombiningMark(cp) ? CM : SA;
            default -> value;
        };
    }

    /// Mandatory separators including NEL.
    private static boolean hard(LineBreakClass c) {
        return c == CR || c == LF || c == BK || c == NL;
    }

    /// East Asian punctuation context.
    private static boolean east(int cp) {
        if (cp < 0) return false;
        return switch (eastAsianWidth(cp)) {
            case W, F, H -> true;
            default -> false;
        };
    }

    /// Skips combining sequences for bounded lookahead.
    private static int following(CharSequence text, int p) {
        while (p < text.length()) {
            int cp = Character.codePointAt(text, p);
            var c = resolve(cp);
            if (c != CM && c != ZWJ) return p;
            p += Character.charCount(cp);
        }
        return p;
    }

    /// Includes standalone Hangul syllables.
    private static boolean korean(LineBreakClass c) {
        return c == JL || c == JV || c == JT || c == H2 || c == H3;
    }

    /// LB28a syllable constituents.
    private static boolean aksara(LineBreakClass c, int cp) {
        return c == AK || c == AS || cp == 0x25cc;
    }

    /// LB11..31 in priority order. Context excludes combining characters absorbed by LB9.
    private static boolean allowed(CharSequence text, ComplexLineBreakProvider provider, int p, int next,
                                   int prior, int left, int right, LineBreakClass prev, LineBreakClass a,
                                   LineBreakClass b, LineBreakClass nonSpace, boolean openingQuote,
                                   boolean numeric, int ri) {
        if (a == WJ || b == WJ || a == GL || b == GL && a != SP && a != BA && a != HY && a != HH
                || b == CL || b == CP || b == EX || b == SY || nonSpace == OP || openingQuote) return false;
        if (a == SA && b == SA) return provider.canBreak(text, p);
        if (a == SA) a = AL;
        if (b == SA) b = AL;
        int after = following(text, next);
        int cp = after == text.length() ? -1 : Character.codePointAt(text, after);
        var c = cp < 0 ? BK : resolve(cp);
        if (b == QU && isFinalQuote(right) && (hard(c) || c == SP || c == GL || c == WJ || c == CL
                || c == QU || c == CP || c == EX || c == IS || c == SY || c == ZW)) return false;
        if (b == IS) return a == SP && c == NU;
        if ((nonSpace == CL || nonSpace == CP) && b == NS || nonSpace == B2 && b == B2) return false;
        if (a == SP) return true;
        if (b == QU && (!isInitialQuote(right) || !east(left) || !east(cp))
                || a == QU && (!isFinalQuote(left) || !east(prior) || !east(right))) return false;
        if (a == CB || b == CB) return true;
        boolean alpha = a == AL || a == HL;
        boolean letter = b == AL || b == HL;
        if ((a == HY || a == HH) && (letter && (hard(prev) || prev == SP || prev == ZW || prev == CB
                || prev == GL) || prev == HL && b != HL)) return false;
        if (b == BA || b == HH || b == HY || b == NS || a == BB || a == SY && b == HL || b == IN) return false;

        boolean prefix = a == PR || a == PO;
        boolean suffix = b == PR || b == PO;
        if (alpha && (letter || b == NU || suffix) || letter && (a == NU || prefix)
                || a == PR && (b == ID || b == EB || b == EM || korean(b))
                || (a == ID || a == EB || a == EM || korean(a)) && b == PO) return false;
        if (numeric && suffix || b == NU && (prefix || a == HY || a == IS
                || numeric && a != CL && a != CP)) return false;
        if (prefix && b == OP) {
            if (c == NU) return false;
            if (c == IS) {
                int d = following(text, after + Character.charCount(cp));
                if (d < text.length() && resolve(Character.codePointAt(text, d)) == NU) return false;
            }
        }
        if (a == JL && (b == JL || b == JV || b == H2 || b == H3)
                || (a == JV || a == H2) && (b == JV || b == JT)
                || (a == JT || a == H3) && b == JT) return false;
        if (a == AP && aksara(b, right)
                || aksara(a, left) && (b == VF || b == VI || aksara(b, right) && c == VF)
                || aksara(prev, prior) && a == VI && (b == AK || right == 0x25cc)) return false;
        if (a == IS && letter || (alpha || a == NU) && b == OP && !east(right)
                || a == CP && !east(left) && (letter || b == NU)) return false;
        if (a == RI && b == RI && (ri & 1) != 0) return false;
        return b != EM || !(a == EB || isUnassigned(left) && isExtendedPictographic(left));
    }

    /// Excludes separator boundaries and hanging Mongolian punctuation from emergency wraps.
    public static boolean protectedBoundary(CharSequence text, int offset) {
        if (offset <= 0 || offset >= text.length()) return false;
        char a = text.charAt(offset - 1), b = text.charAt(offset);
        return a == 0x202f || b == 0x202f || a == 0x180e || b == 0x180e || b >= 0x1802 && b <= 0x1805;
    }

}
