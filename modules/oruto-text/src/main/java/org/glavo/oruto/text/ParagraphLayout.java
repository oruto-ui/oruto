package org.glavo.oruto.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.unicode.BidiParagraph;
import org.glavo.oruto.text.unicode.BidiResolver;
import org.glavo.oruto.text.unicode.BuiltInComplexLineBreakProvider;
import org.glavo.oruto.text.unicode.ComplexLineBreakProvider;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import org.glavo.oruto.text.unicode.LineBreakClass;
import org.glavo.oruto.text.unicode.LineBreaker;
import org.glavo.oruto.text.unicode.UnicodeProperties;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Logical run itemization and line fitting coordinator. Arrays use absolute UTF-16 coordinates.
@NotNullByDefault
final class ParagraphLayout {
    /// Grapheme starts, optional wraps, hard separators, and directional flags.
    static final byte STOP = 1, SOFT = 2, HARD = 4, RTL = 8;
    /// Line contains mixed directions or zero-advance clusters.
    static final byte AMBIGUOUS = 16;
    /// Protected non-breaking boundary flag.
    static final byte JOIN = 64;

    /// Source text with atomic placeholders.
    final String text;
    /// Requested writing system and viewport.
    final TextLayoutConstraints constraints;
    /// Resolved directional levels.
    final BidiParagraph bidi;
    /// Original text and styles.
    private final TextParagraph source;
    /// Shared shaping workspace.
    private final TextShaper shaper;
    /// Grapheme and line decisions.
    final byte[] flags;
    /// Inline advance at each grapheme start.
    final float[] widths;
    /// Logical shaping runs.
    final List<Item> items = new ArrayList<>();
    /// True when any run reserves inline start/end box padding.
    private boolean anyInlinePadding;
    /// Lines in reading order.
    final List<Row> rows = new ArrayList<>();
    /// Sum of all line heights or column widths.
    float blockExtent;
    /// Widest shaped line.
    float inlineExtent;
    /// True if text continues past the visible end.
    boolean truncated;
    /// Overflow marker placed independently of the last BiDi run.
    @Nullable Marker marker;

    /// Shaped overflow text has no source characters of its own.
    @NotNullByDefault
    record Marker(String text, Item item, float width) {}

    /// A contiguous run with one font and embedding level, or one atomic embed.
    @NotNullByDefault
    record Item(int start, int end, @Nullable TextStyle style, @Nullable FontEntry font,
                TableTag script, @Nullable InlineEmbed embed, @Nullable Group group) {
        Item(int start, int end, @Nullable TextStyle style, @Nullable FontEntry font,
             TableTag script, @Nullable InlineEmbed embed) {
            this(start, end, style, font, script, embed, null);
        }
    }

    /// An indivisible run with independent base and annotation shaping.
    @NotNullByDefault
    record Group(TextLayoutResult base, @Nullable TextLayoutResult reading, boolean combine,
                 float advance, float before, float after, float readingOffset) {}

    /// Logical line metrics before block-axis positioning.
    @NotNullByDefault
    record Row(int start, int end, float width, float before, float after, @Nullable Marker suffix,
               float indent, float inlineOffset, float blockOffset, float availableWidth) {
        /// Standard uniform-measure row without per-line exclusion shifts.
        Row(int start, int end, float width, float before, float after, @Nullable Marker suffix, float indent) {
            this(start, end, width, before, after, suffix, indent, 0f, Float.NaN, Float.NaN);
        }
    }

    /// Analyzes once before choosing line edges.
    ParagraphLayout(TextParagraph source, TextLayoutConstraints constraints, TextShaper shaper,
                    ComplexLineBreakProvider dictionary) {
        this.source = source;
        this.constraints = constraints;
        this.shaper = shaper;
        this.text = source.text();
        this.bidi = BidiResolver.resolve(text, constraints.baseDirection());
        this.flags = new byte[text.length() + 1];
        this.widths = new float[text.length()];
        var state = new GraphemeBreaker.State();
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            if (state.accept(cp)) flags[i] = STOP;
            var c = UnicodeProperties.lineBreakClass(cp);
            if (c == LineBreakClass.BK || c == LineBreakClass.LF || c == LineBreakClass.CR
                    || c == LineBreakClass.NL) flags[i] |= HARD;
            i += Character.charCount(cp);
        }
        flags[text.length()] = STOP;
        LineBreaker.forEachBreak(text, dictionary, (i, kind) -> flags[i] |= SOFT);
        for (var span : source.spans) {
            if (span.embed() != null) {
                flags[span.start()] |= STOP | SOFT;
                flags[span.end()] |= STOP | SOFT;
            }
        }
        for (int i = 1; i < text.length(); i++) {
            if (LineBreaker.protectedBoundary(text, i) && ((flags[i] | flags[i - 1]) & HARD) == 0) {
                flags[i] = (byte) (flags[i] & ~SOFT | JOIN);
            }
        }
        // Keep Mongolian narrow-space suffixes attached to their stem during emergency wrapping.
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != 0x180e && c != 0x202f) continue;
            int start = i, end = i + 1;
            while (start > 0 && mongolianLetter(text.charAt(start - 1))) start--;
            while (end < text.length() && mongolianLetter(text.charAt(end))) end++;
            if (start < i && end > i + 1) {
                for (int j = start + 1; j < end; j++) flags[j] |= JOIN;
            }
        }
        ParagraphItemizer.itemize(this, source);
        for (var item : items) {
            if (item.style != null && (item.style.inlinePaddingStart() > 0f || item.style.inlinePaddingEnd() > 0f)) {
                anyInlinePadding = true;
                break;
            }
        }
        if (dictionary == BuiltInComplexLineBreakProvider.INSTANCE) {
            for (int p = 1; p < text.length(); p++) {
                int cp = text.charAt(p);
                if (cp >= 0xe00 && cp <= 0x17ff && !BuiltInComplexLineBreakProvider.syllableBoundary(text, p)) {
                    flags[p] |= JOIN;
                }
            }
        }
        var breaker = new ParagraphLineBreaker(this);
        if (constraints.hyphens() == Hyphens.AUTO) breaker.applyAutomaticHyphens();
        for (int p = text.indexOf(0xad); p >= 0; p = text.indexOf(0xad, p + 1)) {
            flags[p] &= ~SOFT;
            flags[p + 1] &= ~SOFT;
            if (constraints.hyphens() != Hyphens.NONE && p + 1 < text.length()
                    && (flags[p + 1] & HARD) == 0) {
                flags[p + 1] |= SOFT | ParagraphLineBreaker.HYPHEN;
            }
        }
        for (var item : items) measure(item, item.start, item.end);
        breaker.wrap();
    }

    /// Package-private accessor to the shared shaping workspace.
    TextShaper shaper() { return shaper; }
    /// Package-private accessor to the default paragraph style.
    @Nullable TextStyle defaultStyle() { return source.defaultStyle; }
    /// Package-private accessor to the source span count.
    int spanCount() { return source.spans.size(); }
    /// Package-private flag indicating whether any run reserves inline padding.
    boolean hasInlinePadding() { return anyInlinePadding; }

    /// Next cached grapheme stop.
    int next(int i) {
        do i++; while ((flags[i] & STOP) == 0);
        return i;
    }

    /// Preceding cached grapheme stop.
    int previous(int i) {
        do i--; while ((flags[i] & STOP) == 0);
        return i;
    }

    /// Locates the item containing offset {@code p} without scanning earlier lines.
    int indexAt(int p) {
        int low = 0, high = items.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (items.get(mid).end <= p) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    /// Shapes {@code [start, end)} starting with disconnected joining state.
    ShapingBuffer shape(Item item, int start, int end, boolean rtl) {
        return ParagraphItemizer.shape(this, item, start, end, rtl, text.length());
    }

    /// Shapes {@code [start, end)} applying word spacing and autospace up to {@code rowEnd}.
    ShapingBuffer shape(Item item, int start, int end, boolean rtl, int rowEnd) {
        return ParagraphItemizer.shape(this, item, start, end, rtl, rowEnd);
    }

    /// Applies CJK punctuation trim inside {@code [rowStart, rowEnd)}.
    void applySpacingTrim(ShapingBuffer buffer, int rowStart, int rowEnd, boolean rtl) {
        ParagraphItemizer.applySpacingTrim(this, buffer, rowStart, rowEnd, rtl);
    }

    /// Shapes an overflow or hyphen marker independently of surrounding BiDi runs.
    ShapingBuffer shapeMarker(Marker suffix, boolean rtl) {
        var item = suffix.item();
        return shaper.shape(suffix.text(), 0, suffix.text().length(), Objects.requireNonNull(item.style()),
                Objects.requireNonNull(item.font()), ParagraphItemizer.DEFAULT_SCRIPT, rtl, constraints.writingMode());
    }

    /// Returns the logical advance of a single space glyph for fallback tab expansion.
    float spaceAdvance(Item item) {
        return ParagraphInlinePlacer.spaceAdvance(item);
    }

    /// Returns true if {@code item} starts a contiguous inline-boxed span run.
    boolean isSpanStart(Item item, int idx) {
        return ParagraphInlinePlacer.isSpanStart(this, item, idx);
    }

    /// Returns true if {@code item} ends a contiguous inline-boxed span run.
    boolean isSpanEnd(Item item, int idx) {
        return ParagraphInlinePlacer.isSpanEnd(this, item, idx);
    }

    /// Interpolates caret stops across a ligature cluster.
    void distribute(ShapingBuffer b, int start, int end) {
        ParagraphInlinePlacer.distribute(this, b, start, end);
    }

    /// Resolves cross-axis baseline displacement for measurement and placement.
    float baselineShift(Item item, boolean rotated) {
        return ParagraphInlinePlacer.baselineShift(this, item, rotated);
    }

    /// Measures a shaped range, including partial runs after wrapping.
    void measure(Item item, int start, int end) {
        if (item.group != null) {
            int count = 0;
            for (int p = start; p < end; p = next(p)) count++;
            for (int p = start; p < end; p = next(p)) widths[p] = item.group.advance / count;
        } else if (item.embed != null) {
            widths[start] = item.embed.inlineSize();
        } else if ((flags[start] & HARD) == 0) {
            distribute(shape(item, start, end, (bidi.levelAt(start) & 1) != 0), start, end);
        }
    }

    /// Returns true for breakable inline space characters allowed to hang past the wrap boundary.
    static boolean isHangingSpace(int cp) {
        return cp == ' ' || cp == '\u2000' || cp == '\u2001' || cp == '\u2002'
                || cp == '\u2003' || cp == '\u2004' || cp == '\u2005' || cp == '\u2006'
                || cp == '\u2008' || cp == '\u2009' || cp == '\u200A'
                || cp == '\u205F' || cp == '\u3000';
    }

    /// Letters and selectors belonging to a Mongolian word.
    private static boolean mongolianLetter(char c) {
        return c >= 0x1820 && c <= 0x18aa || c >= 0x180b && c <= 0x180d || c == 0x180f;
    }
}
