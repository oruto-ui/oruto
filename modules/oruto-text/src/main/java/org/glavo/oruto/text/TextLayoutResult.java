package org.glavo.oruto.text;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.GlyphRun;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.text.ParagraphLayout.*;

/// Immutable visual layout. All text offsets count UTF-16 code units.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TextLayoutResult {
    /// Caller-supplied snapshot version.
    private final long revision;
    /// Paragraph writing axes.
    private final WritingMode writingMode;
    /// Resolved direction of the first paragraph.
    private final TextDirection resolvedBaseDirection;
    /// Physical box including alignment space.
    private final Size extent;
    /// Rows or columns in reading order.
    private final @Unmodifiable List<TextLine> lines;
    /// Visual glyphs with source ranges and styles.
    private final @Unmodifiable List<PositionedGlyphRun> positionedGlyphRuns;
    /// Render-ready runs in paragraph coordinates.
    private final @Unmodifiable List<GlyphRun> glyphRuns;
    /// Visual placements of inline objects.
    private final @Unmodifiable List<PlacedInlineEmbed> inlineEmbeds;
    /// Whether the source continues beyond the visible text.
    private final boolean truncated;
    /// Physical line decoration segments.
    private final @Unmodifiable List<DecorationSegment> decorations;

    /// Whether the source continues beyond the visible text.
    public boolean truncated() { return truncated; }

    /// Physical line decorations in visual order.
    public @Unmodifiable List<DecorationSegment> decorations() { return decorations; }

    /// Grapheme stops and direction flags.
    private final byte @Unmodifiable [] flags;
    /// Physical inline edges indexed by grapheme start.
    private final float @Unmodifiable [] leading, trailing;

    /// Takes ownership of geometry after placement.
    TextLayoutResult(long revision, WritingMode mode, TextDirection direction, Size extent,
                     List<TextLine> lines, List<PositionedGlyphRun> runs, List<PlacedInlineEmbed> embeds,
                     byte[] flags, float[] leading, float[] trailing, boolean truncated,
                     List<DecorationSegment> decorations) {
        this.truncated = truncated;
        this.decorations = List.copyOf(decorations);
        this.revision = revision;
        writingMode = mode;
        resolvedBaseDirection = direction;
        this.extent = extent;
        this.lines = List.copyOf(lines);
        positionedGlyphRuns = List.copyOf(runs);
        glyphRuns = runs.stream().map(PositionedGlyphRun::glyphRun).toList();
        inlineEmbeds = List.copyOf(embeds);
        this.flags = flags;
        this.leading = leading;
        this.trailing = trailing;
    }

    /// Caller-supplied snapshot version.
    public long revision() {
        return revision;
    }

    /// Paragraph writing axes.
    public WritingMode writingMode() {
        return writingMode;
    }

    /// Resolved direction of the first paragraph.
    public TextDirection resolvedBaseDirection() {
        return resolvedBaseDirection;
    }

    /// Physical box including alignment space.
    public Size extent() {
        return extent;
    }

    /// Rows or columns in reading order.
    public @Unmodifiable List<TextLine> lines() {
        return lines;
    }

    /// Visual glyphs with source ranges and styles.
    public @Unmodifiable List<PositionedGlyphRun> positionedGlyphRuns() {
        return positionedGlyphRuns;
    }

    /// Render-ready runs in paragraph coordinates.
    public @Unmodifiable List<GlyphRun> glyphRuns() {
        return glyphRuns;
    }

    /// Visual placements of inline objects.
    public @Unmodifiable List<PlacedInlineEmbed> inlineEmbeds() {
        return inlineEmbeds;
    }

    /// Physical y for rows or x for columns.
    public float firstBaseline() {
        return lines.getFirst().baseline();
    }

    /// Physical baseline of the last line in reading order.
    public float lastBaseline() {
        return lines.getLast().baseline();
    }

    /// Following grapheme or atomic object boundary, clamped at the end.
    public int nextGraphemeOffset(int offset) {
        Objects.checkIndex(offset, flags.length);
        if (offset < flags.length - 1) {
            do offset++; while ((flags[offset] & STOP) == 0);
        }
        return offset;
    }

    /// Preceding grapheme or atomic object boundary, clamped at zero.
    public int previousGraphemeOffset(int offset) {
        Objects.checkIndex(offset, flags.length);
        if (offset > 0) {
            do offset--; while ((flags[offset] & STOP) == 0);
        }
        return offset;
    }

    /// Logical line search with soft-wrap affinity.
    private int lineAt(int p, boolean upstream) {
        int lo = 0, hi = lines.size();
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).startUtf16() <= p) lo = mid;
            else hi = mid;
        }
        return upstream && lo > 0 && lines.get(lo - 1).endUtf16() == p ? lo - 1 : lo;
    }

    /// Transposes an inline coordinate and a block coordinate.
    private Point point(float inline, float block) {
        return writingMode.isVertical() ? new Point(block, inline) : new Point(inline, block);
    }

    /// A visual edge may belong to several logical stops, including invisible controls.
    /// The stops share the block extent in logical order.
    @NotNullByDefault
    private record Band(float start, float end) {}

    /// Tests both affinities without counting a regular insertion point twice.
    private boolean touches(TextLine line, int p, float edge) {
        return p < line.endUtf16() && leading[p] == edge
                || p > line.startUtf16() && trailing[previousGraphemeOffset(p)] == edge;
    }

    /// Divides only coincident edges. Ordinary caret queries require no scan.
    private Band band(TextLine line, int offset, float edge, float start, float end) {
        if ((flags[line.startUtf16()] & AMBIGUOUS) == 0) return new Band(start, end);
        int count = 0, rank = 0;
        for (int p = line.startUtf16();; p = nextGraphemeOffset(p)) {
            if (touches(line, p, edge)) {
                if (p < offset) rank++;
                count++;
            }
            if (p == line.endUtf16()) break;
        }
        float step = (end - start) / count;
        return new Band(start + rank * step, start + (rank + 1) * step);
    }

    /// Exposes both visual locations at a bidi transition, with affinity choosing the primary.
    public CaretMetrics caretFor(TextPosition position) {
        int p = Objects.checkIndex(position.utf16Offset(), flags.length);
        if (truncated) p = Math.min(p, lines.getLast().endUtf16());
        boolean up = position.affinity() == CaretAffinity.UPSTREAM;
        if ((flags[p] & STOP) == 0) p = up ? previousGraphemeOffset(p) : nextGraphemeOffset(p);
        int index = lineAt(p, up);
        TextLine line = lines.get(index);
        Rect box = line.bounds();
        boolean vertical = writingMode.isVertical();
        float start = vertical ? box.x() : box.y();
        float end = vertical ? box.maxX() : box.maxY();
        if (line.startUtf16() == line.endUtf16()) {
            float pen = vertical ? box.y() : box.x();
            return new CaretMetrics(point(pen, start), point(pen, end), index, resolvedBaseDirection, null, null);
        }
        boolean before = p > line.startUtf16(), after = p < line.endUtf16();
        int previous = previousGraphemeOffset(p);
        boolean useBefore = !after || up && before;
        int anchor = useBefore ? previous : p;
        boolean rtl = (flags[anchor] & RTL) != 0;
        float primary = useBefore ? trailing[anchor] : leading[anchor];
        boolean split = before && after && trailing[previous] != leading[p];
        float secondary = useBefore ? leading[p] : trailing[previous];
        var main = band(line, p, primary, start, end);
        var other = split ? band(line, p, secondary, start, end) : main;
        return new CaretMetrics(point(primary, main.start), point(primary, main.end), index,
                rtl ? TextDirection.RTL : TextDirection.LTR, split ? point(secondary, other.start) : null,
                split ? point(secondary, other.end) : null);
    }

    /// Finds the nearest inline edge. The block coordinate disambiguates coincident stops.
    public TextPosition hitTest(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) throw new IllegalArgumentException("Nonfinite point");
        boolean vertical = writingMode.isVertical();
        float inline = vertical ? y : x, block = vertical ? x : y;
        int lo = 0, hi = lines.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            Rect box = lines.get(mid).bounds();
            boolean later = writingMode == WritingMode.VERTICAL_RL ? block < box.x()
                    : block >= (vertical ? box.maxX() : box.maxY());
            if (later) lo = mid + 1;
            else hi = mid;
        }
        TextLine line = lines.get(lo);
        int first = line.startUtf16(), limit = line.endUtf16();
        if (first == limit) return new TextPosition(first, CaretAffinity.DOWNSTREAM);
        int best = first, ties = 0;
        float nearest = leading[first], distance = Float.POSITIVE_INFINITY;
        for (int p = first; p < limit; p = nextGraphemeOffset(p)) {
            for (int edge = 0; edge < 2; edge++) {
                float value = edge == 0 ? leading[p] : trailing[p];
                float d = Math.abs(value - inline);
                int offset = edge == 0 ? p : nextGraphemeOffset(p);
                if (d < distance) {
                    nearest = value;
                    best = offset;
                    distance = d;
                    ties = 1;
                } else if (value == nearest && offset != best) {
                    best = offset;
                    ties++;
                }
            }
        }
        if (ties > 1) {
            var box = line.bounds();
            float start = vertical ? box.x() : box.y();
            float size = vertical ? box.width() : box.height();
            int rank = Math.clamp((int) ((block - start) / size * ties), 0, ties - 1);
            for (int p = first; p < best; p = nextGraphemeOffset(p)) {
                if (touches(line, p, nearest) && rank-- == 0) {
                    best = p;
                    break;
                }
            }
        }
        boolean after = best < limit && leading[best] == nearest;
        return new TextPosition(best, after ? CaretAffinity.DOWNSTREAM : CaretAffinity.UPSTREAM);
    }

    /// Returns disjoint visual rectangles. Partial graphemes are selected as whole clusters.
    public @Unmodifiable List<Rect> selectionRects(int startUtf16, int endUtf16) {
        Objects.checkFromToIndex(startUtf16, endUtf16, flags.length - 1);
        if (startUtf16 == endUtf16) return List.of();
        if ((flags[startUtf16] & STOP) == 0) startUtf16 = previousGraphemeOffset(startUtf16);
        boolean vertical = writingMode.isVertical();
        var result = new ArrayList<Rect>();
        var spans = new ArrayList<Rect>();
        for (int i = lineAt(startUtf16, false); i < lines.size(); i++) {
            var line = lines.get(i);
            if (line.startUtf16() >= endUtf16) break;
            var box = line.bounds();
            spans.clear();
            int p = Math.max(startUtf16, line.startUtf16());
            int limit = Math.min(endUtf16, line.endUtf16());
            while (p < limit) {
                float first = leading[p], last = trailing[p];
                p = nextGraphemeOffset(p);
                while (p < limit && leading[p] == last) {
                    last = trailing[p];
                    p = nextGraphemeOffset(p);
                }
                if (first != last) {
                    float pos = Math.min(first, last), size = Math.abs(last - first);
                    spans.add(vertical ? new Rect(box.x(), pos, box.width(), size)
                            : new Rect(pos, box.y(), size, box.height()));
                }
            }
            spans.sort(Comparator.comparingDouble(vertical ? Rect::y : Rect::x));
            int base = result.size();
            for (var span : spans) {
                if (result.size() > base && (vertical ? result.getLast().maxY() >= span.y()
                        : result.getLast().maxX() >= span.x())) {
                    result.add(result.removeLast().union(span));
                } else result.add(span);
            }
        }
        return List.copyOf(result);
    }
}
