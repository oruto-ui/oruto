package org.glavo.oruto.text;

import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.unicode.GraphemeBreakClass;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import org.glavo.oruto.text.unicode.JoiningType;
import org.glavo.oruto.text.unicode.UnicodeProperties;
import org.glavo.oruto.text.unicode.VerticalOrientation;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.text.ShapingPlan.*;

/// Maps one logical run, retaining grapheme ranges and shaping eligibility.
@NotNullByDefault
final class GlyphMapper {
    /// Scripts using positional forms.
    static final TableTag ARABIC = TableTag.of("arab"), MONGOLIAN = TableTag.of("mong"),
            SYRIAC = TableTag.of("syrc");
    /// Joiners can participate in emoji ligatures but have no independent ink.
    boolean hasJoiners;
    /// Reusable boundary state for a linear pass through regional indicators.
    private final GraphemeBreaker.State graphemes = new GraphemeBreaker.State();
    /// Index of the preceding glyph capable of joining forward.
    private int pending;
    /// Whether a leading joiner forces a connecting form.
    private boolean forced;

    /// Returns whether the input can use a direct horizontal monospace grid.
    static boolean grid(String text, int start, int end, FontFace face, TextStyle style) {
        if (!face.style().monospace() || face.gsub() != null || face.gpos() != null
                || face.hasTable(TableTag.KERN) && ShapingPlan.kernEnabled(style)) return false;
        for (int i = 0; i < style.features().size(); i++) {
            if (style.features().get(i).value() != 0) return false;
        }
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c < ' ' || c > '~') return false;
        }
        return true;
    }

    /// Maps printable ASCII without script, orientation or grapheme lookups.
    static void mapGrid(ShapingBuffer b, String text, int start, int end, FontFace face, TextStyle style) {
        for (int i = start; i < end; i++) {
            int id = face.glyphId(text.charAt(i));
            float step = Math.max(0, face.scaledHorizontalAdvance(id, style.fontSize()) + style.letterSpacing());
            b.add(id, i, i + 1, 1, COMMON, GlyphOrientation.HORIZONTAL_0);
            b.advances[b.size - 1] = step;
        }
    }

    /// Recognizes Mongolian free variation selectors and both standard selector ranges.
    private static boolean selector(int cp) {
        return cp >= 0x180b && cp <= 0x180d || cp == 0x180f
                || cp >= 0xfe00 && cp <= 0xfe0f || cp >= 0xe0100 && cp <= 0xe01ef;
    }

    /// Resolves the run from a disconnected initial state, including after line wrapping.
    void map(ShapingBuffer b, String text, int start, int end, FontFace face, TableTag script,
             boolean rtl, boolean vertical, TextOrientation policy) {
        boolean mongolian = MONGOLIAN.equals(script);
        boolean cursive = ShapingPlan.cursive(script);
        pending = -1;
        hasJoiners = false;
        forced = false;
        int barrier = 0;
        graphemes.reset();
        if (start < end) graphemes.accept(text.codePointAt(start));
        for (int cluster = start, next; cluster < end; cluster = next) {
            int first = text.codePointAt(cluster);
            next = cluster + Character.charCount(first);
            while (next < end && !graphemes.accept(text.codePointAt(next))) {
                next += Character.charCount(text.codePointAt(next));
            }
            VerticalOrientation vo = !vertical ? VerticalOrientation.U : switch (policy) {
                case UPRIGHT -> VerticalOrientation.U;
                case SIDEWAYS -> VerticalOrientation.R;
                default -> UnicodeProperties.verticalOrientation(first);
            };
            GlyphOrientation orientation = vo == VerticalOrientation.R || vo == VerticalOrientation.TR
                    ? GlyphOrientation.ROTATED_90_CW : GlyphOrientation.HORIZONTAL_0;
            int verticalForms = !vertical || vo == VerticalOrientation.R ? 0 : VERT;
            if (HangulShaper.form(first) != 0 || first >= 0xac00 && first <= 0xd7a3) {
                HangulShaper.map(b, face, text, cluster, next, COMMON | verticalForms | barrier, orientation);
                barrier = 0;
                continue;
            }
            if (IndicShaper.supported(first)) {
                int extended = IndicShaper.end(text, cluster, end);
                if (extended > next) {
                    next = extended;
                    graphemes.reset();
                    if (next < end) graphemes.accept(text.codePointAt(next));
                }
                IndicShaper.map(b, face, text, cluster, next, COMMON | verticalForms | barrier, orientation);
                barrier = text.charAt(next - 1) == 0x200c ? BARRIER : 0;
                continue;
            }
            int sequence = b.size;
            for (int p = cluster; p < next;) {
                int cp = text.codePointAt(p);
                p += Character.charCount(cp);
                if (selector(cp)) continue;
                // Prefer a supported canonical composition without changing the source interval.
                if (cp < 0x300 && p < next && text.charAt(p) >= 0x300 && text.charAt(p) < 0x370) {
                    String pair = java.text.Normalizer.normalize(text.substring(p - 1, p + 1),
                            java.text.Normalizer.Form.NFC);
                    if (pair.length() == 1 && face.glyphId(pair.charAt(0)) != 0) {
                        cp = pair.charAt(0);
                        p++;
                    }
                }
                int mask = COMMON | verticalForms;
                if (cursive) mask |= joining(b, cp, mongolian);
                var cls = UnicodeProperties.graphemeBreakClass(cp);
                if (cp == 0x200c) {
                    barrier = BARRIER;
                    sequence = b.size;
                }
                if (mongolian && cp == 0x180e) {
                    if (face.glyphId(cp) == 0) continue;
                    if (vertical && policy == TextOrientation.UPRIGHT) continue;
                    mask |= MVS;
                } else if (hidden(cp, cls, cursive)) continue;
                if (cp == 0x200d) {
                    hasJoiners = true;
                    mask |= JOINER;
                }
                if (cls == GraphemeBreakClass.EXTEND && (cp < 0x1f3fb || cp > 0x1f3ff)) mask |= MARK;
                int mapped = rtl ? UnicodeProperties.bidiMirror(cp) : cp;
                int base = face.glyphId(mapped), id = base;
                while (p < next && selector(text.codePointAt(p))) {
                    int vs = text.codePointAt(p);
                    int variant = face.glyphId(mapped, vs);
                    if (variant != 0 && variant != base) id = variant;
                    else if (mongolian && vs >= 0x180b && vs <= 0x180f) break;
                    p += Character.charCount(vs);
                }
                if (id == 0 && (cp == 0x200d || cp == 0x20e3)) continue;
                b.add(id, cluster, next, 1, mask | barrier, orientation);
                int main = b.size - 1;
                while (p < next && selector(text.codePointAt(p))) {
                    int vs = text.codePointAt(p);
                    int gid = face.glyphId(vs);
                    // FVS4 may have its own spacing presentation glyph in vertical fonts.
                    boolean spacing = vs == 0x180f && vertical && policy == TextOrientation.UPRIGHT;
                    if (gid != 0) b.add(gid, cluster, next, 1, spacing ? mask : mask | FVS, orientation);
                    p += Character.charCount(vs);
                }
                // All marks in a grapheme share its original UTF-16 interval.
                int ccc = cp < 0x300 ? 0 : UnicodeProperties.combiningClass(cp);
                // Shadda precedes Arabic vowel signs in the shaping order.
                if (cp == 0x0651) ccc = 22;
                int i = main;
                if (ccc == 0) sequence = b.size;
                else {
                    int boundary = (b.featureMasks[sequence] | barrier) & BARRIER;
                    while (i > sequence && b.attachment[i - 1] > ccc) {
                        b.attachment[i] = b.attachment[i - 1];
                        b.glyphIds[i] = b.glyphIds[i - 1];
                        b.featureMasks[i] = b.featureMasks[i - 1] & ~BARRIER;
                        i--;
                    }
                    b.attachment[i] = ccc;
                    b.glyphIds[i] = id;
                    b.featureMasks[i] = mask;
                    b.featureMasks[sequence] |= boundary;
                }
                barrier = 0;
            }
        }
    }

    /// Keeps a mapped emoji joiner available to a ligature lookup.
    private static boolean hidden(int cp, GraphemeBreakClass cls, boolean cursive) {
        if (cp == 0x200d) return cursive;
        // MVS influences joining but some fonts map it to a visible control symbol.
        if (cp == 0x180e) return true;
        if (cp == '\t') return false;
        return UnicodeProperties.isDefaultIgnorable(cp) || cls == GraphemeBreakClass.CONTROL
                || cls == GraphemeBreakClass.CR || cls == GraphemeBreakClass.LF;
    }

    /// Unicode 16 MVS and the legacy NNBSP spelling of a separated suffix.
    private static boolean suffixSeparator(int cp) {
        return cp == 0x180e || cp == 0x202f;
    }

    /// Transparent marks leave the preceding joining opportunity intact.
    /// Mongolian suffix separators disconnect the stem and select a joining suffix form.
    private int joining(ShapingBuffer b, int cp, boolean mongolian) {
        if (mongolian && suffixSeparator(cp)) {
            pending = -1;
            forced = false;
            return 0;
        }
        JoiningType type = UnicodeProperties.joiningType(cp);
        if (type == JoiningType.T) return 0;
        boolean joinsBack = type == JoiningType.D || type == JoiningType.R || type == JoiningType.C;
        boolean connected = joinsBack && (pending >= 0 || forced);
        if (connected && pending >= 0) {
            for (int i = pending; i < b.size && (i == pending || (b.featureMasks[i] & FVS) != 0); i++) {
                int mask = b.featureMasks[i];
                b.featureMasks[i] = mask & ~(ISOL | FINA) | ((mask & FINA) != 0 ? MEDI : INIT);
            }
        }
        forced = type == JoiningType.C;
        pending = type == JoiningType.L || type == JoiningType.D ? b.size : -1;
        if (type == JoiningType.U || type == JoiningType.C) return 0;
        return connected ? FINA : ISOL;
    }
}
