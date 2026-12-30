package org.glavo.oruto.text;

import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.unicode.BidiParagraph;
import org.glavo.oruto.text.unicode.BidiResolver;
import org.glavo.oruto.text.unicode.ComplexLineBreakProvider;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import org.glavo.oruto.text.unicode.LineBreakClass;
import org.glavo.oruto.text.unicode.LineBreaker;
import org.glavo.oruto.text.unicode.UnicodeProperties;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Logical run itemization and line fitting. Arrays use absolute UTF-16 coordinates.
@NotNullByDefault
final class ParagraphLayout {
    /// Bounds per-shape scratch even for unwrapped source code.
    private static final int CHUNK = 4096;
    /// Unresolved script for common characters.
    private static final TableTag DEFAULT = TableTag.of("DFLT");
    /// Grapheme starts, optional wraps and hard separators.
    static final byte STOP = 1, SOFT = 2, HARD = 4, RTL = 8;
    /// Line contains mixed directions or zero-advance clusters.
    static final byte AMBIGUOUS = 16;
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
    /// A marker belongs to the visual edge, independently of the last bidi run.
    @Nullable Marker marker;
    private static final byte HYPHEN = 32;
    static final byte JOIN = 64;
    private java.util.@Nullable Map<Integer, Marker> hyphens;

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
        text = source.text();
        bidi = BidiResolver.resolve(text, constraints.baseDirection());
        flags = new byte[text.length() + 1];
        widths = new float[text.length()];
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
        // Even emergency wrapping must move a separated suffix with its Mongolian stem.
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
        itemize();
        for (var item : items) {
            if (item.style != null && (item.style.inlinePaddingStart() > 0f || item.style.inlinePaddingEnd() > 0f)) {
                anyInlinePadding = true;
                break;
            }
        }
        if (dictionary == org.glavo.oruto.text.unicode.BuiltInComplexLineBreakProvider.INSTANCE) {
            for (int p = 1; p < text.length(); p++) {
                int cp = text.charAt(p);
                if (cp >= 0xe00 && cp <= 0x17ff && !org.glavo.oruto.text.unicode.BuiltInComplexLineBreakProvider
                        .syllableBoundary(text, p)) flags[p] |= JOIN;
            }
        }
        if (constraints.hyphens() == Hyphens.AUTO) automatic();
        for (int p = text.indexOf(0xad); p >= 0; p = text.indexOf(0xad, p + 1)) {
            flags[p] &= ~SOFT;
            flags[p + 1] &= ~SOFT;
            if (constraints.hyphens() != Hyphens.NONE && p + 1 < text.length()
                    && (flags[p + 1] & HARD) == 0) flags[p + 1] |= SOFT | HYPHEN;
        }
        for (var item : items) measure(item, item.start, item.end);
        wrap();
    }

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

    /// Resolves leading Common characters from the first specific script in this span.
    private TableTag initialScript(int p, int end) {
        for (; p < end && (flags[p] & HARD) == 0; p = next(p)) {
            var script = UnicodeProperties.openTypeScriptTag(text.codePointAt(p));
            if (!script.equals(DEFAULT)) return script;
        }
        return DEFAULT;
    }

    /// Preserves grapheme boundaries across style changes and fallback.
    private void itemize() {
        int p = 0;
        for (var span : source.spans) {
            if (p >= span.end()) continue;
            if (span.embed() != null) {
                items.add(new Item(p, span.end(), null, null, DEFAULT, span.embed()));
                p = span.end();
                continue;
            }
            var style = Objects.requireNonNull(span.style());
            if (span.ruby() != null || style.combineUpright() && constraints.writingMode().isVertical()) {
                var group = group(text.substring(p, span.end()), style, span.ruby());
                items.add(new Item(p, span.end(), style, null, DEFAULT, null, group));
                for (int q = next(p); q < span.end(); q = next(q)) flags[q] |= JOIN;
                p = span.end();
                continue;
            }
            int end = (flags[span.end()] & STOP) != 0 ? span.end() : next(span.end());
            if (constraints.writingMode().isVertical()
                    && (style.textOrientation() == TextOrientation.CJK_SMART || style.combineDigits() > 0)) {
                verticalItems(p, end, style);
            } else itemizeRange(p, end, style);
            p = end;
        }
    }

    private static final byte LATIN_GAP = (byte) 128;

    private static boolean digit(int cp) { return cp >= '0' && cp <= '9'; }

    private static boolean latin(int cp) {
        return digit(cp) || cp >= 'A' && cp <= 'Z' || cp >= 'a' && cp <= 'z'
                || cp >= 0xc0 && cp <= 0x24f && Character.isLetter(cp);
    }

    private static boolean bridge(int cp) {
        return cp < 128 && " .,:;!?-_/+#@&'\"()%$".indexOf(cp) >= 0;
    }

    private static boolean boundary(int cp) {
        return !latin(cp) && ".-+/_$%'".indexOf(cp) < 0;
    }

    private static boolean cjk(int cp) {
        return Character.isIdeographic(cp) || cp >= 0x3040 && cp <= 0x30ff || cp >= 0xac00 && cp <= 0xd7a3;
    }

    /// Partition only at grapheme stops. Run-level policy changes retain source offsets.
    private void verticalItems(int start, int end, TextStyle style) {
        boolean smart = style.textOrientation() == TextOrientation.CJK_SMART;
        var sideways = smart ? style.resized(style.fontSize()).textOrientation(TextOrientation.SIDEWAYS).build() : style;
        var upright = smart ? style.resized(style.fontSize()).textOrientation(TextOrientation.UPRIGHT).build() : style;
        int plain = start;
        for (int p = start; p < end;) {
            if (!latin(text.codePointAt(p))) {
                p = next(p);
                continue;
            }
            int a = p;
            boolean numeric = true;
            while (p < end && latin(text.codePointAt(p))) {
                int q = next(p);
                numeric &= digit(text.charAt(p)) && q == p + 1;
                p = q;
            }
            boolean isolated = (a == start || boundary(text.codePointBefore(a)))
                    && (p == end || boundary(text.codePointAt(p)));
            boolean combine = numeric && isolated && p - a >= 2 && p - a <= style.combineDigits();
            if (!smart && !combine) continue;
            if (plain < a) itemizeRange(plain, a, style);
            if (combine) {
                var combined = style.resized(style.fontSize()).combineUpright(true).build();
                items.add(new Item(a, p, combined, null, DEFAULT, null,
                        group(text.substring(a, p), combined, null)));
            } else if (isolated && p == a + 1 && text.charAt(a) < 128) {
                itemizeRange(a, p, upright);
            } else {
                int last = p;
                while (p < end && (latin(text.codePointAt(p)) || bridge(text.codePointAt(p)))) {
                    if (text.charAt(p) != ' ') last = next(p);
                    p = next(p);
                }
                p = last;
                if (a > 0 && cjk(text.codePointBefore(a))) flags[a] |= LATIN_GAP;
                if (p < text.length() && cjk(text.codePointAt(p))) flags[p] |= LATIN_GAP;
                itemizeRange(a, p, sideways);
            }
            if (combine || smart) for (int q = next(a); q < p; q = next(q)) flags[q] |= JOIN;
            plain = p;
        }
        if (plain < end) itemizeRange(plain, end, style);
    }

    private void itemizeRange(int p, int end, TextStyle style) {
        var script = initialScript(p, end);
        while (p < end) {
            int start = p;
            int level = bidi.levelAt(start);
            boolean rtl = (level & 1) != 0;
            var font = (flags[start] & HARD) != 0 ? style.fonts().entries().getFirst()
                    : style.fonts().cluster(text, p, next(p), rtl);
            var current = UnicodeProperties.openTypeScriptTag(text.codePointAt(p));
            if (!current.equals(DEFAULT)) script = current;
            p = next(p);
            if ((flags[start] & HARD) != 0) {
                script = initialScript(p, end);
            } else {
                int safe = start;
                while (p < end && (flags[p] & HARD) == 0
                        && bidi.levelAt(p) == level) {
                    if ((flags[p] & SOFT) != 0) safe = p;
                    if (p - start >= CHUNK) {
                        // Keep the word crossing a scratch boundary together whenever possible.
                        if (safe - start >= CHUNK / 2) p = safe;
                        break;
                    }
                    var tag = UnicodeProperties.openTypeScriptTag(text.codePointAt(p));
                    if (!tag.equals(DEFAULT) && !tag.equals(script)) break;
                    int q = next(p);
                    if (!UnicodeProperties.isDefaultIgnorable(text.codePointAt(p))
                            && style.fonts().cluster(text, p, q, rtl) != font) {
                        q = bridgeNeutrals(p, end, level, font, style.fonts());
                        if (q == p) break;
                    }
                    p = q;
                }
            }
            items.add(new Item(start, p, style, style.resolve(font), script, null));
        }
    }

    private int bridgeNeutrals(int start, int end, int level, FontEntry font, FontFallbackChain fonts) {
        if (font == fonts.entries().getFirst()) return start;
        // Emoji fonts can give spaces the advance of an entire pictograph.
        if (text.charAt(start) == ' ') {
            int preceding = text.codePointAt(previous(start));
            if (UnicodeProperties.isEmojiPresentation(preceding) || UnicodeProperties.isExtendedPictographic(preceding)
                    || text.charAt(start - 1) == 0x20e3) return start;
        }
        boolean rtl = (level & 1) != 0;
        int p = start;
        while (p < end && (flags[p] & HARD) == 0 && bidi.levelAt(p) == level) {
            int cp = text.codePointAt(p);
            boolean neutral = switch (Character.getType(cp)) {
                case Character.SPACE_SEPARATOR, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
                     Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION,
                     Character.FINAL_QUOTE_PUNCTUATION, Character.OTHER_PUNCTUATION -> true;
                default -> false;
            };
            int q = next(p);
            if (!neutral || q != p + Character.charCount(cp)) {
                return p > start && fonts.cluster(text, p, q, rtl) == font ? p : start;
            }
            if (font.face().glyphId(rtl ? UnicodeProperties.bidiMirror(cp) : cp) == 0 || q - start >= CHUNK)
                return start;
            p = q;
        }
        return start;
    }

    /// Locates a containing run without scanning earlier lines.
    int indexAt(int p) {
        int low = 0, high = items.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (items.get(mid).end <= p) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    /// Always starts with disconnected joining state at a real line edge.
    ShapingBuffer shape(Item item, int start, int end, boolean rtl) {
        return shape(item, start, end, rtl, text.length());
    }

    /// Shapes {@code [start, end)} and applies word spacing and autospace adjustments up to {@code rowEnd}.
    ShapingBuffer shape(Item item, int start, int end, boolean rtl, int rowEnd) {
        var style = Objects.requireNonNull(item.style);
        var buffer = shaper.shape(text, start, end, style,
                Objects.requireNonNull(item.font), item.script, rtl, constraints.writingMode());
        // A shaping cluster may begin inside an indivisible conjunct. Preserve grapheme caret stops.
        for (int i = 0; i < buffer.size; i++) {
            int p = buffer.clusters[i];
            if ((flags[p] & STOP) == 0) buffer.clusters[i] = i == 0 ? start : buffer.clusters[i - 1];
            int limit = buffer.clusterEnds[i];
            if ((flags[limit] & STOP) == 0) buffer.clusterEnds[i] = next(limit);
        }
        if (buffer.size > 0 && (flags[end] & LATIN_GAP) != 0)
            buffer.advances[buffer.size - 1] += style.fontSize() * 0.15f;
        float wordSpacing = style.wordSpacing();
        boolean autospace = constraints.paragraphFormat().autospace() == TextAutospace.IDEOGRAPH_ALPHA_NUMERIC;
        if (buffer.size > 0 && (wordSpacing != 0f || autospace)) {
            float autoGap = 0.125f * style.fontSize();
            for (int i = 0; i < buffer.size; ) {
                int c = buffer.clusters[i];
                int clusterEnd = i + 1;
                while (clusterEnd < buffer.size && buffer.clusters[clusterEnd] == c) clusterEnd++;
                int target = clusterEnd - 1;
                if (rtl) {
                    target = i;
                    for (int k = i; k < clusterEnd; k++) {
                        if (buffer.advances[k] > 0) {
                            target = k;
                            break;
                        }
                    }
                }
                int cp = text.codePointAt(c);
                if (wordSpacing != 0f && CjkTypography.isWordSpace(cp)) {
                    buffer.advances[target] += wordSpacing;
                }
                if (autospace) {
                    int nextStart = clusterEnd < buffer.size ? buffer.clusters[clusterEnd] : end;
                    if (nextStart < rowEnd && (flags[nextStart] & HARD) == 0
                            && CjkTypography.needsAutospace(cp, text.codePointAt(nextStart))) {
                        buffer.advances[target] += autoGap;
                    }
                }
                i = clusterEnd;
            }
        }
        return buffer;
    }

    /// Computes leading and trailing trim adjustments for full-width punctuation inside {@code [rowStart, rowEnd)}.
    void applySpacingTrim(ShapingBuffer buffer, int rowStart, int rowEnd, boolean rtl) {
        var mode = constraints.paragraphFormat().spacingTrim();
        if (mode == TextSpacingTrim.NONE || buffer.size == 0) return;
        boolean trimStart = mode == TextSpacingTrim.TRIM_START;
        boolean vertical = constraints.writingMode().isVertical();
        for (int i = 0; i < buffer.size; ) {
            int c = buffer.clusters[i];
            int clusterEnd = i + 1;
            while (clusterEnd < buffer.size && buffer.clusters[clusterEnd] == c) clusterEnd++;
            float adv = 0f;
            for (int k = i; k < clusterEnd; k++) adv += buffer.advances[k];
            if (adv > 0f && c >= rowStart && c < rowEnd) {
                int cp = text.codePointAt(c);
                float leadTrim = 0f;
                float trailTrim = 0f;
                if (trimStart && c == rowStart && CjkTypography.isFullwidthOpen(cp)) {
                    leadTrim = 0.5f * adv;
                } else if (c > rowStart) {
                    int prev = previous(c);
                    if (prev >= rowStart && CjkTypography.shouldTrimLeadingAfter(text.codePointAt(prev), cp)) {
                        leadTrim = 0.5f * adv;
                    }
                }
                int nextPos = next(c);
                if (nextPos < rowEnd && (flags[nextPos] & HARD) == 0
                        && CjkTypography.shouldTrimTrailing(cp, text.codePointAt(nextPos))) {
                    trailTrim = 0.5f * adv;
                }
                if (leadTrim != 0f || trailTrim != 0f) {
                    float totalTrim = Math.min(adv, leadTrim + trailTrim);
                    int target = clusterEnd - 1;
                    if (rtl) {
                        target = i;
                        for (int k = i; k < clusterEnd; k++) {
                            if (buffer.advances[k] > 0) {
                                target = k;
                                break;
                            }
                        }
                    }
                    buffer.advances[target] = Math.max(0f, buffer.advances[target] - totalTrim);
                    if (leadTrim != 0f) {
                        for (int k = i; k < clusterEnd; k++) {
                            if (vertical) buffer.yOffset[k] -= leadTrim;
                            else buffer.xOffset[k] -= leadTrim;
                        }
                    }
                }
            }
            i = clusterEnd;
        }
    }

    /// Computes the logical advance of a single space glyph for fallback tab expansion.
    float spaceAdvance(Item item) {
        var font = item.font;
        var style = item.style;
        if (font == null || style == null) return 0f;
        int gid = font.face().glyphId(' ');
        if (gid == 0) return style.fontSize() * 0.25f;
        return font.face().horizontalAdvance(gid) * (style.fontSize() / font.face().unitsPerEm());
    }

    /// Returns true if {@code item} starts a contiguous inline-boxed span run.
    boolean isSpanStart(Item item, int idx) {
        var st = item.style;
        if (st == null || (st.inlinePaddingStart() == 0f && st.inlinePaddingEnd() == 0f)) return false;
        if (idx == 0) return true;
        var prev = items.get(idx - 1).style;
        return prev == null || prev.styleTag() != st.styleTag()
                || prev.inlinePaddingStart() != st.inlinePaddingStart()
                || prev.inlinePaddingEnd() != st.inlinePaddingEnd();
    }

    /// Returns true if {@code item} ends a contiguous inline-boxed span run.
    boolean isSpanEnd(Item item, int idx) {
        var st = item.style;
        if (st == null || (st.inlinePaddingStart() == 0f && st.inlinePaddingEnd() == 0f)) return false;
        if (idx + 1 >= items.size()) return true;
        var next = items.get(idx + 1).style;
        return next == null || next.styleTag() != st.styleTag()
                || next.inlinePaddingStart() != st.inlinePaddingStart()
                || next.inlinePaddingEnd() != st.inlinePaddingEnd();
    }

    /// Returns extra inline box padding contributed at grapheme {@code p} inside {@code [rowStart, rowEnd)}.
    private float inlinePaddingAt(int p, int rowStart, int rowEnd) {
        if (!anyInlinePadding) return 0f;
        int idx = indexAt(p);
        var item = items.get(idx);
        var st = item.style;
        if (st == null) return 0f;
        float pad = 0f;
        if (st.inlinePaddingStart() > 0f
                && ((p == item.start && isSpanStart(item, idx)) || (st.inlinePaddingClone() && p == rowStart))) {
            pad += st.inlinePaddingStart();
        }
        int after = next(p);
        if (st.inlinePaddingEnd() > 0f
                && ((after == item.end && isSpanEnd(item, idx)) || (st.inlinePaddingClone() && after == rowEnd))) {
            pad += st.inlinePaddingEnd();
        }
        return pad;
    }

    /// Computes the effective inline advance of grapheme {@code p} inside {@code [rowStart, rowEnd)}
    /// accounting for dynamic tab stops, inline span padding, and CJK punctuation trimming.
    private float effectiveAdvance(int p, int rowStart, int rowEnd, float currentPen) {
        float w = widths[p];
        float extraPad = inlinePaddingAt(p, rowStart, rowEnd);
        var format = constraints.paragraphFormat();
        var tabStops = format.tabStops();
        if (tabStops != null && text.charAt(p) == '\t') {
            float spaceAdv = spaceAdvance(items.get(indexAt(p)));
            return Math.max(0f, tabStops.nextStop(currentPen, spaceAdv) - currentPen) + extraPad;
        }
        var trim = format.spacingTrim();
        if (trim != TextSpacingTrim.NONE && w > 0f) {
            int cp = text.codePointAt(p);
            float reduction = 0f;
            if (trim == TextSpacingTrim.TRIM_START && p == rowStart && CjkTypography.isFullwidthOpen(cp)) {
                reduction += 0.5f * w;
            } else if (p > rowStart) {
                int prev = previous(p);
                if (prev >= rowStart && CjkTypography.shouldTrimLeadingAfter(text.codePointAt(prev), cp)) {
                    reduction += 0.5f * w;
                }
            }
            int nextPos = next(p);
            if (nextPos < rowEnd && (flags[nextPos] & HARD) == 0
                    && CjkTypography.shouldTrimTrailing(cp, text.codePointAt(nextPos))) {
                reduction += 0.5f * w;
            }
            return Math.max(0f, w - reduction) + extraPad;
        }
        return w + extraPad;
    }

    /// Returns the leading inline indent for a line inside its paragraph.
    private float lineIndent(boolean paragraphStart) {
        float indent = constraints.paragraphFormat().firstLineIndent();
        if (indent > 0f) return paragraphStart ? indent : 0f;
        if (indent < 0f) return paragraphStart ? 0f : -indent;
        return 0f;
    }

    /// Interpolates caret positions through a ligature at the original grapheme stops.
    void distribute(ShapingBuffer b, int start, int end) {
        Arrays.fill(widths, start, end, 0);
        for (int i = 0; i < b.size;) {
            int p = b.clusters[i], limit = b.clusterEnds[i];
            float width = b.advances[i++];
            while (i < b.size && b.clusters[i] == p) {
                limit = Math.max(limit, b.clusterEnds[i]);
                width += b.advances[i++];
            }
            int count = 1;
            for (int q = next(p); q < limit; q = next(q)) count++;
            for (; p < limit; p = next(p)) widths[p] = width / count;
        }
    }

    /// Measures a shaped range, including partial runs after wrapping.
    private void measure(Item item, int start, int end) {
        if (item.group != null) {
            int count = 0;
            for (int p = start; p < end; p = next(p)) count++;
            for (int p = start; p < end; p = next(p)) widths[p] = item.group.advance / count;
        } else if (item.embed != null) widths[start] = item.embed.inlineSize();
        else if ((flags[start] & HARD) == 0) {
            distribute(shape(item, start, end, (bidi.levelAt(start) & 1) != 0), start, end);
        }
    }

    /// Last fitting legal stop, allowing trailing whitespace and optional hanging punctuation past the limit.
    private int fit(int start, int limit) {
        return fit(start, limit, constraints.maxInlineExtent());
    }

    /// Last fitting legal stop against an explicit available inline measure.
    private int fit(int start, int limit, float maxMeasure) {
        var format = constraints.paragraphFormat();
        boolean fastDefault = !anyInlinePadding
                && format.spacingTrim() == TextSpacingTrim.NONE
                && format.tabStops() == null
                && !format.hangingPunctuation();
        int p = start, legal = start;
        float pen = 0;
        while (p < limit && (flags[p] & HARD) == 0) {
            float w = fastDefault ? widths[p] : effectiveAdvance(p, start, limit, pen);
            int unitEnd = next(p);
            while (unitEnd < limit && (flags[unitEnd] & JOIN) != 0) {
                w += fastDefault ? widths[unitEnd] : effectiveAdvance(unitEnd, start, limit, pen + w);
                unitEnd = next(unitEnd);
            }
            if (pen + w > maxMeasure && (flags[p] & JOIN) == 0) {
                if (isHangingSpace(text.codePointAt(p))) {
                    // Consume consecutive hanging spaces so they stay on this line without triggering a spurious wrap.
                    while (p < limit && (flags[p] & HARD) == 0 && isHangingSpace(text.codePointAt(p))) {
                        p = next(p);
                    }
                    if (p == limit || (flags[p] & (SOFT | HARD)) != 0) return p;
                    return legal > start ? legal : p;
                }
                if (format.hangingPunctuation() && CjkTypography.isHangingEnd(text.codePointAt(p))) {
                    int after = unitEnd;
                    while (after < limit && (flags[after] & HARD) == 0 && isHangingSpace(text.codePointAt(after))) {
                        after = next(after);
                    }
                    if (after == limit || (flags[after] & (SOFT | HARD)) != 0) {
                        return after;
                    }
                }
                if (p == start) return unitEnd;
                if (legal > start) return legal;
                while (p > start && ((flags[p] & (HYPHEN | JOIN)) != 0 || text.charAt(p) == 0xad)) p = previous(p);
                return p == start ? next(p) : p;
            }
            pen += w;
            p = unitEnd;
            // The last ellipsized row may retain a partial word, but never a partial grapheme.
            if ((flags[p] & (SOFT | JOIN)) == SOFT
                    && ((flags[p] & HYPHEN) == 0 || pen + hyphen(p).width() <= maxMeasure)
                    && (constraints.overflow() != TextOverflow.ELLIPSIS
                    || rows.size() + 1 != constraints.maxLines())) legal = p;
        }
        return p;
    }

    /// Returns true for breakable inline space characters that may hang past the line wrap boundary.
    static boolean isHangingSpace(int cp) {
        return cp == ' ' || cp == '\u2000' || cp == '\u2001' || cp == '\u2002'
                || cp == '\u2003' || cp == '\u2004' || cp == '\u2005' || cp == '\u2006'
                || cp == '\u2008' || cp == '\u2009' || cp == '\u200A'
                || cp == '\u205F' || cp == '\u3000';
    }

    /// Dispatches to exclusion-aware, greedy, balanced, or Knuth-Plass-style pretty line breaking.
    private void wrap() {
        if (!constraints.paragraphFormat().exclusions().isEmpty()) {
            wrapWithExclusions();
            return;
        }
        var mode = constraints.paragraphFormat().wrapMode();
        if (mode == TextWrapMode.BALANCE) {
            wrapBalanced();
        } else if (mode == TextWrapMode.PRETTY) {
            wrapPretty();
        } else {
            wrapGreedy(constraints.maxInlineExtent());
        }
    }

    /// Estimates the nominal block height of a line for initial exclusion intersection queries.
    private float estimateLineHeight() {
        float est = 0f;
        for (var item : items) {
            if (item.style != null) {
                est = Math.max(est, item.style.fontSize() * item.style.lineHeightMultiplier());
                break;
            }
        }
        if (est <= 0f && source.defaultStyle != null) {
            est = source.defaultStyle.fontSize() * source.defaultStyle.lineHeightMultiplier();
        }
        return est > 0f ? est : 1f;
    }

    /// Wraps text line-by-line around {@link LineExclusion} obstacles, expanding back to full width
    /// once lines advance past each obstacle's block extent.
    private void wrapWithExclusions() {
        var exclusions = constraints.paragraphFormat().exclusions();
        float maxInline = constraints.maxInlineExtent();
        float estLineH = estimateLineHeight();
        float currentBlock = 0f;
        int p = 0;
        int reshapedEnd = 0;
        boolean paragraphStart = true;

        if (text.isEmpty()) {
            addExcludedRow(0, 0, lineIndent(true), 0f, 0f, Math.max(0f, maxInline - lineIndent(true)));
            return;
        }

        while (p < text.length()) {
            if (reshapedEnd > p || p > 0) {
                int startItem = indexAt(p);
                Item firstItem = items.get(startItem);
                if (p > firstItem.start || reshapedEnd > p) {
                    int endItem = reshapedEnd > p ? indexAt(Math.min(reshapedEnd, text.length()) - 1) : startItem;
                    for (int idx = startItem; idx <= endItem; idx++) {
                        Item item = items.get(idx);
                        if (item.end > p && (idx > startItem || p > item.start || item.start < reshapedEnd)) {
                            measure(item, Math.max(p, item.start), item.end);
                        }
                    }
                    reshapedEnd = 0;
                }
            }

            float indent = lineIndent(paragraphStart);
            float lineStart = indent;
            float lineEnd = maxInline;
            float minGlyph = Math.max(1f, widths[p]);
            int jumps = 0;
            while (jumps <= exclusions.size() + 2) {
                lineStart = indent;
                lineEnd = maxInline;
                float bandTop = currentBlock;
                float bandBottom = currentBlock + estLineH;
                float nextClear = Float.POSITIVE_INFINITY;
                boolean overlapped = false;
                for (var excl : exclusions) {
                    if (!excl.intersectsBlockRange(bandTop, bandBottom)) continue;
                    overlapped = true;
                    nextClear = Math.min(nextClear, excl.blockEnd());
                    if (excl.inlineStart() <= lineStart + 1e-3f) {
                        lineStart = Math.max(lineStart, excl.inlineEnd());
                    } else if (Float.isFinite(lineEnd) && excl.inlineEnd() >= lineEnd - 1e-3f) {
                        lineEnd = Math.min(lineEnd, excl.inlineStart());
                    }
                }
                float avail = Float.isFinite(lineEnd) ? lineEnd - lineStart : Float.POSITIVE_INFINITY;
                if (avail >= minGlyph || !overlapped || !Float.isFinite(nextClear)) {
                    break;
                }
                // Advance cleanly past the blocking obstacle (bounded step prevents infinite loops).
                currentBlock = Math.max(nextClear, currentBlock + estLineH);
                jumps++;
            }
            float avail = Float.isFinite(lineEnd) ? Math.max(0f, lineEnd - lineStart) : Float.POSITIVE_INFINITY;

            int limit = (int) Math.min(text.length(), p + (long) CHUNK * constraints.maxLineChunks());
            while (limit < text.length() && ((flags[limit] & STOP) == 0 || (flags[limit] & JOIN) != 0)) limit++;
            int end = fit(p, limit, avail);
            while (end > p) {
                int first = indexAt(p), last = indexAt(end - 1);
                Item left = items.get(first), right = items.get(last);
                if (p != left.start || first == last && end != left.end) {
                    int pieceEnd = Math.min(end, left.end);
                    measure(left, p, pieceEnd);
                    if (pieceEnd < left.end) reshapedEnd = Math.max(reshapedEnd, pieceEnd);
                }
                if (last != first && end != right.end) {
                    measure(right, right.start, end);
                    reshapedEnd = Math.max(reshapedEnd, end);
                }
                int shorter = fit(p, end, avail);
                if (shorter == end) break;
                end = shorter;
            }
            if (rows.size() + 1 == constraints.maxLines()) {
                boolean oversized = p < end && widths[p] > avail;
                if (end < text.length() || oversized) {
                    truncated = true;
                    if (constraints.overflow() == TextOverflow.ELLIPSIS) end = ellipsize(p, end, avail);
                    addExcludedRow(p, end, indent, lineStart, currentBlock, avail);
                    return;
                }
            }
            Row emitted = addExcludedRow(p, end, indent, lineStart, currentBlock, avail);
            currentBlock += emitted.before() + emitted.after();
            p = end;
            paragraphStart = false;
            if (p < text.length() && (flags[p] & HARD) != 0) {
                p = next(p);
                paragraphStart = true;
                if (p == text.length()) {
                    addExcludedRow(p, p, lineIndent(true), lineIndent(true), currentBlock,
                            Math.max(0f, maxInline - lineIndent(true)));
                }
            }
        }
    }

    /// Re-shapes clipped runs, then rechecks fit because losing ligatures can increase width.
    private void wrapGreedy(float maxInline) {
        int p = 0;
        int reshapedEnd = 0;
        boolean paragraphStart = true;
        while (p < text.length()) {
            // Restore widths polluted by tentative line-break shaping or changed run-start joining context.
            if (reshapedEnd > p || p > 0) {
                int startItem = indexAt(p);
                Item firstItem = items.get(startItem);
                if (p > firstItem.start || reshapedEnd > p) {
                    int endItem = reshapedEnd > p ? indexAt(Math.min(reshapedEnd, text.length()) - 1) : startItem;
                    for (int idx = startItem; idx <= endItem; idx++) {
                        Item item = items.get(idx);
                        if (item.end > p && (idx > startItem || p > item.start || item.start < reshapedEnd)) {
                            measure(item, Math.max(p, item.start), item.end);
                        }
                    }
                    reshapedEnd = 0;
                }
            }
            float indent = lineIndent(paragraphStart);
            float avail = Math.max(0f, maxInline - indent);
            int limit = (int) Math.min(text.length(), p + (long) CHUNK * constraints.maxLineChunks());
            while (limit < text.length() && ((flags[limit] & STOP) == 0 || (flags[limit] & JOIN) != 0)) limit++;
            int end = fit(p, limit, avail);
            while (end > p) {
                int first = indexAt(p), last = indexAt(end - 1);
                Item left = items.get(first), right = items.get(last);
                if (p != left.start || first == last && end != left.end) {
                    int pieceEnd = Math.min(end, left.end);
                    measure(left, p, pieceEnd);
                    if (pieceEnd < left.end) reshapedEnd = Math.max(reshapedEnd, pieceEnd);
                }
                if (last != first && end != right.end) {
                    measure(right, right.start, end);
                    reshapedEnd = Math.max(reshapedEnd, end);
                }
                int shorter = fit(p, end, avail);
                if (shorter == end) break;
                end = shorter;
            }
            if (rows.size() + 1 == constraints.maxLines()) {
                boolean oversized = p < end && widths[p] > avail;
                if (end < text.length() || oversized) {
                    truncated = true;
                    if (constraints.overflow() == TextOverflow.ELLIPSIS) end = ellipsize(p, end, avail);
                    addRow(p, end, indent, avail);
                    return;
                }
            }
            addRow(p, end, indent, avail);
            p = end;
            paragraphStart = false;
            if (p < text.length() && (flags[p] & HARD) != 0) {
                p = next(p);
                paragraphStart = true;
                if (p == text.length()) addRow(p, p, lineIndent(true), Math.max(0f, maxInline - lineIndent(true)));
            }
        }
        if (text.isEmpty()) addRow(0, 0, lineIndent(true), Math.max(0f, maxInline - lineIndent(true)));
    }

    /// Lightweight line-count probe over current measured widths for balanced binary search.
    private int countGreedyLines(float maxInline) {
        int count = 0;
        int p = 0;
        boolean paragraphStart = true;
        while (p < text.length()) {
            float avail = Math.max(0f, maxInline - lineIndent(paragraphStart));
            int limit = (int) Math.min(text.length(), p + (long) CHUNK * constraints.maxLineChunks());
            while (limit < text.length() && ((flags[limit] & STOP) == 0 || (flags[limit] & JOIN) != 0)) limit++;
            int end = fit(p, limit, avail);
            if (end <= p) end = next(p);
            count++;
            p = end;
            paragraphStart = false;
            if (p < text.length() && (flags[p] & HARD) != 0) {
                p = next(p);
                paragraphStart = true;
                if (p == text.length()) count++;
            }
            if (count > 6) return count;
        }
        return count;
    }

    /// Binary-searches the tightest line measure that preserves the greedy line count (up to 6 lines).
    private void wrapBalanced() {
        float maxInline = constraints.maxInlineExtent();
        wrapGreedy(maxInline);
        int targetLines = rows.size();
        if (targetLines <= 1 || targetLines > 6 || !Float.isFinite(maxInline)) {
            return;
        }
        float totalWidth = 0f;
        for (var row : rows) totalWidth += row.width() + row.indent();
        // Re-measure full items cleanly before probing candidate widths.
        for (var item : items) measure(item, item.start, item.end);
        float low = totalWidth / targetLines;
        float high = maxInline;
        for (int iter = 0; iter < 12; iter++) {
            float mid = (low + high) * 0.5f;
            if (countGreedyLines(mid) <= targetLines) {
                high = mid;
            } else {
                low = mid;
            }
        }
        rows.clear();
        inlineExtent = 0f;
        blockExtent = 0f;
        truncated = false;
        marker = null;
        wrapGreedy(high);
    }

    /// Bounded Knuth-Plass-style DP wrapping minimizing raggedness and discouraging orphan final words.
    private void wrapPretty() {
        float maxInline = constraints.maxInlineExtent();
        if (text.isEmpty() || !Float.isFinite(maxInline)) {
            wrapGreedy(maxInline);
            return;
        }
        final int windowLimit = 128;
        int paraStart = 0;
        while (paraStart < text.length()) {
            int paraEnd = paraStart;
            while (paraEnd < text.length() && (flags[paraEnd] & HARD) == 0) {
                paraEnd = next(paraEnd);
            }
            boolean isFirstParagraphLine = true;
            int chunkStart = paraStart;
            while (chunkStart < paraEnd) {
                var breaks = new ArrayList<Integer>();
                breaks.add(chunkStart);
                for (int p = next(chunkStart); p < paraEnd; p = next(p)) {
                    if ((flags[p] & (SOFT | JOIN)) == SOFT) {
                        breaks.add(p);
                        if (breaks.size() >= windowLimit) break;
                    }
                }
                int chunkEnd = breaks.size() >= windowLimit ? breaks.getLast() : paraEnd;
                if (breaks.getLast() != chunkEnd) breaks.add(chunkEnd);
                boolean finalWindow = chunkEnd == paraEnd;

                int[] chosen = solvePrettyWindow(breaks, maxInline, isFirstParagraphLine, finalWindow);
                if (chosen == null) {
                    // Fallback to greedy for pathological segments with oversized unbreakable tokens.
                    float indent = lineIndent(isFirstParagraphLine);
                    float avail = Math.max(0f, maxInline - indent);
                    int p = chunkStart;
                    while (p < chunkEnd) {
                        int end = fit(p, chunkEnd, avail);
                        if (end <= p) end = next(p);
                        if (!emitPrettyRow(p, end, indent, avail)) return;
                        p = end;
                        isFirstParagraphLine = false;
                        indent = lineIndent(false);
                        avail = Math.max(0f, maxInline - indent);
                    }
                } else {
                    for (int k = 0; k + 1 < chosen.length; k++) {
                        float indent = lineIndent(isFirstParagraphLine);
                        float avail = Math.max(0f, maxInline - indent);
                        if (!emitPrettyRow(chosen[k], chosen[k + 1], indent, avail)) return;
                        isFirstParagraphLine = false;
                    }
                }
                chunkStart = chunkEnd;
            }
            if (paraStart == paraEnd) {
                float indent = lineIndent(true);
                if (!emitPrettyRow(paraStart, paraEnd, indent, Math.max(0f, maxInline - indent))) return;
            }
            paraStart = paraEnd;
            if (paraStart < text.length() && (flags[paraStart] & HARD) != 0) {
                paraStart = next(paraStart);
                if (paraStart == text.length()) {
                    float indent = lineIndent(true);
                    addRow(paraStart, paraStart, indent, Math.max(0f, maxInline - indent));
                }
            }
        }
    }

    /// Emits a single pretty-wrapped line, respecting {@code maxLines} and {@code ELLIPSIS}.
    private boolean emitPrettyRow(int start, int end, float indent, float avail) {
        if (start < end) {
            int first = indexAt(start), last = indexAt(end - 1);
            if (start != items.get(first).start || first == last && end != items.get(last).end) {
                measure(items.get(first), start, Math.min(end, items.get(first).end));
            }
            if (last != first && end != items.get(last).end) {
                measure(items.get(last), items.get(last).start, end);
            }
        }
        if (rows.size() + 1 == constraints.maxLines() && end < text.length()) {
            truncated = true;
            if (constraints.overflow() == TextOverflow.ELLIPSIS) end = ellipsize(start, end, avail);
            addRow(start, end, indent, avail);
            return false;
        }
        addRow(start, end, indent, avail);
        return true;
    }

    /// Measures exact trimmed inline width for {@code [start, end)} excluding trailing hanging spaces.
    private float measureLineWidth(int start, int end) {
        int measuredEnd = end;
        while (measuredEnd > start) {
            int prev = previous(measuredEnd);
            if (!isHangingSpace(text.codePointAt(prev))) break;
            measuredEnd = prev;
        }
        var format = constraints.paragraphFormat();
        boolean fastDefault = !anyInlinePadding
                && format.spacingTrim() == TextSpacingTrim.NONE
                && format.tabStops() == null;
        float w = 0f;
        for (int p = start; p < measuredEnd; p = next(p)) {
            w += fastDefault ? widths[p] : effectiveAdvance(p, start, measuredEnd, w);
        }
        if (measuredEnd > start && (flags[measuredEnd] & (HYPHEN | JOIN)) == HYPHEN) {
            w += hyphen(measuredEnd).width();
        }
        return w;
    }

    /// Returns true if the trimmed content of {@code [start, end)} consists of a single short token.
    private boolean isSingleWord(int start, int end) {
        int measuredEnd = end;
        while (measuredEnd > start) {
            int prev = previous(measuredEnd);
            if (!isHangingSpace(text.codePointAt(prev))) break;
            measuredEnd = prev;
        }
        int trimmedStart = start;
        while (trimmedStart < measuredEnd && isHangingSpace(text.codePointAt(trimmedStart))) {
            trimmedStart = next(trimmedStart);
        }
        int count = 0;
        for (int p = trimmedStart; p < measuredEnd; p = next(p)) {
            if (isHangingSpace(text.codePointAt(p))) return false;
            count++;
        }
        return count > 0;
    }

    /// Solves optimal break indices inside one bounded window using O(B * K) DP.
    private int @Nullable [] solvePrettyWindow(
            List<Integer> breaks,
            float maxInline,
            boolean firstLineIsParagraphStart,
            boolean finalWindow
    ) {
        int m = breaks.size() - 1;
        if (m <= 0) return null;
        double[] dp = new double[m + 1];
        int[] prev = new int[m + 1];
        Arrays.fill(dp, Double.POSITIVE_INFINITY);
        Arrays.fill(prev, -1);
        dp[0] = 0.0;

        float firstAvail = Math.max(0f, maxInline - lineIndent(firstLineIsParagraphStart));
        float contAvail = Math.max(0f, maxInline - lineIndent(false));
        double orphanPenalty = (double) contAvail * contAvail * 4.0;
        double hyphenPenalty = (double) contAvail * contAvail * 0.0225;

        for (int i = 0; i < m; i++) {
            if (!Double.isFinite(dp[i])) continue;
            int s = breaks.get(i);
            float avail = i == 0 ? firstAvail : contAvail;
            for (int j = i + 1; j <= m; j++) {
                int e = breaks.get(j);
                float w = measureLineWidth(s, e);
                boolean hangOk = false;
                if (w > avail && constraints.paragraphFormat().hangingPunctuation() && e > s) {
                    int last = previous(e);
                    while (last > s && isHangingSpace(text.codePointAt(last))) last = previous(last);
                    if (CjkTypography.isHangingEnd(text.codePointAt(last))) {
                        hangOk = w - widths[last] <= avail;
                    }
                }
                if (w > avail && !hangOk) {
                    break;
                }
                double cost;
                if (finalWindow && j == m) {
                    cost = (w < avail * 0.25f && isSingleWord(s, e) && i > 0) ? orphanPenalty : 0.0;
                } else {
                    double slack = Math.max(0.0, avail - w);
                    cost = slack * slack;
                }
                if (e > s && (flags[e] & (HYPHEN | JOIN)) == HYPHEN) {
                    cost += hyphenPenalty;
                }
                double candidate = dp[i] + cost;
                if (candidate < dp[j]) {
                    dp[j] = candidate;
                    prev[j] = i;
                }
            }
        }
        if (!Double.isFinite(dp[m])) {
            return null;
        }
        int count = 0;
        for (int cur = m; cur > 0; cur = prev[cur]) count++;
        int[] result = new int[count + 1];
        int idx = count;
        for (int cur = m; cur >= 0; cur = prev[cur]) {
            result[idx--] = breaks.get(cur);
            if (cur == 0) break;
        }
        return result;
    }

    /// Shapes the marker independently so mixed-direction content cannot reorder it.
    ShapingBuffer shapeMarker(Marker suffix, boolean rtl) {
        var item = suffix.item();
        return shaper.shape(suffix.text(), 0, suffix.text().length(), Objects.requireNonNull(item.style()),
                Objects.requireNonNull(item.font()), DEFAULT, rtl, constraints.writingMode());
    }

    /// Reserves measured marker width and reshapes the last retained run after a cut.
    private int ellipsize(int start, int end, float avail) {
        var last = items.get(indexAt(Math.max(start, end - 1)));
        @Nullable var style = last.style() == null ? source.defaultStyle : last.style();
        if (style == null) return end;
        var face = style.fonts().resolve(0x2026);
        boolean available = face.face().glyphId(0x2026) != 0;
        String suffix = available ? "…" : "...";
        if (!available) face = style.fonts().resolve('.');
        var item = new Item(end, end, style, style.resolve(face), DEFAULT, null);
        var shaped = shapeMarker(new Marker(suffix, item, 0), bidi.baseDirectionAt(start) == TextDirection.RTL);
        float reserved = 0;
        for (int i = 0; i < shaped.size; i++) reserved += shaped.advances[i];
        marker = new Marker(suffix, item, reserved);
        float availableWidth = avail - reserved;
        while (end > start) {
            float width = 0;
            int cut = start;
            while (cut < end && width + widths[cut] <= availableWidth) {
                width += widths[cut];
                cut = next(cut);
            }
            while (cut > start && ((flags[cut] & JOIN) != 0
                    || isHangingSpace(text.codePointAt(previous(cut))))) cut = previous(cut);
            if (cut == end || cut == start) return cut;
            end = cut;
            var tail = items.get(indexAt(end - 1));
            if (tail.end() == end) return end;
            measure(tail, Math.max(start, tail.start()), end);
        }
        return end;
    }

    /// Resolves the same cross-axis displacement for line measurement and placement.
    float baselineShift(Item item) {
        var font = Objects.requireNonNull(item.font);
        return constraints.baseline().shift(font.face(), item.script, constraints.writingMode().isVertical(),
                Objects.requireNonNull(item.style).fontSize() / font.face().unitsPerEm());
    }

    /// Combines alphabetic metrics or central column metrics with object baselines.
    private void addRow(int start, int end, float indent, float avail) {
        addRowInternal(start, end, indent, 0f, Float.NaN, Float.NaN, avail);
    }

    /// Emits a line positioned within an exclusion-narrowed inline band.
    private Row addExcludedRow(int start, int end, float indent, float inlineOffset, float blockOffset, float avail) {
        return addRowInternal(start, end, indent, inlineOffset, blockOffset, avail, avail);
    }

    /// Shared row construction supporting both uniform-measure and exclusion-shifted lines.
    private Row addRowInternal(int start, int end, float indent, float inlineOffset, float blockOffset,
                               float storedAvail, float avail) {
        int measuredEnd = end;
        while (measuredEnd > start) {
            int prev = previous(measuredEnd);
            if (!isHangingSpace(text.codePointAt(prev))) break;
            measuredEnd = prev;
        }
        var format = constraints.paragraphFormat();
        boolean fastDefault = !anyInlinePadding
                && format.spacingTrim() == TextSpacingTrim.NONE
                && format.tabStops() == null
                && !format.hangingPunctuation();
        float before = 0, after = 0, width = 0;
        for (int p = start; p < measuredEnd; p = next(p)) {
            width += fastDefault ? widths[p] : effectiveAdvance(p, start, measuredEnd, width);
        }
        if (format.hangingPunctuation() && width > avail && measuredEnd > start) {
            int last = previous(measuredEnd);
            if (CjkTypography.isHangingEnd(text.codePointAt(last))) {
                width = Math.min(width, avail);
            }
        }
        int index = indexAt(start);
        if (index == items.size()) index--;
        do {
            @Nullable Item item = index < 0 ? null : items.get(index);
            if (item != null && item.group != null) {
                before = Math.max(before, item.group.before);
                after = Math.max(after, item.group.after);
            } else if (item != null && item.embed != null) {
                before = Math.max(before, item.embed.baselineOffset());
                after = Math.max(after, item.embed.blockSize() - item.embed.baselineOffset());
            } else {
                @Nullable TextStyle style = item == null ? source.defaultStyle : item.style;
                if (style != null) {
                    var font = item == null ? style.resolve(style.fonts().entries().getFirst()) : Objects.requireNonNull(item.font);
                    var metrics = font.face().metrics();
                    float height = style.fontSize() * style.lineHeightMultiplier();
                    if (source.spans.size() > 1) {
                        height = Math.max(height, (metrics.ascent() - metrics.descent())
                                * style.fontSize() / metrics.unitsPerEm());
                    }
                    float mid = constraints.writingMode().isVertical() ? 0
                            : (metrics.ascent() + metrics.descent()) * (style.fontSize() / metrics.unitsPerEm()) / 2;
                    if (item != null) mid -= baselineShift(item);
                    before = Math.max(before, Math.max(0f, height / 2 + mid));
                    after = Math.max(after, Math.max(0f, height / 2 - mid));
                }
            }
            index++;
        } while (index < items.size() && items.get(index).start < end);
        if (constraints.writingMode().isVertical()) before = after = Math.max(before, after);
        @Nullable var suffix = marker;
        if (suffix == null && end > start && !truncated && (flags[end] & (HYPHEN | JOIN)) == HYPHEN
                && width + hyphen(end).width() <= avail) suffix = hyphen(end);
        if (suffix != null) width += suffix.width();
        var row = new Row(start, end, width, before, after, suffix, indent, inlineOffset, blockOffset, storedAvail);
        rows.add(row);
        if (Float.isNaN(blockOffset)) {
            inlineExtent = Math.max(inlineExtent, width + indent);
            blockExtent += before + after;
        } else {
            inlineExtent = Math.max(inlineExtent, inlineOffset + width);
            blockExtent = Math.max(blockExtent, blockOffset + before + after);
        }
        return row;
    }

    /// Pattern offsets are advisory and never override a grapheme boundary.
    private void automatic() {
        @Nullable var provider = constraints.hyphenator() != null
                ? constraints.hyphenator()
                : TextDictionaries.resolveHyphenator(constraints.locale());
        if (provider == null) return;
        for (int p = 0; p < text.length();) {
            if (!Character.isLetter(text.codePointAt(p)) || items.get(indexAt(p)).group != null) { p = next(p); continue; }
            int start = p;
            do p = next(p); while (p < text.length() && Character.isLetter(text.codePointAt(p)) && items.get(indexAt(p)).group == null);
            if (p - start < 2) continue;
            for (int point : provider.hyphenationPoints(text.substring(start, p), constraints.locale())) {
                if (point > 0 && point < p - start && (flags[start + point] & (STOP | JOIN)) == STOP)
                    flags[start + point] |= SOFT | HYPHEN;
            }
        }
    }

    /// Shapes the same suffix for line fitting and final placement.
    private Marker hyphen(int p) {
        if (hyphens == null) hyphens = new java.util.HashMap<>();
        var existing = hyphens.get(p);
        if (existing != null) return existing;
        var style = Objects.requireNonNull(items.get(indexAt(p - 1)).style());
        var font = style.fonts().resolve(0x2010);
        String value = "\u2010";
        if (font.face().glyphId(0x2010) == 0) {
            value = "-";
            font = style.fonts().resolve('-');
        }
        var item = new Item(p, p, style, style.resolve(font), DEFAULT, null);
        var b = shapeMarker(new Marker(value, item, 0), false);
        float width = 0;
        for (int i = 0; i < b.size; i++) width += b.advances[i];
        var result = new Marker(value, item, width);
        hyphens.put(p, result);
        return result;
    }


    private TextLayoutResult nested(String value, TextStyle style, WritingMode mode) {
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, mode, constraints.baseDirection(),
                TextAlign.START, constraints.revision(), constraints.maxLineChunks()).withHyphens(Hyphens.NONE)
                .withBaseline(constraints.baseline());
        return new LinePlacer(new ParagraphLayout(TextParagraph.of(value, style), limits, shaper,
                ComplexLineBreakProvider.NONE)).place();
    }

    private Group group(String value, TextStyle style, @Nullable RubyAnnotation ruby) {
        var mode = constraints.writingMode();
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
        var base = nested(value, builder.build(), combine ? WritingMode.HORIZONTAL_TB : mode);
        float advance = combine ? em : vertical ? base.extent().height() : base.extent().width();
        float before = combine ? em / 2 : base.firstBaseline();
        float after = combine ? em / 2 : (vertical ? base.extent().width() : base.extent().height()) - before;
        if (ruby == null) return new Group(base, null, combine, advance, before, after, 0);
        var reading = nested(ruby.text(), style.resized(em * ruby.scale()).decoration(TextDecoration.NONE).build(), mode);
        boolean leading = (ruby.position() == RubyPosition.OVER) != (mode == WritingMode.VERTICAL_RL);
        float block = vertical ? reading.extent().width() : reading.extent().height();
        advance = Math.max(advance, vertical ? reading.extent().height() : reading.extent().width());
        return new Group(base, reading, combine, advance, before + (leading ? block : 0),
                after + (leading ? 0 : block), leading ? -before - block : after);
    }

    /// Letters and selectors belonging to a Mongolian word.
    private static boolean mongolianLetter(char c) {
        return c >= 0x1820 && c <= 0x18aa || c >= 0x180b && c <= 0x180d || c == 0x180f;
    }

}
