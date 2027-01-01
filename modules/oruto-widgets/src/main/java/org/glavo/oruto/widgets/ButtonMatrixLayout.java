package org.glavo.oruto.widgets;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Cached weighted cell geometry and spatial hit/navigation helpers for {@link ButtonMatrixWidget}.
@NotNullByDefault
final class ButtonMatrixLayout {
    /// Cached cell rectangles computed for the most recent bounds.
    private Rect @Unmodifiable [] cachedRects = new Rect[0];
    /// Bounds matching {@link #cachedRects}.
    private Rect cachedBounds = Rect.EMPTY;
    /// RTL flag matching {@link #cachedRects}.
    private boolean cachedRtl;
    /// Effective column gap for the cached geometry.
    private float cachedColumnGap;
    /// Effective row gap for the cached geometry.
    private float cachedRowGap;
    /// Most recent laid-out widget size captured during sub-part projection or painting.
    private Size lastLayoutSize = Size.ZERO;

    /// Records the most recent laid-out widget bounds size.
    void updateLayoutSize(float width, float height) {
        if (lastLayoutSize.width() != width || lastLayoutSize.height() != height) {
            lastLayoutSize = new Size(width, height);
        }
    }

    /// Computes exact pixel-aligned cell rectangles for all non-hidden entries.
    Rect @Unmodifiable [] computeCellRects(ButtonMatrixWidget owner, Rect bounds) {
        boolean rtl = owner.isRtlHorizontal();
        var entries = owner.entries;
        float rGap = owner.effRowGap();
        float cGap = owner.effColGap();
        if (bounds.equals(cachedBounds) && rtl == cachedRtl && cachedRects.length == entries.size()
                && cGap == cachedColumnGap && rGap == cachedRowGap) {
            return cachedRects;
        }
        var rows = owner.rows();
        Rect[] rects = new Rect[entries.size()];
        int rowCount = rows.size();
        float totalRowGap = Math.max(0, rowCount - 1) * rGap;
        float availH = Math.max(0f, bounds.height() - totalRowGap);
        float rowWeightSum = 0f;
        for (var row : rows) rowWeightSum += row.heightWeight();

        int entryIdx = 0;
        float accRowWeight = 0f;
        float prevY = bounds.y();
        for (int r = 0; r < rowCount; r++) {
            var row = rows.get(r);
            accRowWeight += row.heightWeight();
            float nextY = r == rowCount - 1
                    ? bounds.maxY()
                    : bounds.y() + Math.round(availH * (accRowWeight / rowWeightSum)) + r * rGap;
            float rowY = r == 0 ? bounds.y() : prevY + rGap;
            float rowH = Math.max(0f, nextY - rowY);
            prevY = nextY;

            var cells = row.cells();
            int cellCount = cells.size();
            float totalColGap = Math.max(0, cellCount - 1) * cGap;
            float availW = Math.max(0f, bounds.width() - totalColGap);
            float colWeightSum = 0f;
            for (var cell : cells) colWeightSum += cell.widthWeight();

            float accW = 0f;
            float prevEdge = 0f;
            for (int c = 0; c < cellCount; c++) {
                var cell = cells.get(c);
                accW += cell.widthWeight();
                float start = c == 0 ? 0f : prevEdge + cGap;
                float end = c == cellCount - 1
                        ? bounds.width()
                        : Math.round(availW * (accW / colWeightSum)) + c * cGap;
                float w = Math.max(0f, end - start);
                prevEdge = end;
                if (!cell.hidden()) {
                    float x = rtl ? bounds.maxX() - start - w : bounds.x() + start;
                    rects[entryIdx++] = new Rect(x, rowY, w, rowH);
                }
            }
        }
        cachedColumnGap = cGap;
        cachedRowGap = rGap;
        cachedBounds = bounds;
        cachedRtl = rtl;
        cachedRects = rects;
        return rects;
    }

    /// Returns the enabled non-hidden entry containing widget-local point {@code (lx, ly)}, or null.
    @Nullable ButtonMatrixWidget.Entry hitEntryLocal(ButtonMatrixWidget owner, float lx, float ly) {
        var bounds = new Rect(0, 0, lastLayoutSize.width(), lastLayoutSize.height());
        var rects = computeCellRects(owner, bounds);
        var entries = owner.entries;
        for (int i = 0; i < rects.length; i++) {
            var r = rects[i];
            if (lx >= r.x() && lx <= r.maxX() && ly >= r.y() && ly <= r.maxY()) {
                var entry = entries.get(i);
                return entry.cell().disabled() ? null : entry;
            }
        }
        return null;
    }

    /// Maps a viewport pointer position into widget-local space via the published hit-test snapshot.
    @Nullable ButtonMatrixWidget.Entry hitEntryWorld(ButtonMatrixWidget owner, float wx, float wy) {
        @Nullable HitTestSnapshot hits = owner.ownerRuntime().lastHitTestSnapshot();
        if (hits == null) return null;
        @Nullable var local = hits.visualLocalPoint(owner, null, wx, wy, owner.ownerRuntime().visualPose());
        return local == null ? null : hitEntryLocal(owner, local.x(), local.y());
    }

    /// Steps left/right within the same row, skipping hidden and disabled cells.
    static @Nullable ButtonMatrixWidget.Entry moveHorizontal(List<ButtonMatrixWidget.Entry> entries,
                                                             ButtonMatrixWidget.Entry current, int step) {
        var row = current.row();
        @Nullable ButtonMatrixWidget.Entry candidate = null;
        int bestColDist = Integer.MAX_VALUE;
        for (var entry : entries) {
            if (entry.row() != row || entry.cell().disabled()) continue;
            int delta = entry.col() - current.col();
            if (step > 0 && delta > 0 && delta < bestColDist) {
                bestColDist = delta;
                candidate = entry;
            } else if (step < 0 && delta < 0 && -delta < bestColDist) {
                bestColDist = -delta;
                candidate = entry;
            }
        }
        return candidate;
    }

    /// Moves up/down to the nearest enabled cell in an adjacent row using center-X projection.
    @Nullable ButtonMatrixWidget.Entry moveVertical(ButtonMatrixWidget owner,
                                                    ButtonMatrixWidget.Entry current, int rowStep) {
        var rects = computeCellRects(owner, new Rect(0, 0, lastLayoutSize.width(), lastLayoutSize.height()));
        float targetCenterX = rects[current.flatIndex()].centerX();
        var entries = owner.entries;
        int rowCount = owner.rows().size();
        for (int r = current.row() + rowStep; r >= 0 && r < rowCount; r += rowStep) {
            @Nullable ButtonMatrixWidget.Entry best = null;
            float bestDist = Float.POSITIVE_INFINITY;
            for (var entry : entries) {
                if (entry.row() != r || entry.cell().disabled()) continue;
                var rect = rects[entry.flatIndex()];
                float dist = (targetCenterX >= rect.x() && targetCenterX <= rect.maxX())
                        ? 0f
                        : Math.abs(rect.centerX() - targetCenterX);
                if (dist < bestDist) {
                    bestDist = dist;
                    best = entry;
                }
            }
            if (best != null) return best;
        }
        return null;
    }
}
