package org.glavo.oruto.charts;

import java.util.Arrays;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.charts.data.StreamingSeries;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.trace.SweepTrace;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// X-axis bucketed immutable sub-{@link DisplayList} cache for {@link SweepTrace} rendering.
///
/// Partitions the plot width into narrow vertical strips so incremental circular-sweep updates rebuild
/// only the 1–3 buckets touched by the write head and erase gap. Untouched buckets reuse their exact
/// {@link DisplayList} instance, letting {@link DisplayList#diffDamage} skip 95%+ of the plot in O(1).
@NotNullByDefault
final class SweepTraceBucketCache {
    /// Width of each vertical strip bucket in logical pixels (integer divisor of 32px CPU tiles).
    static final float BUCKET_WIDTH = 16f;
    /// Non-empty zero-bounds placeholder emitted for blank buckets so outer {@code DRAW_DISPLAY_LIST}
    /// opcode counts remain stable across wrap-around transitions for O(1) {@link DisplayList#diffDamage}.
    private static final DisplayList EMPTY_BUCKET = DisplayList.record(c -> c.withClip(Rect.EMPTY, ignored -> {}));

    /// Source sweep trace.
    private final SweepTrace trace;
    /// Last plot rectangle used to build {@link #buckets}.
    private @Nullable Rect lastPlotRect;
    /// Last resolved X axis range.
    private @Nullable AxisRange lastXRange;
    /// Last resolved Y axis range.
    private @Nullable AxisRange lastYRange;
    /// Last resolved stroke color.
    private @Nullable Color lastColor;
    /// Monotonic sample count reflected by {@link #buckets}.
    private long lastSampleCount = -1L;
    /// Last clear epoch reflected by {@link #buckets}.
    private long lastClearEpoch = -1L;
    /// Last write head index reflected by {@link #buckets}.
    private int lastWriteIndex = -1;
    /// Cached immutable sub-display lists indexed by bucket.
    private DisplayList[] buckets = new DisplayList[0];
    /// Scratch dirty flags reused across frames without per-frame allocation.
    private boolean[] dirty = new boolean[0];
    /// Bucket index array count.
    private int bucketCount;

    /// Creates a cache bound to one {@link SweepTrace}.
    SweepTraceBucketCache(SweepTrace trace) {
        this.trace = Objects.requireNonNull(trace, "trace");
    }

    /// Returns the bound {@link SweepTrace}.
    SweepTrace trace() {
        return trace;
    }

    /// Synchronizes only dirty X-axis buckets and emits all buckets in stable order as individual
    /// {@link Canvas#drawDisplayList(DisplayList)} commands. Returns {@code true} when updated incrementally.
    boolean syncAndDraw(Canvas canvas, ChartLayout layout, Color resolvedColor) {
        var plotRect = layout.plotRect;
        if (plotRect.isEmpty()) return false;
        var yRange = trace.yAxis() == org.glavo.oruto.charts.scale.YAxisSlot.SECONDARY
                && layout.y2Range != null ? layout.y2Range : layout.yRange;
        var xRange = layout.xRange;
        var series = trace.series();
        int capacity = series.capacity();
        long sampleCount = series.totalSamplesWritten();
        long clearEpoch = series.clearEpoch();
        int writeIdx = series.writeIndex();
        int nextBucketCount = Math.max(1, (int) Math.ceil(plotRect.width() / BUCKET_WIDTH));

        boolean fullRebuild = bucketCount != nextBucketCount
                || !plotRect.equals(lastPlotRect)
                || !xRange.equals(lastXRange)
                || !yRange.equals(lastYRange)
                || !resolvedColor.equals(lastColor)
                || clearEpoch != lastClearEpoch
                || lastSampleCount < 0L;

        long delta = sampleCount - lastSampleCount;
        if (!fullRebuild && (delta < 0L || delta >= capacity)) {
            fullRebuild = true;
        }

        boolean incremental = false;
        if (fullRebuild) {
            bucketCount = nextBucketCount;
            if (buckets.length != bucketCount) {
                buckets = new DisplayList[bucketCount];
                dirty = new boolean[bucketCount];
            }
            for (int b = 0; b < bucketCount; b++) {
                buckets[b] = recordBucket(b, layout, series, resolvedColor);
            }
        } else if (delta > 0L) {
            incremental = true;
            Arrays.fill(dirty, false);
            float pad = Math.max(trace.strokeWidth() * 0.5f + 1f,
                    trace.showCursor() ? trace.cursorRadius() + 1.5f : 0f);
            float linePad = trace.strokeWidth() * 0.5f + 1f;
            int gap = series.gapSlots();

            // Clear old cursor marker bucket(s).
            if (trace.showCursor() && lastWriteIndex >= 0) {
                markScreenSpan(plotRect, (float) layout.xToScreen(series.xAtSlot(lastWriteIndex)), pad);
            }
            // Mark buckets touched by newly written segments and newly erased gap slots.
            int prev = lastWriteIndex;
            for (long step = 1; step <= delta; step++) {
                int s = Math.floorMod(prev + (int) step, capacity);
                float sx = (float) layout.xToScreen(series.xAtSlot(s));
                if (s > 0) {
                    float px = (float) layout.xToScreen(series.xAtSlot(s - 1));
                    markSegment(plotRect, px, sx, linePad);
                } else {
                    markScreenSpan(plotRect, sx, linePad);
                }
                if (gap > 0) {
                    int erased = (s + gap) % capacity;
                    float ex = (float) layout.xToScreen(series.xAtSlot(erased));
                    markScreenSpan(plotRect, ex, linePad);
                    if (erased > 0) {
                        float prevEx = (float) layout.xToScreen(series.xAtSlot(erased - 1));
                        markSegment(plotRect, prevEx, ex, linePad);
                    }
                    if (erased + 1 < capacity) {
                        float nextEx = (float) layout.xToScreen(series.xAtSlot(erased + 1));
                        markSegment(plotRect, ex, nextEx, linePad);
                    }
                } else if (s + 1 < capacity) {
                    float nx = (float) layout.xToScreen(series.xAtSlot(s + 1));
                    markSegment(plotRect, sx, nx, linePad);
                }
            }
            // Mark new cursor marker bucket(s).
            if (trace.showCursor() && writeIdx >= 0) {
                markScreenSpan(plotRect, (float) layout.xToScreen(series.xAtSlot(writeIdx)), pad);
            }
            for (int b = 0; b < bucketCount; b++) {
                if (dirty[b]) {
                    buckets[b] = recordBucket(b, layout, series, resolvedColor);
                }
            }
        }

        lastPlotRect = plotRect;
        lastXRange = xRange;
        lastYRange = yRange;
        lastColor = resolvedColor;
        lastSampleCount = sampleCount;
        lastClearEpoch = clearEpoch;
        lastWriteIndex = writeIdx;

        // Always emit every bucket in stable order so outer DisplayList opcodes match for O(1) diffDamage.
        for (int b = 0; b < bucketCount; b++) {
            canvas.drawDisplayList(buckets[b]);
        }
        return incremental;
    }

    /// Marks buckets overlapping the horizontal span {@code [x - pad, x + pad]}.
    private void markScreenSpan(Rect plotRect, float x, float pad) {
        if (!Float.isFinite(x)) return;
        markRange(plotRect, x - pad, x + pad);
    }

    /// Marks buckets overlapping the horizontal span of segment {@code (x0, x1)}.
    private void markSegment(Rect plotRect, float x0, float x1, float pad) {
        if (!Float.isFinite(x0) || !Float.isFinite(x1)) return;
        float lo = Math.min(x0, x1) - pad;
        float hi = Math.max(x0, x1) + pad;
        markRange(plotRect, lo, hi);
    }

    /// Marks all bucket indices intersecting {@code [loX, hiX]}.
    private void markRange(Rect plotRect, float loX, float hiX) {
        if (hiX < plotRect.x() || loX > plotRect.maxX()) return;
        int start = Math.clamp((int) Math.floor((loX - plotRect.x()) / BUCKET_WIDTH), 0, bucketCount - 1);
        int end = Math.clamp((int) Math.floor((hiX - plotRect.x()) / BUCKET_WIDTH), 0, bucketCount - 1);
        for (int b = start; b <= end; b++) {
            dirty[b] = true;
        }
    }

    /// Records one immutable clipped strip {@link DisplayList} for bucket {@code b}.
    private DisplayList recordBucket(int b, ChartLayout layout, StreamingSeries series, Color baseColor) {
        var plotRect = layout.plotRect;
        float minX = plotRect.x() + b * BUCKET_WIDTH;
        float maxX = Math.min(plotRect.maxX(), minX + BUCKET_WIDTH);
        var clip = new Rect(minX, plotRect.y(), Math.max(0f, maxX - minX), plotRect.height());
        if (clip.isEmpty()) return EMPTY_BUCKET;

        int capacity = series.capacity();
        float strokeWidth = trace.strokeWidth();
        float linePad = strokeWidth * 0.5f + 1f;
        float cursorPad = trace.showCursor() ? trace.cursorRadius() + 1.5f : 0f;
        Color ink = trace.opacity() >= 1f ? baseColor
                : Color.of(baseColor.space(), baseColor.c0(), baseColor.c1(), baseColor.c2(),
                        baseColor.alpha() * trace.opacity());
        var slot = trace.yAxis();

        int firstSlot = 0;
        int lastSlot = capacity - 1;
        if (series.hasUniformX()) {
            double x0 = series.fixedXMin();
            double span = series.fixedXMax() - x0;
            if (span > 0.0) {
                double dLo = layout.screenToX(minX - linePad);
                double dHi = layout.screenToX(maxX + linePad);
                double lo = Math.min(dLo, dHi);
                double hi = Math.max(dLo, dHi);
                firstSlot = Math.clamp((int) Math.floor((lo - x0) / span * (capacity - 1)) - 1, 0, capacity - 1);
                lastSlot = Math.clamp((int) Math.ceil((hi - x0) / span * (capacity - 1)) + 1, 0, capacity - 1);
            }
        }

        var pathBuilder = Path.builder();
        boolean hasPath = false;
        boolean penDown = false;
        double prevX = 0.0;
        double prevY = 0.0;
        for (int i = firstSlot; i <= lastSlot; i++) {
            if (!series.isSlotVisible(i)) {
                penDown = false;
                continue;
            }
            double xv = series.xAtSlot(i);
            double yv = series.yAtSlot(i);
            if (!Double.isFinite(xv) || !Double.isFinite(yv)) {
                penDown = false;
                continue;
            }
            float sx = (float) layout.xToScreen(xv);
            float sy = (float) layout.yToScreen(yv, slot);
            if (!Float.isFinite(sx) || !Float.isFinite(sy)) {
                penDown = false;
                continue;
            }
            if (!penDown) {
                prevX = sx;
                prevY = sy;
                penDown = true;
                continue;
            }
            double segLo = Math.min(prevX, sx);
            double segHi = Math.max(prevX, sx);
            if (segHi >= minX - linePad && segLo <= maxX + linePad) {
                pathBuilder.moveTo((float) prevX, (float) prevY);
                pathBuilder.lineTo(sx, sy);
                hasPath = true;
            }
            prevX = sx;
            prevY = sy;
        }

        int writeIdx = series.writeIndex();
        boolean drawCursor = false;
        float cursorX = 0f;
        float cursorY = 0f;
        if (trace.showCursor() && writeIdx >= 0 && series.isSlotVisible(writeIdx)) {
            double yv = series.yAtSlot(writeIdx);
            double xv = series.xAtSlot(writeIdx);
            if (Double.isFinite(xv) && Double.isFinite(yv)) {
                float sx = (float) layout.xToScreen(xv);
                float sy = (float) layout.yToScreen(yv, slot);
                if (Float.isFinite(sx) && Float.isFinite(sy)
                        && sx + cursorPad >= minX && sx - cursorPad <= maxX) {
                    drawCursor = true;
                    cursorX = sx;
                    cursorY = sy;
                }
            }
        }

        if (!hasPath && !drawCursor) return EMPTY_BUCKET;
        @Nullable Path path = hasPath ? pathBuilder.build() : null;
        boolean finalCursor = drawCursor;
        float cx = cursorX;
        float cy = cursorY;
        var stroke = Stroke.width(strokeWidth).capRound().joinRound();
        var brush = Brush.solid(ink);
        float radius = trace.cursorRadius();
        return DisplayList.record(canvas -> canvas.withClip(clip, c -> {
            if (path != null) c.strokePath(path, stroke, brush);
            if (finalCursor && radius > 0f) c.fillCircle(cx, cy, radius, brush);
        }));
    }

    /// Stateless direct vector emission used for PDF snapshots and non-cached {@link ChartRenderer#renderInto} calls.
    static void renderDirect(Canvas canvas, SweepTrace trace, ChartLayout layout, Color resolvedColor) {
        var series = trace.series();
        int capacity = series.capacity();
        if (capacity == 0 || series.size() == 0) return;
        Color ink = trace.opacity() >= 1f ? resolvedColor
                : Color.of(resolvedColor.space(), resolvedColor.c0(), resolvedColor.c1(), resolvedColor.c2(),
                        resolvedColor.alpha() * trace.opacity());
        var brush = Brush.solid(ink);
        var slot = trace.yAxis();
        var path = Path.builder();
        boolean penDown = false;
        boolean hasSegment = false;
        for (int i = 0; i < capacity; i++) {
            if (!series.isSlotVisible(i)) {
                penDown = false;
                continue;
            }
            double xv = series.xAtSlot(i);
            double yv = series.yAtSlot(i);
            if (!Double.isFinite(xv) || !Double.isFinite(yv)) {
                penDown = false;
                continue;
            }
            float sx = (float) layout.xToScreen(xv);
            float sy = (float) layout.yToScreen(yv, slot);
            if (!Float.isFinite(sx) || !Float.isFinite(sy)) {
                penDown = false;
                continue;
            }
            if (!penDown) {
                path.moveTo(sx, sy);
                penDown = true;
            } else {
                path.lineTo(sx, sy);
                hasSegment = true;
            }
        }
        if (hasSegment) {
            canvas.strokePath(path.build(), Stroke.width(trace.strokeWidth()).capRound().joinRound(), brush);
        }
        int writeIdx = series.writeIndex();
        if (trace.showCursor() && trace.cursorRadius() > 0f && writeIdx >= 0 && series.isSlotVisible(writeIdx)) {
            double xv = series.xAtSlot(writeIdx);
            double yv = series.yAtSlot(writeIdx);
            if (Double.isFinite(xv) && Double.isFinite(yv)) {
                float sx = (float) layout.xToScreen(xv);
                float sy = (float) layout.yToScreen(yv, slot);
                if (Float.isFinite(sx) && Float.isFinite(sy)) {
                    canvas.fillCircle(sx, sy, trace.cursorRadius(), brush);
                }
            }
        }
    }
}
