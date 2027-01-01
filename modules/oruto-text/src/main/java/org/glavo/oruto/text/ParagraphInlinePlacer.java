package org.glavo.oruto.text;

import java.util.Arrays;
import java.util.Objects;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.unicode.ComplexLineBreakProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Computes tab stops, inline span padding, ligature caret distribution, baseline shifts,
/// and indivisible ruby/tate-chu-yoko groups.
@NotNullByDefault
final class ParagraphInlinePlacer {
    /// Utility class only.
    private ParagraphInlinePlacer() {}

    /// Computes the logical advance of a single space glyph for fallback tab expansion.
    static float spaceAdvance(ParagraphLayout.Item item) {
        var font = item.font();
        var style = item.style();
        if (font == null || style == null) return 0f;
        int gid = font.face().glyphId(' ');
        if (gid == 0) return style.fontSize() * 0.25f;
        return font.face().horizontalAdvance(gid) * (style.fontSize() / font.face().unitsPerEm());
    }

    /// Returns true if {@code item} starts a contiguous inline-boxed span run.
    static boolean isSpanStart(ParagraphLayout layout, ParagraphLayout.Item item, int idx) {
        var st = item.style();
        if (st == null || (st.inlinePaddingStart() == 0f && st.inlinePaddingEnd() == 0f)) return false;
        if (idx == 0) return true;
        var prev = layout.items.get(idx - 1).style();
        return prev == null || prev.styleTag() != st.styleTag()
                || prev.inlinePaddingStart() != st.inlinePaddingStart()
                || prev.inlinePaddingEnd() != st.inlinePaddingEnd();
    }

    /// Returns true if {@code item} ends a contiguous inline-boxed span run.
    static boolean isSpanEnd(ParagraphLayout layout, ParagraphLayout.Item item, int idx) {
        var st = item.style();
        if (st == null || (st.inlinePaddingStart() == 0f && st.inlinePaddingEnd() == 0f)) return false;
        if (idx + 1 >= layout.items.size()) return true;
        var next = layout.items.get(idx + 1).style();
        return next == null || next.styleTag() != st.styleTag()
                || next.inlinePaddingStart() != st.inlinePaddingStart()
                || next.inlinePaddingEnd() != st.inlinePaddingEnd();
    }

    /// Returns extra inline box padding contributed at grapheme {@code p} inside {@code [rowStart, rowEnd)}.
    static float inlinePaddingAt(ParagraphLayout layout, int p, int rowStart, int rowEnd) {
        if (!layout.hasInlinePadding()) return 0f;
        int idx = layout.indexAt(p);
        var item = layout.items.get(idx);
        var st = item.style();
        if (st == null) return 0f;
        float pad = 0f;
        if (st.inlinePaddingStart() > 0f
                && ((p == item.start() && isSpanStart(layout, item, idx))
                        || (st.inlinePaddingClone() && p == rowStart))) {
            pad += st.inlinePaddingStart();
        }
        int after = layout.next(p);
        if (st.inlinePaddingEnd() > 0f
                && ((after == item.end() && isSpanEnd(layout, item, idx))
                        || (st.inlinePaddingClone() && after == rowEnd))) {
            pad += st.inlinePaddingEnd();
        }
        return pad;
    }

    /// Computes effective inline advance of grapheme {@code p} inside {@code [rowStart, rowEnd)}
    /// accounting for dynamic tab stops, inline span padding, and CJK punctuation trimming.
    static float effectiveAdvance(ParagraphLayout layout, int p, int rowStart, int rowEnd, float currentPen) {
        float w = layout.widths[p];
        float extraPad = inlinePaddingAt(layout, p, rowStart, rowEnd);
        var format = layout.constraints.paragraphFormat();
        var tabStops = format.tabStops();
        if (tabStops != null && layout.text.charAt(p) == '\t') {
            float spaceAdv = spaceAdvance(layout.items.get(layout.indexAt(p)));
            return Math.max(0f, tabStops.nextStop(currentPen, spaceAdv) - currentPen) + extraPad;
        }
        var trim = format.spacingTrim();
        if (trim != TextSpacingTrim.NONE && w > 0f) {
            int cp = layout.text.codePointAt(p);
            float reduction = 0f;
            if (trim == TextSpacingTrim.TRIM_START && p == rowStart && CJKTypography.isFullwidthOpen(cp)) {
                reduction += 0.5f * w;
            } else if (p > rowStart) {
                int prev = layout.previous(p);
                if (prev >= rowStart && CJKTypography.shouldTrimLeadingAfter(layout.text.codePointAt(prev), cp)) {
                    reduction += 0.5f * w;
                }
            }
            int nextPos = layout.next(p);
            if (nextPos < rowEnd && (layout.flags[nextPos] & ParagraphLayout.HARD) == 0
                    && CJKTypography.shouldTrimTrailing(cp, layout.text.codePointAt(nextPos))) {
                reduction += 0.5f * w;
            }
            return Math.max(0f, w - reduction) + extraPad;
        }
        return w + extraPad;
    }

    /// Interpolates caret positions through a ligature at the original grapheme stops.
    static void distribute(ParagraphLayout layout, ShapingBuffer b, int start, int end) {
        var widths = layout.widths;
        Arrays.fill(widths, start, end, 0);
        for (int i = 0; i < b.size;) {
            int p = b.clusters[i], limit = b.clusterEnds[i];
            float width = b.advances[i++];
            while (i < b.size && b.clusters[i] == p) {
                limit = Math.max(limit, b.clusterEnds[i]);
                width += b.advances[i++];
            }
            int count = 1;
            for (int q = layout.next(p); q < limit; q = layout.next(q)) count++;
            for (; p < limit; p = layout.next(p)) widths[p] = width / count;
        }
    }

    /// Resolves the cross-axis baseline displacement for line measurement and placement.
    static float baselineShift(ParagraphLayout layout, ParagraphLayout.Item item, boolean rotated) {
        var font = Objects.requireNonNull(item.font());
        return layout.constraints.baseline().shift(font.face(), item.script(),
                layout.constraints.writingMode().isVertical(), rotated,
                Objects.requireNonNull(item.style()).fontSize() / font.face().unitsPerEm());
    }

    /// Lays out an unconstrained nested paragraph for ruby or tate-chu-yoko groups.
    private static TextLayoutResult nested(ParagraphLayout layout, String value, TextStyle style, WritingMode mode) {
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, mode, layout.constraints.baseDirection(),
                TextAlign.START, layout.constraints.revision(), layout.constraints.maxLineChunks())
                .withHyphens(Hyphens.NONE)
                .withBaseline(layout.constraints.baseline());
        return new LinePlacer(new ParagraphLayout(TextParagraph.of(value, style), limits, layout.shaper(),
                ComplexLineBreakProvider.NONE)).place();
    }

    /// Builds an indivisible base + optional ruby annotation group.
    static ParagraphLayout.Group group(ParagraphLayout layout, String value, TextStyle style,
                                       @Nullable RubyAnnotation ruby) {
        var mode = layout.constraints.writingMode();
        boolean vertical = mode.isVertical(), combine = vertical && style.combineUpright();
        float em = style.fontSize();
        var builder = style.resized(em);
        if (combine) {
            var width = switch (value.codePointCount(0, value.length())) {
                case 2 -> "hwid";
                case 3 -> "twid";
                case 4 -> "qwid";
                default -> null;
            };
            if (width != null) builder.feature(new FontFeature(TableTag.of(width), 1));
        }
        var base = nested(layout, value, builder.build(), combine ? WritingMode.HORIZONTAL_TB : mode);
        float advance = combine ? em : vertical ? base.extent().height() : base.extent().width();
        float before = combine ? em / 2 : base.firstBaseline();
        float after = combine ? em / 2 : (vertical ? base.extent().width() : base.extent().height()) - before;
        if (ruby == null) return new ParagraphLayout.Group(base, null, combine, advance, before, after, 0);
        var reading = nested(layout, ruby.text(),
                style.resized(em * ruby.scale()).decoration(TextDecoration.NONE).build(), mode);
        boolean leading = (ruby.position() == RubyPosition.OVER) != (mode == WritingMode.VERTICAL_RL);
        float block = vertical ? reading.extent().width() : reading.extent().height();
        advance = Math.max(advance, vertical ? reading.extent().height() : reading.extent().width());
        return new ParagraphLayout.Group(base, reading, combine, advance, before + (leading ? block : 0),
                after + (leading ? 0 : block), leading ? -before - block : after);
    }
}
