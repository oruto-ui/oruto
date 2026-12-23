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
}
