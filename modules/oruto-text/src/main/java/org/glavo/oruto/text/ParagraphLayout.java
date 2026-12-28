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
    record Row(int start, int end, float width, float before, float after, @Nullable Marker suffix) {}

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
        return buffer;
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

    /// Last fitting legal stop, allowing trailing whitespace to hang past the inline limit.
    private int fit(int start, int limit) {
        int p = start, legal = start;
        float pen = 0;
        while (p < limit && (flags[p] & HARD) == 0) {
            float w = widths[p];
            int unitEnd = next(p);
            while (unitEnd < limit && (flags[unitEnd] & JOIN) != 0) {
                w += widths[unitEnd];
                unitEnd = next(unitEnd);
            }
            if (pen + w > constraints.maxInlineExtent() && (flags[p] & JOIN) == 0) {
                if (isHangingSpace(text.codePointAt(p))) {
                    // Consume consecutive hanging spaces so they stay on this line without triggering a spurious wrap.
                    while (p < limit && (flags[p] & HARD) == 0 && isHangingSpace(text.codePointAt(p))) {
                        p = next(p);
                    }
                    if (p == limit || (flags[p] & (SOFT | HARD)) != 0) return p;
                    return legal > start ? legal : p;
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
                    && ((flags[p] & HYPHEN) == 0 || pen + hyphen(p).width() <= constraints.maxInlineExtent())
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

    /// Re-shapes clipped runs, then rechecks fit because losing ligatures can increase width.
    private void wrap() {
        int p = 0;
        int reshapedEnd = 0;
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
            int limit = (int) Math.min(text.length(), p + (long) CHUNK * constraints.maxLineChunks());
            while (limit < text.length() && ((flags[limit] & STOP) == 0 || (flags[limit] & JOIN) != 0)) limit++;
            int end = fit(p, limit);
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
                int shorter = fit(p, end);
                if (shorter == end) break;
                end = shorter;
            }
            if (rows.size() + 1 == constraints.maxLines()) {
                boolean oversized = p < end && widths[p] > constraints.maxInlineExtent();
                if (end < text.length() || oversized) {
                    truncated = true;
                    if (constraints.overflow() == TextOverflow.ELLIPSIS) end = ellipsize(p, end);
                    addRow(p, end);
                    return;
                }
            }
            addRow(p, end);
            p = end;
            if (p < text.length() && (flags[p] & HARD) != 0) {
                p = next(p);
                if (p == text.length()) addRow(p, p);
            }
        }
        if (text.isEmpty()) addRow(0, 0);
    }

    /// Shapes the marker independently so mixed-direction content cannot reorder it.
    ShapingBuffer shapeMarker(Marker suffix, boolean rtl) {
        var item = suffix.item();
        return shaper.shape(suffix.text(), 0, suffix.text().length(), Objects.requireNonNull(item.style()),
                Objects.requireNonNull(item.font()), DEFAULT, rtl, constraints.writingMode());
    }

    /// Reserves measured marker width and reshapes the last retained run after a cut.
    private int ellipsize(int start, int end) {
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
        float availableWidth = constraints.maxInlineExtent() - reserved;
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
    private void addRow(int start, int end) {
        int measuredEnd = end;
        while (measuredEnd > start) {
            int prev = previous(measuredEnd);
            if (!isHangingSpace(text.codePointAt(prev))) break;
            measuredEnd = prev;
        }
        float before = 0, after = 0, width = 0;
        for (int p = start; p < measuredEnd; p = next(p)) width += widths[p];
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
                && width + hyphen(end).width() <= constraints.maxInlineExtent()) suffix = hyphen(end);
        if (suffix != null) width += suffix.width();
        rows.add(new Row(start, end, width, before, after, suffix));
        inlineExtent = Math.max(inlineExtent, width);
        blockExtent += before + after;
    }

    /// Pattern offsets are advisory and never override a grapheme boundary.
    private void automatic() {
        var provider = constraints.hyphenator() == null ? LiangHyphenator.ENGLISH : constraints.hyphenator();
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
