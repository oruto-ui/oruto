package org.glavo.oruto.text;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.text.ParagraphLayout.Item;
import org.glavo.oruto.text.ParagraphLayout.Row;
import org.glavo.oruto.text.unicode.BidiRun;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Lowers logical lines to render-ready glyph arrays and physical caret stops.
@NotNullByDefault
final class LinePlacer {
    /// Finalized line breaks and reusable shaping workspace.
    private final ParagraphLayout layout;
    /// Inline direction of the first paragraph.
    private final TextDirection direction;
    /// Physical axis selection.
    private final WritingMode mode;
    /// Whether to exchange the inline and block axes.
    private final boolean vertical;
    /// Immutable output records in reading order.
    private final List<TextLine> lines = new ArrayList<>();
    /// Render spans in visual order within each line.
    private final List<PositionedGlyphRun> runs = new ArrayList<>();
    /// Decorations emitted per visual span.
    private final List<DecorationSegment> decorations = new ArrayList<>();
    /// Atomic objects in visual order.
    private final List<PlacedInlineEmbed> embeds = new ArrayList<>();
    /// Physical inline edges of each logical grapheme.
    private final float[] leading, trailing;
    /// Current inline pen and physical baseline.
    private float pen, baseline;
    /// Logical origin and UTF-16 boundaries of the row currently being placed.
    private float rowContentOrigin;
    private int currentRowStart, currentRowEnd;
    /// Allocated only for horizontal skip-ink runs.
    private @Nullable UnderlineInk ink;
    /// Additional advance at eligible logical cluster boundaries.
    private final float @Nullable [] gaps;

    /// Allocates insertion geometry once for this result.
    LinePlacer(ParagraphLayout layout) {
        this.layout = layout;
        gaps = layout.constraints.alignment() == TextAlign.JUSTIFY ? new float[layout.flags.length] : null;
        direction = layout.bidi.resolvedBaseDirection();
        mode = layout.constraints.writingMode();
        vertical = mode.isVertical();
        leading = new float[layout.flags.length];
        trailing = new float[layout.flags.length];
    }

    /// Places columns after total block extent is known so right-to-left columns stay positive.
    TextLayoutResult place() {
        float measure = layout.constraints.maxInlineExtent();
        if (!Float.isFinite(measure)) measure = layout.inlineExtent;
        float block = 0;
        for (Row row : layout.rows) {
            float height = row.before() + row.after();
            float rowBlock = Float.isNaN(row.blockOffset()) ? block : row.blockOffset();
            float start = mode == WritingMode.VERTICAL_RL ? layout.blockExtent - rowBlock - height : rowBlock;
            baseline = start + row.before();
            boolean excluded = !Float.isNaN(row.blockOffset());
            TextDirection base = row.start() < layout.text.length()
                    ? layout.bidi.baseDirectionAt(row.start()) : direction;
            float expansion;
            if (excluded) {
                float bandWidth = Float.isFinite(row.availableWidth()) ? row.availableWidth() : row.width();
                float free = Math.max(0, bandWidth - row.width());
                expansion = justify(row, free);
                free -= expansion;
                pen = switch (layout.constraints.alignment()) {
                    case START, JUSTIFY -> base == TextDirection.RTL ? row.inlineOffset() + free : row.inlineOffset();
                    case END -> base == TextDirection.RTL ? row.inlineOffset() : row.inlineOffset() + free;
                    case CENTER -> row.inlineOffset() + free / 2;
                    case LEFT -> row.inlineOffset();
                    case RIGHT -> row.inlineOffset() + free;
                };
            } else {
                float free = Math.max(0, measure - row.width() - row.indent());
                expansion = justify(row, free);
                free -= expansion;
                pen = switch (layout.constraints.alignment()) {
                    case START, JUSTIFY -> base == TextDirection.RTL ? free : row.indent();
                    case END -> base == TextDirection.RTL ? 0 : row.indent() + free;
                    case CENTER -> row.indent() + free / 2;
                    case LEFT -> row.indent();
                    case RIGHT -> Math.max(0, measure - row.width() - expansion);
                };
            }
            rowContentOrigin = pen;
            currentRowStart = row.start();
            currentRowEnd = row.end();
            Rect box = vertical ? new Rect(start, pen, height, row.width() + expansion)
                    : new Rect(pen, start, row.width() + expansion, height);
            lines.add(new TextLine(row.start(), row.end(), box, baseline));
            if (base == TextDirection.RTL) {
                int measuredEnd = row.end();
                float hanging = 0;
                while (measuredEnd > row.start()) {
                    int prev = layout.previous(measuredEnd);
                    if (!ParagraphLayout.isHangingSpace(layout.text.codePointAt(prev))) break;
                    hanging += layout.widths[prev];
                    measuredEnd = prev;
                }
                pen -= hanging;
            }
            @Nullable var marker = row.suffix();
            if (marker != null && base == TextDirection.RTL) placeMarker(marker, true);
            var visual = layout.bidi.visualRuns(row.start(), row.end());
            if (visual.size() > 1) layout.flags[row.start()] |= ParagraphLayout.AMBIGUOUS;
            for (var run : visual) placeRun(run);
            if (marker != null && base == TextDirection.LTR) placeMarker(marker, false);
            block += height;
        }
        float inline = Math.max(measure, layout.inlineExtent);
        Size size = vertical ? new Size(block, inline) : new Size(inline, block);
        return new TextLayoutResult(layout.constraints.revision(), mode, direction, size,
                lines, runs, embeds, layout.flags, leading, trailing, layout.truncated, decorations);
    }

    /// Synthetic marker glyphs map to the last visible insertion point.
    private void placeMarker(ParagraphLayout.Marker marker, boolean rtl) {
        var buffer = layout.shapeMarker(marker, rtl);
        for (int i = 0; i < buffer.size; i++) {
            buffer.clusters[i] = buffer.clusterEnds[i] = lines.getLast().endUTF16();
        }
        if (buffer.size > 0) glyphs(marker.item(), buffer, 0, buffer.size, rtl);
    }

    /// A level transition inside an indivisible cluster belongs to its first scalar.
    private int stop(int p) {
        while ((layout.flags[p] & ParagraphLayout.STOP) == 0) p++;
        return p;
    }

    /// Walks style and font changes backwards in odd runs while shaping each slice logically.
    private void placeRun(BidiRun run) {
        boolean rtl = run.direction() == TextDirection.RTL;
        int start = stop(run.start()), end = stop(run.end());
        if (start == end) return;
        int first = layout.indexAt(start), last = layout.indexAt(end - 1);
        for (int index = rtl ? last : first; index >= first && index <= last; index += rtl ? -1 : 1) {
            var item = layout.items.get(index);
            int a = Math.max(item.start(), start), b = Math.min(item.end(), end);
            float padBefore = 0f;
            float padAfter = 0f;
            if (item.style() != null && (item.style().inlinePaddingStart() > 0f || item.style().inlinePaddingEnd() > 0f)) {
                var st = item.style();
                boolean atStart = (a == item.start() && layout.isSpanStart(item, index))
                        || (st.inlinePaddingClone() && a == currentRowStart);
                boolean atEnd = (b == item.end() && layout.isSpanEnd(item, index))
                        || (st.inlinePaddingClone() && b == currentRowEnd);
                float pStart = atStart ? st.inlinePaddingStart() : 0f;
                float pEnd = atEnd ? st.inlinePaddingEnd() : 0f;
                padBefore = rtl ? pEnd : pStart;
                padAfter = rtl ? pStart : pEnd;
            }
            pen += padBefore;
            float origin = pen;
            if (item.group() != null) {
                if (a == item.start()) {
                    var group = item.group();
                    nested(item, group.base(), false);
                    if (group.reading() != null) nested(item, group.reading(), true);
                    pen += group.advance();
                }
            } else if (item.embed() != null) {
                embed(item.embed(), a);
            } else {
                var buffer = layout.shape(item, a, b, rtl, currentRowEnd);
                layout.applySpacingTrim(buffer, currentRowStart, currentRowEnd, rtl);
                var tabStops = layout.constraints.paragraphFormat().tabStops();
                if (tabStops != null && buffer.size > 0) {
                    float localPen = pen - rowContentOrigin;
                    float spaceAdv = layout.spaceAdvance(item);
                    for (int i = 0; i < buffer.size; ) {
                        int c = buffer.clusters[i];
                        int clusterEnd = i + 1;
                        while (clusterEnd < buffer.size && buffer.clusters[clusterEnd] == c) clusterEnd++;
                        if (layout.text.charAt(c) == '\t') {
                            float nextStop = tabStops.nextStop(localPen, spaceAdv);
                            float tabAdv = Math.max(0f, nextStop - localPen);
                            buffer.advances[i] = tabAdv;
                            for (int k = i + 1; k < clusterEnd; k++) buffer.advances[k] = 0f;
                            localPen += tabAdv;
                        } else {
                            for (int k = i; k < clusterEnd; k++) localPen += buffer.advances[k];
                        }
                        i = clusterEnd;
                    }
                }
                if (gaps != null) {
                    for (int i = 0; i < buffer.size;) {
                        int c = buffer.clusters[i];
                        int clusterEnd = i + 1;
                        while (clusterEnd < buffer.size && buffer.clusters[clusterEnd] == c) clusterEnd++;
                        float gap = gaps[c];
                        if (gap != 0) {
                            int target = clusterEnd - 1;
                            if (rtl) {
                                // Keep trailing RTL combining marks anchored to their base glyph.
                                target = i;
                                for (int k = i; k < clusterEnd; k++) {
                                    if (buffer.advances[k] > 0) {
                                        target = k;
                                        break;
                                    }
                                }
                            }
                            buffer.advances[target] += gap;
                        }
                        i = clusterEnd;
                    }
                }
                layout.distribute(buffer, a, b);
                for (int i = 0; i < buffer.size;) {
                    int j = i + 1;
                    while (j < buffer.size && buffer.orientations[visual(buffer, i, rtl)]
                            == buffer.orientations[visual(buffer, j, rtl)]) j++;
                    glyphs(item, buffer, i, j, rtl);
                    i = j;
                }
            }
            float glyphEnd = pen;
            float pos = rtl ? glyphEnd : origin;
            for (int p = a; p < b; p = layout.next(p)) {
                if (rtl) layout.flags[p] |= ParagraphLayout.RTL;
                if (layout.widths[p] == 0) layout.flags[lines.getLast().startUTF16()] |= ParagraphLayout.AMBIGUOUS;
                leading[p] = pos;
                pos += rtl ? -layout.widths[p] : layout.widths[p];
                trailing[p] = layout.next(p) == b ? (rtl ? origin : glyphEnd) : pos;
            }
            pen = glyphEnd + padAfter;
        }
    }

    /// Resolves an object baseline from the appropriate block edge.
    private void embed(InlineEmbed object, int p) {
        float before = mode == WritingMode.VERTICAL_RL
                ? object.blockSize() - object.baselineOffset() : object.baselineOffset();
        Rect rect = vertical ? new Rect(baseline - before, pen, object.blockSize(), object.inlineSize())
                : new Rect(pen, baseline - before, object.inlineSize(), object.blockSize());
        embeds.add(new PlacedInlineEmbed(object, p, lines.size() - 1, rect));
        pen += object.inlineSize();
    }

    /// Visual index to logical index in the scratch buffer.
    private static int visual(ShapingBuffer b, int i, boolean rtl) {
        return rtl ? b.size - 1 - i : i;
    }

    /// Exports one orientation, retaining absolute cluster offsets and conservative ink bounds.
    private void glyphs(Item item, ShapingBuffer b, int start, int end, boolean rtl) {
        var style = Objects.requireNonNull(item.style());
        var font = Objects.requireNonNull(item.font());
        var metrics = font.face().metrics();
        float scale = style.fontSize() / metrics.unitsPerEm();
        int count = end - start;
        int[] ids = new int[count], clusters = new int[count], ends = new int[count], components = new int[count];
        float[] x = new float[count], y = new float[count];
        GlyphOrientation orientation = b.orientations[visual(b, start, rtl)];
        boolean rotated = orientation == GlyphOrientation.ROTATED_90_CW;
        float anchor = baseline + layout.baselineShift(item, rotated);
        float minX = Float.POSITIVE_INFINITY, minY = minX, maxX = -minX, maxY = -minY;
        float origin = pen;
        for (int j = 0; j < count; j++) {
            int i = visual(b, start + j, rtl);
            ids[j] = b.glyphIds[i];
            clusters[j] = b.clusters[i];
            ends[j] = b.clusterEnds[i];
            components[j] = b.ligatureComponentCount[i];
            float px = vertical ? anchor : pen;
            float py = vertical ? pen : anchor;
            if (rotated) {
                px -= (metrics.ascent() + metrics.descent()) * scale / 2;
            } else if (vertical) {
                // A mark inherits its base's vertical origin even when its own advance is zero.
                int base = b.attachment[i] < 0 ? i : b.attachment[i];
                px -= font.face().horizontalAdvance(b.glyphIds[base]) * scale / 2;
                py += font.face().verticalOriginY(b.glyphIds[base]) * scale;
            }
            x[j] = px + b.xOffset[i];
            y[j] = py + b.yOffset[i];
            minX = Math.min(minX, x[j]);
            maxX = Math.max(maxX, x[j]);
            minY = Math.min(minY, y[j]);
            maxY = Math.max(maxY, y[j]);
            pen += b.advances[i];
        }
        Rect box = metrics.boundingBox();
        Rect bounds = rotated
                ? Rect.ofLTRB(minX + box.minY() * scale, minY + box.minX() * scale,
                        maxX + box.maxY() * scale, maxY + box.maxX() * scale)
                : Rect.ofLTRB(minX + box.minX() * scale, minY - box.maxY() * scale,
                        maxX + box.maxX() * scale, maxY - box.minY() * scale);
        if (font.syntheticBold() || font.syntheticObliqueSkew() != 0) {
            float radius = font.syntheticBold() ? Math.max(0.5f, style.fontSize() * 0.03f) : 0;
            float shear = Math.abs(font.syntheticObliqueSkew()) * Math.max(Math.abs(box.minY()), Math.abs(box.maxY())) * scale;
            float dx = radius + (rotated ? 0 : shear);
            float dy = radius + (rotated ? shear : 0);
            bounds = Rect.ofLTRB(bounds.minX() - dx, bounds.minY() - dy, bounds.maxX() + dx, bounds.maxY() + dy);
        }
        var run = GlyphRun.of(font.id(), style.fontSize(), orientation, ids, x, y, bounds, font.face().variations(),
                font.syntheticBold(), font.syntheticObliqueSkew(), vertical);
        var decoration = style.decoration();
        if (pen > origin && !decoration.lines().isEmpty()) {
            for (var line : decoration.lines()) {
                float offset = switch (line) {
                    case UNDERLINE -> metrics.underlinePosition();
                    case STRIKETHROUGH -> metrics.strikeoutPosition();
                    case OVERLINE -> metrics.ascent();
                };
                float stroke = line == TextDecorationLine.STRIKETHROUGH
                        ? metrics.strikeoutSize() : metrics.underlineThickness();
                if (stroke == 0 && offset == 0) {
                    offset = line == TextDecorationLine.STRIKETHROUGH ? metrics.ascent() * .375f : metrics.descent() / 2f;
                }
                float thickness = (stroke > 0 ? stroke * scale : Math.max(1, style.fontSize() / 16))
                        * decoration.thicknessScale();
                float cross = anchor - offset * scale;
                if (rotated) {
                    cross = anchor + (offset - (metrics.ascent() + metrics.descent()) * .5f) * scale;
                } else if (vertical) {
                    float side = mode == WritingMode.VERTICAL_RL ? -1 : 1;
                    float edge = style.fontSize() * .5f + thickness;
                    cross = anchor + switch (line) {
                        case UNDERLINE -> side * edge;
                        case STRIKETHROUGH -> 0;
                        case OVERLINE -> -side * edge;
                    };
                }
                var mark = new DecorationSegment(line, decoration.style(), vertical ? cross : origin,
                        vertical ? origin : cross, pen - origin, thickness, decoration.color());
                if (line == TextDecorationLine.UNDERLINE && decoration.skipInk() && !vertical) {
                    if (ink == null) ink = new UnderlineInk();
                    ink.split(decorations, mark, font.face(), style.fontSize(), ids, x, y,
                            font.syntheticObliqueSkew(), font.syntheticBold());
                } else decorations.add(mark);
            }
        }
        runs.add(new PositionedGlyphRun(run, vertical ? anchor : origin, vertical ? origin : anchor,
                style, clusters, ends, components));
    }

    /// Expands spaces first and falls back to inter-ideograph boundaries.
    private float justify(Row row, float free) {
        if (gaps == null || free <= 0 || row == layout.rows.getLast()
                || !Float.isFinite(layout.constraints.maxInlineExtent())
                || (layout.flags[row.end()] & ParagraphLayout.HARD) != 0) return 0;
        int end = row.end();
        while (end > row.start() && ParagraphLayout.isHangingSpace(layout.text.codePointBefore(end)))
            end = layout.previous(end);
        for (int pass = 0; pass < 2; pass++) {
            int count = 0;
            for (int i = row.start(); i < end; i = layout.next(i)) {
                int cp = layout.text.codePointAt(i), next = layout.next(i);
                if (next >= end) break;
                if ((layout.flags[next] & ParagraphLayout.JOIN) != 0 || layout.items.get(layout.indexAt(i)).group() != null) continue;
                if (pass == 0 ? cp == 32 || cp >= 0x2000 && cp <= 0x200a && cp != 0x2007
                        : Character.isIdeographic(cp) && Character.isIdeographic(layout.text.codePointAt(next))) {
                    gaps[i] = 1;
                    count++;
                }
            }
            if (count > 0) {
                float extra = Math.min(free / count, row.before() + row.after());
                for (int i = row.start(); i < end; i = layout.next(i)) gaps[i] *= extra;
                return extra * count;
            }
        }
        return 0;
    }

    private void nested(Item item, TextLayoutResult part, boolean ruby) {
        var group = Objects.requireNonNull(item.group());
        float w = part.extent().width(), h = part.extent().height();
        float along = pen + (group.advance() - (vertical ? h : w)) / 2;
        float across = baseline + (ruby ? group.readingOffset() : -part.firstBaseline());
        float dx = vertical ? across : along, dy = vertical ? along : across, sx = 1;
        if (!ruby && group.combine()) {
            float em = Objects.requireNonNull(item.style()).fontSize();
            if (w > em) sx = em / w;
            dx = baseline - w * sx / 2;
        }
        for (var span : part.positionedGlyphRuns()) {
            var g = span.glyphRun();
            int n = g.glyphCount();
            int[] ids = new int[n], starts = new int[n], ends = new int[n], counts = new int[n];
            float[] x = new float[n], y = new float[n];
            float shift = dx + (sx - 1) * span.x();
            for (int i = 0; i < n; i++) {
                ids[i] = g.glyphId(i);
                starts[i] = ruby ? item.start() : item.start() + span.cluster(i);
                ends[i] = ruby ? item.end() : item.start() + span.clusterEnd(i);
                counts[i] = span.ligatureComponentCount(i);
                x[i] = g.xOffset(i) + shift;
                y[i] = g.yOffset(i) + dy;
            }
            var b = g.bounds();
            var bounds = new Rect(b.x() + shift, b.y() + dy, b.width(), b.height());
            var run = GlyphRun.of(g.fontId(), g.fontSize(), g.orientation(), ids, x, y, bounds,
                    g.variations(), g.syntheticBold(), g.syntheticObliqueSkew(), vertical);
            runs.add(new PositionedGlyphRun(run, span.x() + shift, span.y() + dy, span.style(),
                    starts, ends, counts, sx));
        }
        for (var d : part.decorations()) decorations.add(new DecorationSegment(d.line(), d.style(),
                d.x() + dx, d.y() + dy, d.width(), d.thickness(), d.color()));
    }
}
