package org.glavo.oruto.text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Implements greedy, balanced, Knuth-Plass DP pretty, and exclusion-aware line breaking,
/// automatic hyphenation, and ellipsis truncation.
@NotNullByDefault
final class ParagraphLineBreaker {
    /// Soft hyphen marker flag shared with {@link ParagraphLayout}.
    static final byte HYPHEN = 32;

    /// Owning paragraph layout supplying text, flags, items, and measured widths.
    private final ParagraphLayout layout;
    /// Lazily shaped hyphen markers keyed by break offset.
    private @Nullable Map<Integer, ParagraphLayout.Marker> hyphens;

    /// Creates a line breaker operating on {@code layout}.
    ParagraphLineBreaker(ParagraphLayout layout) {
        this.layout = layout;
    }

    /// Populates automatic hyphenation opportunities without overriding grapheme joins.
    void applyAutomaticHyphens() {
        var constraints = layout.constraints;
        @Nullable var provider = constraints.hyphenator() != null
                ? constraints.hyphenator()
                : TextDictionaries.resolveHyphenator(constraints.locale());
        if (provider == null) return;
        var text = layout.text;
        var flags = layout.flags;
        for (int p = 0; p < text.length();) {
            if (!Character.isLetter(text.codePointAt(p)) || layout.items.get(layout.indexAt(p)).group() != null) {
                p = layout.next(p);
                continue;
            }
            int start = p;
            do p = layout.next(p);
            while (p < text.length() && Character.isLetter(text.codePointAt(p))
                    && layout.items.get(layout.indexAt(p)).group() == null);
            if (p - start < 2) continue;
            for (int point : provider.hyphenationPoints(text.substring(start, p), constraints.locale())) {
                if (point > 0 && point < p - start && (flags[start + point] & (ParagraphLayout.STOP | ParagraphLayout.JOIN)) == ParagraphLayout.STOP) {
                    flags[start + point] |= ParagraphLayout.SOFT | HYPHEN;
                }
            }
        }
    }

    /// Dispatches to exclusion-aware, greedy, balanced, or Knuth-Plass-style pretty line breaking.
    void wrap() {
        if (!layout.constraints.paragraphFormat().exclusions().isEmpty()) {
            wrapWithExclusions();
            return;
        }
        var mode = layout.constraints.paragraphFormat().wrapMode();
        if (mode == TextWrapMode.BALANCE) {
            wrapBalanced();
        } else if (mode == TextWrapMode.PRETTY) {
            wrapPretty();
        } else {
            wrapGreedy(layout.constraints.maxInlineExtent());
        }
    }

    /// Returns the leading inline indent for a line inside its paragraph.
    private float lineIndent(boolean paragraphStart) {
        float indent = layout.constraints.paragraphFormat().firstLineIndent();
        if (indent > 0f) return paragraphStart ? indent : 0f;
        if (indent < 0f) return paragraphStart ? 0f : -indent;
        return 0f;
    }

    /// Last fitting legal stop against an explicit available inline measure.
    private int fit(int start, int limit, float maxMeasure) {
        var text = layout.text;
        var flags = layout.flags;
        var widths = layout.widths;
        var constraints = layout.constraints;
        var format = constraints.paragraphFormat();
        boolean fastDefault = !layout.hasInlinePadding()
                && format.spacingTrim() == TextSpacingTrim.NONE
                && format.tabStops() == null
                && !format.hangingPunctuation();
        int p = start, legal = start;
        float pen = 0;
        while (p < limit && (flags[p] & ParagraphLayout.HARD) == 0) {
            float w = fastDefault ? widths[p] : ParagraphInlinePlacer.effectiveAdvance(layout, p, start, limit, pen);
            int unitEnd = layout.next(p);
            while (unitEnd < limit && (flags[unitEnd] & ParagraphLayout.JOIN) != 0) {
                w += fastDefault ? widths[unitEnd] : ParagraphInlinePlacer.effectiveAdvance(layout, unitEnd, start, limit, pen + w);
                unitEnd = layout.next(unitEnd);
            }
            if (pen + w > maxMeasure && (flags[p] & ParagraphLayout.JOIN) == 0) {
                if (ParagraphLayout.isHangingSpace(text.codePointAt(p))) {
                    while (p < limit && (flags[p] & ParagraphLayout.HARD) == 0
                            && ParagraphLayout.isHangingSpace(text.codePointAt(p))) {
                        p = layout.next(p);
                    }
                    if (p == limit || (flags[p] & (ParagraphLayout.SOFT | ParagraphLayout.HARD)) != 0) return p;
                    return legal > start ? legal : p;
                }
                if (format.hangingPunctuation() && CjkTypography.isHangingEnd(text.codePointAt(p))) {
                    int after = unitEnd;
                    while (after < limit && (flags[after] & ParagraphLayout.HARD) == 0
                            && ParagraphLayout.isHangingSpace(text.codePointAt(after))) {
                        after = layout.next(after);
                    }
                    if (after == limit || (flags[after] & (ParagraphLayout.SOFT | ParagraphLayout.HARD)) != 0) {
                        return after;
                    }
                }
                if (p == start) return unitEnd;
                if (legal > start) return legal;
                while (p > start && ((flags[p] & (HYPHEN | ParagraphLayout.JOIN)) != 0 || text.charAt(p) == 0xad)) {
                    p = layout.previous(p);
                }
                return p == start ? layout.next(p) : p;
            }
            pen += w;
            p = unitEnd;
            if ((flags[p] & (ParagraphLayout.SOFT | ParagraphLayout.JOIN)) == ParagraphLayout.SOFT
                    && ((flags[p] & HYPHEN) == 0 || pen + hyphen(p).width() <= maxMeasure)
                    && (constraints.overflow() != TextOverflow.ELLIPSIS
                            || layout.rows.size() + 1 != constraints.maxLines())) {
                legal = p;
            }
        }
        return p;
    }

    /// Estimates the nominal block height of a line for initial exclusion intersection queries.
    private float estimateLineHeight() {
        float est = 0f;
        for (var item : layout.items) {
            if (item.style() != null) {
                est = Math.max(est, item.style().fontSize() * item.style().lineHeightMultiplier());
                break;
            }
        }
        var def = layout.defaultStyle();
        if (est <= 0f && def != null) {
            est = def.fontSize() * def.lineHeightMultiplier();
        }
        return est > 0f ? est : 1f;
    }

    /// Wraps text line-by-line around {@link LineExclusion} obstacles.
    private void wrapWithExclusions() {
        var exclusions = layout.constraints.paragraphFormat().exclusions();
        var text = layout.text;
        var flags = layout.flags;
        float maxInline = layout.constraints.maxInlineExtent();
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
                int startItem = layout.indexAt(p);
                var firstItem = layout.items.get(startItem);
                if (p > firstItem.start() || reshapedEnd > p) {
                    int endItem = reshapedEnd > p ? layout.indexAt(Math.min(reshapedEnd, text.length()) - 1) : startItem;
                    for (int idx = startItem; idx <= endItem; idx++) {
                        var item = layout.items.get(idx);
                        if (item.end() > p && (idx > startItem || p > item.start() || item.start() < reshapedEnd)) {
                            layout.measure(item, Math.max(p, item.start()), item.end());
                        }
                    }
                    reshapedEnd = 0;
                }
            }

            float indent = lineIndent(paragraphStart);
            float lineStart = indent;
            float lineEnd = maxInline;
            float minGlyph = Math.max(1f, layout.widths[p]);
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
                currentBlock = Math.max(nextClear, currentBlock + estLineH);
                jumps++;
            }
            float avail = Float.isFinite(lineEnd) ? Math.max(0f, lineEnd - lineStart) : Float.POSITIVE_INFINITY;

            int limit = (int) Math.min(text.length(), p + (long) ParagraphItemizer.CHUNK * layout.constraints.maxLineChunks());
            while (limit < text.length() && ((flags[limit] & ParagraphLayout.STOP) == 0 || (flags[limit] & ParagraphLayout.JOIN) != 0)) {
                limit++;
            }
            int end = fit(p, limit, avail);
            while (end > p) {
                int first = layout.indexAt(p), last = layout.indexAt(end - 1);
                var left = layout.items.get(first);
                var right = layout.items.get(last);
                if (p != left.start() || first == last && end != left.end()) {
                    int pieceEnd = Math.min(end, left.end());
                    layout.measure(left, p, pieceEnd);
                    if (pieceEnd < left.end()) reshapedEnd = Math.max(reshapedEnd, pieceEnd);
                }
                if (last != first && end != right.end()) {
                    layout.measure(right, right.start(), end);
                    reshapedEnd = Math.max(reshapedEnd, end);
                }
                int shorter = fit(p, end, avail);
                if (shorter == end) break;
                end = shorter;
            }
            if (layout.rows.size() + 1 == layout.constraints.maxLines()) {
                boolean oversized = p < end && layout.widths[p] > avail;
                if (end < text.length() || oversized) {
                    layout.truncated = true;
                    if (layout.constraints.overflow() == TextOverflow.ELLIPSIS) end = ellipsize(p, end, avail);
                    addExcludedRow(p, end, indent, lineStart, currentBlock, avail);
                    return;
                }
            }
            var emitted = addExcludedRow(p, end, indent, lineStart, currentBlock, avail);
            currentBlock += emitted.before() + emitted.after();
            p = end;
            paragraphStart = false;
            if (p < text.length() && (flags[p] & ParagraphLayout.HARD) != 0) {
                p = layout.next(p);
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
        var text = layout.text;
        var flags = layout.flags;
        int p = 0;
        int reshapedEnd = 0;
        boolean paragraphStart = true;
        while (p < text.length()) {
            if (reshapedEnd > p || p > 0) {
                int startItem = layout.indexAt(p);
                var firstItem = layout.items.get(startItem);
                if (p > firstItem.start() || reshapedEnd > p) {
                    int endItem = reshapedEnd > p ? layout.indexAt(Math.min(reshapedEnd, text.length()) - 1) : startItem;
                    for (int idx = startItem; idx <= endItem; idx++) {
                        var item = layout.items.get(idx);
                        if (item.end() > p && (idx > startItem || p > item.start() || item.start() < reshapedEnd)) {
                            layout.measure(item, Math.max(p, item.start()), item.end());
                        }
                    }
                    reshapedEnd = 0;
                }
            }
            float indent = lineIndent(paragraphStart);
            float avail = Math.max(0f, maxInline - indent);
            int limit = (int) Math.min(text.length(), p + (long) ParagraphItemizer.CHUNK * layout.constraints.maxLineChunks());
            while (limit < text.length() && ((flags[limit] & ParagraphLayout.STOP) == 0 || (flags[limit] & ParagraphLayout.JOIN) != 0)) {
                limit++;
            }
            int end = fit(p, limit, avail);
            while (end > p) {
                int first = layout.indexAt(p), last = layout.indexAt(end - 1);
                var left = layout.items.get(first);
                var right = layout.items.get(last);
                if (p != left.start() || first == last && end != left.end()) {
                    int pieceEnd = Math.min(end, left.end());
                    layout.measure(left, p, pieceEnd);
                    if (pieceEnd < left.end()) reshapedEnd = Math.max(reshapedEnd, pieceEnd);
                }
                if (last != first && end != right.end()) {
                    layout.measure(right, right.start(), end);
                    reshapedEnd = Math.max(reshapedEnd, end);
                }
                int shorter = fit(p, end, avail);
                if (shorter == end) break;
                end = shorter;
            }
            if (layout.rows.size() + 1 == layout.constraints.maxLines()) {
                boolean oversized = p < end && layout.widths[p] > avail;
                if (end < text.length() || oversized) {
                    layout.truncated = true;
                    if (layout.constraints.overflow() == TextOverflow.ELLIPSIS) end = ellipsize(p, end, avail);
                    addRow(p, end, indent, avail);
                    return;
                }
            }
            addRow(p, end, indent, avail);
            p = end;
            paragraphStart = false;
            if (p < text.length() && (flags[p] & ParagraphLayout.HARD) != 0) {
                p = layout.next(p);
                paragraphStart = true;
                if (p == text.length()) addRow(p, p, lineIndent(true), Math.max(0f, maxInline - lineIndent(true)));
            }
        }
        if (text.isEmpty()) addRow(0, 0, lineIndent(true), Math.max(0f, maxInline - lineIndent(true)));
    }

    /// Lightweight line-count probe over current measured widths for balanced binary search.
    private int countGreedyLines(float maxInline) {
        var text = layout.text;
        var flags = layout.flags;
        int count = 0;
        int p = 0;
        boolean paragraphStart = true;
        while (p < text.length()) {
            float avail = Math.max(0f, maxInline - lineIndent(paragraphStart));
            int limit = (int) Math.min(text.length(), p + (long) ParagraphItemizer.CHUNK * layout.constraints.maxLineChunks());
            while (limit < text.length() && ((flags[limit] & ParagraphLayout.STOP) == 0 || (flags[limit] & ParagraphLayout.JOIN) != 0)) {
                limit++;
            }
            int end = fit(p, limit, avail);
            if (end <= p) end = layout.next(p);
            count++;
            p = end;
            paragraphStart = false;
            if (p < text.length() && (flags[p] & ParagraphLayout.HARD) != 0) {
                p = layout.next(p);
                paragraphStart = true;
                if (p == text.length()) count++;
            }
            if (count > 6) return count;
        }
        return count;
    }

    /// Binary-searches the tightest line measure that preserves the greedy line count (up to 6 lines).
    private void wrapBalanced() {
        float maxInline = layout.constraints.maxInlineExtent();
        wrapGreedy(maxInline);
        int targetLines = layout.rows.size();
        if (targetLines <= 1 || targetLines > 6 || !Float.isFinite(maxInline)) {
            return;
        }
        float totalWidth = 0f;
        for (var row : layout.rows) totalWidth += row.width() + row.indent();
        for (var item : layout.items) layout.measure(item, item.start(), item.end());
        float low = totalWidth / targetLines;
        float high = maxInline;
        for (int iter = 0; iter < 12; iter++) {
            float mid = (low + high) * 0.5f;
            if (countGreedyLines(mid) <= targetLines) high = mid;
            else low = mid;
        }
        layout.rows.clear();
        layout.inlineExtent = 0f;
        layout.blockExtent = 0f;
        layout.truncated = false;
        layout.marker = null;
        wrapGreedy(high);
    }

    /// Bounded Knuth-Plass-style DP wrapping minimizing raggedness and discouraging orphan final words.
    private void wrapPretty() {
        var text = layout.text;
        var flags = layout.flags;
        float maxInline = layout.constraints.maxInlineExtent();
        if (text.isEmpty() || !Float.isFinite(maxInline)) {
            wrapGreedy(maxInline);
            return;
        }
        final int windowLimit = 128;
        int paraStart = 0;
        while (paraStart < text.length()) {
            int paraEnd = paraStart;
            while (paraEnd < text.length() && (flags[paraEnd] & ParagraphLayout.HARD) == 0) {
                paraEnd = layout.next(paraEnd);
            }
            boolean isFirstParagraphLine = true;
            int chunkStart = paraStart;
            while (chunkStart < paraEnd) {
                var breaks = new ArrayList<Integer>();
                breaks.add(chunkStart);
                for (int p = layout.next(chunkStart); p < paraEnd; p = layout.next(p)) {
                    if ((flags[p] & (ParagraphLayout.SOFT | ParagraphLayout.JOIN)) == ParagraphLayout.SOFT) {
                        breaks.add(p);
                        if (breaks.size() >= windowLimit) break;
                    }
                }
                int chunkEnd = breaks.size() >= windowLimit ? breaks.getLast() : paraEnd;
                if (breaks.getLast() != chunkEnd) breaks.add(chunkEnd);
                boolean finalWindow = chunkEnd == paraEnd;

                int @Nullable [] chosen = solvePrettyWindow(breaks, maxInline, isFirstParagraphLine, finalWindow);
                if (chosen == null) {
                    float indent = lineIndent(isFirstParagraphLine);
                    float avail = Math.max(0f, maxInline - indent);
                    int p = chunkStart;
                    while (p < chunkEnd) {
                        int end = fit(p, chunkEnd, avail);
                        if (end <= p) end = layout.next(p);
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
            if (paraStart < text.length() && (flags[paraStart] & ParagraphLayout.HARD) != 0) {
                paraStart = layout.next(paraStart);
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
            int first = layout.indexAt(start), last = layout.indexAt(end - 1);
            if (start != layout.items.get(first).start() || first == last && end != layout.items.get(last).end()) {
                layout.measure(layout.items.get(first), start, Math.min(end, layout.items.get(first).end()));
            }
            if (last != first && end != layout.items.get(last).end()) {
                layout.measure(layout.items.get(last), layout.items.get(last).start(), end);
            }
        }
        if (layout.rows.size() + 1 == layout.constraints.maxLines() && end < layout.text.length()) {
            layout.truncated = true;
            if (layout.constraints.overflow() == TextOverflow.ELLIPSIS) end = ellipsize(start, end, avail);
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
            int prev = layout.previous(measuredEnd);
            if (!ParagraphLayout.isHangingSpace(layout.text.codePointAt(prev))) break;
            measuredEnd = prev;
        }
        var format = layout.constraints.paragraphFormat();
        boolean fastDefault = !layout.hasInlinePadding()
                && format.spacingTrim() == TextSpacingTrim.NONE
                && format.tabStops() == null;
        float w = 0f;
        for (int p = start; p < measuredEnd; p = layout.next(p)) {
            w += fastDefault ? layout.widths[p] : ParagraphInlinePlacer.effectiveAdvance(layout, p, start, measuredEnd, w);
        }
        if (measuredEnd > start && (layout.flags[measuredEnd] & (HYPHEN | ParagraphLayout.JOIN)) == HYPHEN) {
            w += hyphen(measuredEnd).width();
        }
        return w;
    }

    /// Returns true if the trimmed content of {@code [start, end)} consists of a single short token.
    private boolean isSingleWord(int start, int end) {
        int measuredEnd = end;
        while (measuredEnd > start) {
            int prev = layout.previous(measuredEnd);
            if (!ParagraphLayout.isHangingSpace(layout.text.codePointAt(prev))) break;
            measuredEnd = prev;
        }
        int trimmedStart = start;
        while (trimmedStart < measuredEnd && ParagraphLayout.isHangingSpace(layout.text.codePointAt(trimmedStart))) {
            trimmedStart = layout.next(trimmedStart);
        }
        int count = 0;
        for (int p = trimmedStart; p < measuredEnd; p = layout.next(p)) {
            if (ParagraphLayout.isHangingSpace(layout.text.codePointAt(p))) return false;
            count++;
        }
        return count > 0;
    }

    /// Solves optimal break indices inside one bounded window using O(B * K) DP.
    private int @Nullable [] solvePrettyWindow(List<Integer> breaks, float maxInline,
                                               boolean firstLineIsParagraphStart, boolean finalWindow) {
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
                if (w > avail && layout.constraints.paragraphFormat().hangingPunctuation() && e > s) {
                    int last = layout.previous(e);
                    while (last > s && ParagraphLayout.isHangingSpace(layout.text.codePointAt(last))) {
                        last = layout.previous(last);
                    }
                    if (CjkTypography.isHangingEnd(layout.text.codePointAt(last))) {
                        hangOk = w - layout.widths[last] <= avail;
                    }
                }
                if (w > avail && !hangOk) break;
                double cost;
                if (finalWindow && j == m) {
                    cost = (w < avail * 0.25f && isSingleWord(s, e) && i > 0) ? orphanPenalty : 0.0;
                } else {
                    double slack = Math.max(0.0, avail - w);
                    cost = slack * slack;
                }
                if (e > s && (layout.flags[e] & (HYPHEN | ParagraphLayout.JOIN)) == HYPHEN) {
                    cost += hyphenPenalty;
                }
                double candidate = dp[i] + cost;
                if (candidate < dp[j]) {
                    dp[j] = candidate;
                    prev[j] = i;
                }
            }
        }
        if (!Double.isFinite(dp[m])) return null;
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

    /// Reserves measured ellipsis marker width and reshapes the last retained run after a cut.
    private int ellipsize(int start, int end, float avail) {
        var last = layout.items.get(layout.indexAt(Math.max(start, end - 1)));
        @Nullable var style = last.style() == null ? layout.defaultStyle() : last.style();
        if (style == null) return end;
        var face = style.fonts().resolve(0x2026);
        boolean available = face.face().glyphId(0x2026) != 0;
        String suffix = available ? "…" : "...";
        if (!available) face = style.fonts().resolve('.');
        var item = new ParagraphLayout.Item(end, end, style, style.resolve(face), ParagraphItemizer.DEFAULT_SCRIPT, null);
        var shaped = layout.shapeMarker(new ParagraphLayout.Marker(suffix, item, 0),
                layout.bidi.baseDirectionAt(start) == TextDirection.RTL);
        float reserved = 0;
        for (int i = 0; i < shaped.size; i++) reserved += shaped.advances[i];
        layout.marker = new ParagraphLayout.Marker(suffix, item, reserved);
        float availableWidth = avail - reserved;
        while (end > start) {
            float width = 0;
            int cut = start;
            while (cut < end && width + layout.widths[cut] <= availableWidth) {
                width += layout.widths[cut];
                cut = layout.next(cut);
            }
            while (cut > start && ((layout.flags[cut] & ParagraphLayout.JOIN) != 0
                    || ParagraphLayout.isHangingSpace(layout.text.codePointAt(layout.previous(cut))))) {
                cut = layout.previous(cut);
            }
            if (cut == end || cut == start) return cut;
            end = cut;
            var tail = layout.items.get(layout.indexAt(end - 1));
            if (tail.end() == end) return end;
            layout.measure(tail, Math.max(start, tail.start()), end);
        }
        return end;
    }

    /// Emits a uniform-measure row.
    private void addRow(int start, int end, float indent, float avail) {
        addRowInternal(start, end, indent, 0f, Float.NaN, Float.NaN, avail);
    }

    /// Emits a line positioned within an exclusion-narrowed inline band.
    private ParagraphLayout.Row addExcludedRow(int start, int end, float indent,
                                               float inlineOffset, float blockOffset, float avail) {
        return addRowInternal(start, end, indent, inlineOffset, blockOffset, avail, avail);
    }

    /// Shared row construction supporting both uniform-measure and exclusion-shifted lines.
    private ParagraphLayout.Row addRowInternal(int start, int end, float indent, float inlineOffset,
                                               float blockOffset, float storedAvail, float avail) {
        int measuredEnd = end;
        while (measuredEnd > start) {
            int prev = layout.previous(measuredEnd);
            if (!ParagraphLayout.isHangingSpace(layout.text.codePointAt(prev))) break;
            measuredEnd = prev;
        }
        var format = layout.constraints.paragraphFormat();
        boolean fastDefault = !layout.hasInlinePadding()
                && format.spacingTrim() == TextSpacingTrim.NONE
                && format.tabStops() == null
                && !format.hangingPunctuation();
        float before = 0, after = 0, width = 0;
        for (int p = start; p < measuredEnd; p = layout.next(p)) {
            width += fastDefault ? layout.widths[p]
                    : ParagraphInlinePlacer.effectiveAdvance(layout, p, start, measuredEnd, width);
        }
        if (format.hangingPunctuation() && width > avail && measuredEnd > start) {
            int last = layout.previous(measuredEnd);
            if (CjkTypography.isHangingEnd(layout.text.codePointAt(last))) {
                width = Math.min(width, avail);
            }
        }
        int index = layout.indexAt(start);
        if (index == layout.items.size()) index--;
        do {
            @Nullable var item = index < 0 ? null : layout.items.get(index);
            if (item != null && item.group() != null) {
                before = Math.max(before, item.group().before());
                after = Math.max(after, item.group().after());
            } else if (item != null && item.embed() != null) {
                before = Math.max(before, item.embed().baselineOffset());
                after = Math.max(after, item.embed().blockSize() - item.embed().baselineOffset());
            } else {
                @Nullable TextStyle style = item == null ? layout.defaultStyle() : item.style();
                if (style != null) {
                    var font = item == null ? style.resolve(style.fonts().entries().getFirst())
                            : Objects.requireNonNull(item.font());
                    var metrics = font.face().metrics();
                    float height = style.fontSize() * style.lineHeightMultiplier();
                    if (layout.spanCount() > 1) {
                        height = Math.max(height, (metrics.ascent() - metrics.descent())
                                * style.fontSize() / metrics.unitsPerEm());
                    }
                    boolean vertical = layout.constraints.writingMode().isVertical();
                    float mid = vertical ? 0
                            : (metrics.ascent() + metrics.descent()) * (style.fontSize() / metrics.unitsPerEm()) / 2;
                    if (vertical && item != null) {
                        // Reserve the widest cross-axis shift possible for the item's orientation policy.
                        float maxShift = switch (style.textOrientation()) {
                            case SIDEWAYS -> Math.abs(layout.baselineShift(item, true));
                            case UPRIGHT -> Math.abs(layout.baselineShift(item, false));
                            case MIXED, CJK_SMART -> Math.max(
                                    Math.abs(layout.baselineShift(item, false)),
                                    Math.abs(layout.baselineShift(item, true)));
                        };
                        before = Math.max(before, Math.max(0f, height / 2 + maxShift));
                        after = Math.max(after, Math.max(0f, height / 2 + maxShift));
                    } else {
                        if (item != null) mid -= layout.baselineShift(item, false);
                        before = Math.max(before, Math.max(0f, height / 2 + mid));
                        after = Math.max(after, Math.max(0f, height / 2 - mid));
                    }
                }
            }
            index++;
        } while (index < layout.items.size() && layout.items.get(index).start() < end);
        if (layout.constraints.writingMode().isVertical()) before = after = Math.max(before, after);
        @Nullable var suffix = layout.marker;
        if (suffix == null && end > start && !layout.truncated
                && (layout.flags[end] & (HYPHEN | ParagraphLayout.JOIN)) == HYPHEN
                && width + hyphen(end).width() <= avail) {
            suffix = hyphen(end);
        }
        if (suffix != null) width += suffix.width();
        var row = new ParagraphLayout.Row(start, end, width, before, after, suffix, indent,
                inlineOffset, blockOffset, storedAvail);
        layout.rows.add(row);
        if (Float.isNaN(blockOffset)) {
            layout.inlineExtent = Math.max(layout.inlineExtent, width + indent);
            layout.blockExtent += before + after;
        } else {
            layout.inlineExtent = Math.max(layout.inlineExtent, inlineOffset + width);
            layout.blockExtent = Math.max(layout.blockExtent, blockOffset + before + after);
        }
        return row;
    }

    /// Shapes the same hyphen suffix for line fitting and final placement.
    private ParagraphLayout.Marker hyphen(int p) {
        if (hyphens == null) hyphens = new HashMap<>();
        @Nullable var existing = hyphens.get(p);
        if (existing != null) return existing;
        var style = Objects.requireNonNull(layout.items.get(layout.indexAt(p - 1)).style());
        var font = style.fonts().resolve(0x2010);
        String value = "\u2010";
        if (font.face().glyphId(0x2010) == 0) {
            value = "-";
            font = style.fonts().resolve('-');
        }
        var item = new ParagraphLayout.Item(p, p, style, style.resolve(font), ParagraphItemizer.DEFAULT_SCRIPT, null);
        var b = layout.shapeMarker(new ParagraphLayout.Marker(value, item, 0), false);
        float width = 0;
        for (int i = 0; i < b.size; i++) width += b.advances[i];
        var result = new ParagraphLayout.Marker(value, item, width);
        hyphens.put(p, result);
        return result;
    }
}
