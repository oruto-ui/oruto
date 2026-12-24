package cloud.oruto.text.unicode;

import cloud.oruto.font.TableTag;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Unicode 17.0 properties for code points in 0..0x10FFFF, including lone surrogates.
/// All lookups are allocation-free after initialization.
@SuppressWarnings("exports")
@NotNullByDefault
public final class UnicodeProperties {
    /// Shared Unicode database.
    private static final CodepointTrie DATA = new CodepointTrie();
    /// Cached BidiClass values in packed ordinal order.
    private static final BidiClass @Unmodifiable [] BIDI = BidiClass.values();
    /// Cached LineBreakClass values in packed ordinal order.
    private static final LineBreakClass @Unmodifiable [] LINE = LineBreakClass.values();
    /// Cached GraphemeBreakClass values in packed ordinal order.
    private static final GraphemeBreakClass @Unmodifiable [] GRAPHEME = GraphemeBreakClass.values();
    /// Cached IndicConjunctBreak values in packed ordinal order.
    private static final IndicConjunctBreak @Unmodifiable [] INDIC = IndicConjunctBreak.values();
    /// Cached VerticalOrientation values in packed ordinal order.
    private static final VerticalOrientation @Unmodifiable [] VERTICAL = VerticalOrientation.values();
    /// Cached EastAsianWidth values in packed ordinal order.
    private static final EastAsianWidth @Unmodifiable [] WIDTH = EastAsianWidth.values();
    /// Cached JoiningType values in packed ordinal order.
    private static final JoiningType @Unmodifiable [] JOINING = JoiningType.values();

    /// Static queries only.
    private UnicodeProperties() {}

    /// The UAX #9 directional type.
    public static BidiClass bidiClass(int codepoint) {
        return BIDI[(int) DATA.get(codepoint) & 31];
    }

    /// The untailored UAX #14 line break class.
    public static LineBreakClass lineBreakClass(int codepoint) {
        return LINE[(int) (DATA.get(codepoint) >>> 5) & 63];
    }

    /// The UAX #29 grapheme cluster break property.
    public static GraphemeBreakClass graphemeBreakClass(int codepoint) {
        return GRAPHEME[(int) (DATA.get(codepoint) >>> 11) & 15];
    }

    /// The Indic conjunct property used by GB9c.
    public static IndicConjunctBreak indicConjunctBreak(int codepoint) {
        return INDIC[(int) (DATA.get(codepoint) >>> 15) & 3];
    }

    /// The UAX #50 orientation before font substitution.
    public static VerticalOrientation verticalOrientation(int codepoint) {
        return VERTICAL[(int) (DATA.get(codepoint) >>> 17) & 3];
    }

    /// The UAX #11 width before context-dependent tailoring.
    public static EastAsianWidth eastAsianWidth(int codepoint) {
        return WIDTH[(int) (DATA.get(codepoint) >>> 19) & 7];
    }

    /// Joining behavior including transparent marks.
    public static JoiningType joiningType(int codepoint) {
        return JOINING[(int) (DATA.get(codepoint) >>> 22) & 7];
    }

    /// Whether the code point can participate in GB11 as a pictograph.
    public static boolean isExtendedPictographic(int codepoint) {
        return (DATA.get(codepoint) & (1L << 25)) != 0;
    }

    /// Whether the paired bracket type is Open.
    public static boolean isOpeningBracket(int codepoint) {
        return (DATA.get(codepoint) & (1L << 26)) != 0;
    }

    /// Whether the general category is Pi.
    public static boolean isInitialQuote(int codepoint) {
        return (DATA.get(codepoint) & (1L << 28)) != 0;
    }

    /// Whether the general category is Pf.
    public static boolean isFinalQuote(int codepoint) {
        return (DATA.get(codepoint) & (1L << 29)) != 0;
    }

    /// Whether the category is Mn or Mc for LB1.
    public static boolean isCombiningMark(int codepoint) {
        return (DATA.get(codepoint) & (1L << 30)) != 0;
    }

    /// Whether the general category is Cn.
    public static boolean isUnassigned(int codepoint) {
        return (DATA.get(codepoint) & (1L << 31)) != 0;
    }

    /// Whether the code point is default ignorable.
    public static boolean isDefaultIgnorable(int codepoint) {
        return (DATA.get(codepoint) & (1L << 61)) != 0;
    }

    /// The paired bracket or zero for other characters.
    public static int bidiPairedBracket(int codepoint) {
        long word = DATA.get(codepoint);
        return (word & (1L << 27)) == 0 ? 0 : (int) (word >>> 40) & 0x1fffff;
    }

    /// The Unicode mirroring glyph or the original code point when none is defined.
    public static int bidiMirror(int codepoint) {
        int mirror = (int) (DATA.get(codepoint) >>> 40) & 0x1fffff;
        return mirror == 0 ? codepoint : mirror;
    }

    /// The OpenType script tag, using DFLT for unresolved Common or Inherited characters.
    public static TableTag openTypeScriptTag(int codepoint) {
        return DATA.script(codepoint);
    }

    /// Inclusive ranges from Unicode 17.0 emoji/emoji-data.txt, coalescing adjacent entries.
    private static final int @Unmodifiable [] EMOJI_PRESENTATION = {
            0x231a, 0x231b, 0x23e9, 0x23ec, 0x23f0, 0x23f0, 0x23f3, 0x23f3, 0x25fd, 0x25fe,
            0x2614, 0x2615, 0x2648, 0x2653, 0x267f, 0x267f, 0x2693, 0x2693, 0x26a1, 0x26a1,
            0x26aa, 0x26ab, 0x26bd, 0x26be, 0x26c4, 0x26c5, 0x26ce, 0x26ce, 0x26d4, 0x26d4,
            0x26ea, 0x26ea, 0x26f2, 0x26f3, 0x26f5, 0x26f5, 0x26fa, 0x26fa, 0x26fd, 0x26fd,
            0x2705, 0x2705, 0x270a, 0x270b, 0x2728, 0x2728, 0x274c, 0x274c, 0x274e, 0x274e,
            0x2753, 0x2755, 0x2757, 0x2757, 0x2795, 0x2797, 0x27b0, 0x27b0, 0x27bf, 0x27bf,
            0x2b1b, 0x2b1c, 0x2b50, 0x2b50, 0x2b55, 0x2b55, 0x1f004, 0x1f004, 0x1f0cf, 0x1f0cf,
            0x1f18e, 0x1f18e, 0x1f191, 0x1f19a, 0x1f1e6, 0x1f1ff, 0x1f201, 0x1f201, 0x1f21a, 0x1f21a,
            0x1f22f, 0x1f22f, 0x1f232, 0x1f236, 0x1f238, 0x1f23a, 0x1f250, 0x1f251, 0x1f300, 0x1f320,
            0x1f32d, 0x1f335, 0x1f337, 0x1f37c, 0x1f37e, 0x1f393, 0x1f3a0, 0x1f3ca, 0x1f3cf, 0x1f3d3,
            0x1f3e0, 0x1f3f0, 0x1f3f4, 0x1f3f4, 0x1f3f8, 0x1f43e, 0x1f440, 0x1f440, 0x1f442, 0x1f4fc,
            0x1f4ff, 0x1f53d, 0x1f54b, 0x1f54e, 0x1f550, 0x1f567, 0x1f57a, 0x1f57a, 0x1f595, 0x1f596,
            0x1f5a4, 0x1f5a4, 0x1f5fb, 0x1f64f, 0x1f680, 0x1f6c5, 0x1f6cc, 0x1f6cc, 0x1f6d0, 0x1f6d2,
            0x1f6d5, 0x1f6d8, 0x1f6dc, 0x1f6df, 0x1f6eb, 0x1f6ec, 0x1f6f4, 0x1f6fc, 0x1f7e0, 0x1f7eb,
            0x1f7f0, 0x1f7f0, 0x1f90c, 0x1f93a, 0x1f93c, 0x1f945, 0x1f947, 0x1f9ff, 0x1fa70, 0x1fa7c,
            0x1fa80, 0x1fa8a, 0x1fa8e, 0x1fac6, 0x1fac8, 0x1fac8, 0x1facd, 0x1fadc, 0x1fadf, 0x1faea,
            0x1faef, 0x1faf8
    };

    /// Whether this scalar defaults to emoji presentation without a variation selector.
    public static boolean isEmojiPresentation(int codepoint) {
        if (codepoint < EMOJI_PRESENTATION[0]) return false;
        int low = 0, high = EMOJI_PRESENTATION.length / 2;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (codepoint > EMOJI_PRESENTATION[2 * mid + 1]) low = mid + 1;
            else if (codepoint < EMOJI_PRESENTATION[2 * mid]) high = mid;
            else return true;
        }
        return false;
    }
}
