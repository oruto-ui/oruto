package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.scale.LinearScale;
import org.glavo.oruto.charts.trace.BoxPlotTrace;
import org.glavo.oruto.charts.trace.BoxSummary;
import org.glavo.oruto.charts.trace.CandlestickStyle;
import org.glavo.oruto.charts.trace.CandlestickTrace;
import org.glavo.oruto.charts.trace.ContourTrace;
import org.glavo.oruto.charts.trace.HeatmapTrace;
import org.glavo.oruto.charts.trace.HistogramNorm;
import org.glavo.oruto.charts.trace.HistogramTrace;
import org.glavo.oruto.charts.trace.WaterfallMeasure;
import org.glavo.oruto.charts.trace.WaterfallTrace;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ThemePalette;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateless painters and hover-label helpers for Slice 36B financial and statistical traces:
/// {@link CandlestickTrace}, {@link HeatmapTrace} (+ {@code ColorBar}), {@link HistogramTrace}, and {@link BoxPlotTrace}.
@NotNullByDefault
public final class StatisticalSeriesPainter {
    /// Reserved horizontal width for a heatmap ColorBar including ticks and caption.
    static final float COLOR_BAR_RESERVE = 62f;
    /// Vertical gradient strip width inside a ColorBar.
    private static final float COLOR_BAR_WIDTH = 12f;

    /// Utility container only.
    private StatisticalSeriesPainter() {}

    /// Paints OHLC ticks or Candlestick bodies with binary-search X culling and thin-stem zoom-out fallback.
    static int paintCandlestick(Canvas canvas, ChartLayout layout, CandlestickTrace trace,
                                ThemePalette palette, @Nullable ChartSelection selection) {
        int n = trace.pointCount();
        if (n == 0) return 0;
        var xs = trace.x();
        var opens = trace.open();
        var highs = trace.high();
        var lows = trace.low();
        var closes = trace.close();

        int start = 0, end = n;
        if (xs.isMonotonicIncreasing()) {
            start = Math.max(0, xs.lowerBound(layout.xRange.min()) - 1);
            end = Math.min(n, xs.upperBound(layout.xRange.max()) + 1);
        }
        if (start >= end) return 0;

        double halfStep = CartesianPlotModel.medianHalfStep(xs);
        float pxPerUnit = (float) (layout.plotRect.width() / layout.xRange.span());
        float bodyW = Math.max(0.5f, (float) (halfStep * 2.0 * pxPerUnit) * trace.bodyWidthFraction());
        boolean thinStem = bodyW < 1.5f;

        Color upBase = trace.increasingColor() != null ? trace.increasingColor() : palette.positive();
        Color downBase = trace.decreasingColor() != null ? trace.decreasingColor() : palette.negative();
        var wickStroke = Stroke.width(trace.wickWidth()).capButt();
        boolean hasSelection = selection != null && !selection.isEmpty();
        int vertices = 0;

        for (int i = start; i < end; i++) {
            double xv = xs.get(i), o = opens.get(i), h = highs.get(i), l = lows.get(i), c = closes.get(i);
            if (!Double.isFinite(xv) || !Double.isFinite(o) || !Double.isFinite(h)
                    || !Double.isFinite(l) || !Double.isFinite(c)) continue;
            float cx = (float) layout.xToScreen(xv);
            float pyH = (float) layout.yToScreen(h, trace.yAxis());
            float pyL = (float) layout.yToScreen(l, trace.yAxis());
            float pyO = (float) layout.yToScreen(o, trace.yAxis());
            float pyC = (float) layout.yToScreen(c, trace.yAxis());
            if (!Float.isFinite(cx) || !Float.isFinite(pyH) || !Float.isFinite(pyL)
                    || !Float.isFinite(pyO) || !Float.isFinite(pyC)) continue;

            boolean inc = c >= o;
            boolean selected = !hasSelection || selection.contains(trace.id(), i);
            float alpha = trace.opacity() * (selected ? 1f : 0.28f);
            Color col = ChartChrome.withAlpha(inc ? upBase : downBase, alpha);
            var brush = Brush.solid(col);

            float topWick = Math.min(pyH, pyL);
            float botWick = Math.max(pyH, pyL);

            if (thinStem) {
                canvas.fillRect(new Rect(cx - Math.max(0.5f, trace.wickWidth() * 0.5f), topWick,
                        Math.max(1f, trace.wickWidth()), Math.max(1f, botWick - topWick)), brush);
                vertices += 2;
                continue;
            }

            if (trace.style() == CandlestickStyle.OHLC) {
                var p = Path.builder();
                p.moveTo(cx, topWick);
                p.lineTo(cx, botWick);
                p.moveTo(cx - bodyW * 0.5f, pyO);
                p.lineTo(cx, pyO);
                p.moveTo(cx, pyC);
                p.lineTo(cx + bodyW * 0.5f, pyC);
                canvas.strokePath(p.build(), wickStroke, brush);
                vertices += 6;
            } else {
                float bodyTop = Math.min(pyO, pyC);
                float bodyBot = Math.max(pyO, pyC);
                float bodyH = Math.max(1.2f, bodyBot - bodyTop);
                // Upper and lower wicks clipped outside hollow bodies.
                if (bodyTop > topWick) {
                    canvas.fillRect(new Rect(cx - trace.wickWidth() * 0.5f, topWick,
                            trace.wickWidth(), bodyTop - topWick), brush);
                }
                if (botWick > bodyTop + bodyH) {
                    canvas.fillRect(new Rect(cx - trace.wickWidth() * 0.5f, bodyTop + bodyH,
                            trace.wickWidth(), botWick - (bodyTop + bodyH)), brush);
                }
                var bodyRect = new Rect(cx - bodyW * 0.5f, bodyTop, bodyW, bodyH);
                if (inc && trace.hollowIncreasing()) {
                    canvas.fillRect(bodyRect, Brush.solid(palette.surface()));
                    canvas.strokeRoundedRect(RoundedRect.of(bodyRect.x(), bodyRect.y(), bodyRect.width(), bodyRect.height(), 0.5f),
                            Math.max(1f, trace.wickWidth()), brush);
                } else {
                    canvas.fillRect(bodyRect, brush);
                }
                if (hasSelection && selected) {
                    canvas.strokeRoundedRect(RoundedRect.of(bodyRect.x() - 1f, bodyRect.y() - 1f,
                            bodyRect.width() + 2f, bodyRect.height() + 2f, 1f), 1.2f, Brush.solid(palette.accent()));
                }
                vertices += 6;
            }
        }
        return vertices;
    }

    /// Paints a 2D heatmap matrix with optional centered high-contrast numeric labels.
    static int paintHeatmap(Canvas canvas, ChartLayout layout, HeatmapTrace trace,
                            TextLayoutEngine engine, FontFallbackChain fonts, Locale locale) {
        int cols = trace.cols();
        int rows = trace.rows();
        var xs = trace.xCenters();
        var ys = trace.yCenters();
        double zMin = trace.effectiveZMin();
        double zMax = trace.effectiveZMax();
        double zSpan = Math.max(1e-12, zMax - zMin);
        var scale = trace.colorScale();
        float gap = trace.cellGap();
        var formatter = trace.valueFormatter();
        int vertices = 0;

        double[] halfX = new double[cols];
        for (int c = 0; c < cols; c++) {
            halfX[c] = cellHalfExtent(xs, c);
        }

        for (int r = 0; r < rows; r++) {
            double yc = ys.get(r);
            double hy = cellHalfExtent(ys, r);
            float py0 = (float) layout.yToScreen(yc + hy, trace.yAxis());
            float py1 = (float) layout.yToScreen(yc - hy, trace.yAxis());
            if (!Float.isFinite(py0) || !Float.isFinite(py1)) continue;
            float top = Math.min(py0, py1) + gap * 0.5f;
            float cellH = Math.max(0.5f, Math.abs(py1 - py0) - gap);
            if (top + cellH < layout.plotRect.y() || top > layout.plotRect.maxY()) continue;

            for (int c = 0; c < cols; c++) {
                double val = trace.valueAt(c, r);
                if (!Double.isFinite(val)) continue;
                double xc = xs.get(c);
                double hx = halfX[c];
                float px0 = (float) layout.xToScreen(xc - hx);
                float px1 = (float) layout.xToScreen(xc + hx);
                if (!Float.isFinite(px0) || !Float.isFinite(px1)) continue;
                float left = Math.min(px0, px1) + gap * 0.5f;
                float cellW = Math.max(0.5f, Math.abs(px1 - px0) - gap);
                if (left + cellW < layout.plotRect.x() || left > layout.plotRect.maxX()) continue;

                Color fill = ChartChrome.withAlpha(scale.sample((val - zMin) / zSpan), trace.opacity());
                canvas.fillRect(new Rect(left, top, cellW, cellH), Brush.solid(fill));
                vertices += 4;

                if (trace.showCellValues() && cellW >= 26f && cellH >= 16f) {
                    String label = formatter != null
                            ? formatter.apply(val)
                            : LinearScale.formatCompact(val, zSpan / 10.0, locale);
                    Color ink = contrastInk(fill);
                    TextLayoutResult tl = ChartRenderer.shapeText(engine, fonts, label, 9.5f, ink);
                    if (tl.extent().width() <= cellW - 4f) {
                        canvas.drawGlyphRuns(tl.glyphRuns(),
                                left + (cellW - tl.extent().width()) * 0.5f,
                                top + (cellH - tl.extent().height()) * 0.5f,
                                Brush.solid(ink));
                    }
                }
            }
        }
        return vertices;
    }

    /// Paints the vertical gradient ColorBar accompanying a heatmap, contour, or 3D surface trace.
    public static void paintColorBar(Canvas canvas, Rect barRect, double zMin, double zMax, ColorScale scale,
                              String titleText, @Nullable java.util.function.DoubleFunction<String> formatter,
                              TextLayoutEngine engine, FontFallbackChain fonts,
                              Locale locale, ThemePalette palette) {
        if (barRect.height() < 24f) return;

        // Sample smooth 12-band gradient approximation covering any arbitrary ColorScale stops.
        int bands = 12;
        float bandH = barRect.height() / bands;
        for (int i = 0; i < bands; i++) {
            double tTop = 1.0 - (double) i / bands;
            double tBot = 1.0 - (double) (i + 1) / bands;
            float y = barRect.y() + i * bandH;
            canvas.fillRect(new Rect(barRect.x(), y, barRect.width(), bandH + 0.5f),
                    Gradient.linear(0f, y, 0f, y + bandH, scale.sample(tTop), scale.sample(tBot)));
        }
        canvas.strokeRoundedRect(RoundedRect.of(barRect.x(), barRect.y(), barRect.width(), barRect.height(), 1f),
                1f, Brush.solid(palette.border()));

        var zRange = AxisRange.safe(zMin, zMax);
        var ticks = LinearScale.INSTANCE.generateTicks(zRange,
                Math.max(2, Math.min(5, (int) (barRect.height() / 36f))), locale, formatter);
        for (var tick : ticks) {
            if (!tick.major()) continue;
            double t = (tick.value() - zRange.min()) / zRange.span();
            float py = (float) (barRect.maxY() - t * barRect.height());
            if (py < barRect.y() - 1f || py > barRect.maxY() + 1f) continue;
            canvas.fillRect(new Rect(barRect.maxX(), py - 0.5f, 3f, 1f), Brush.solid(palette.border()));
            var tl = ChartRenderer.shapeText(engine, fonts, tick.label(), 9.5f, palette.textSecondary());
            canvas.drawGlyphRuns(tl.glyphRuns(), barRect.maxX() + 5f,
                    py - tl.extent().height() * 0.5f, Brush.solid(palette.textSecondary()));
        }

        if (!titleText.isEmpty()) {
            var title = ChartRenderer.shapeText(engine, fonts, titleText, 10f, palette.textSecondary());
            float tx = barRect.maxX() + 44f;
            float ty = barRect.centerY();
            canvas.withTransform(new Affine(0f, -1f, tx, 1f, 0f, ty), c ->
                    c.drawGlyphRuns(title.glyphRuns(), -title.extent().width() * 0.5f,
                            -title.extent().height() * 0.5f, Brush.solid(palette.textSecondary())));
        }
    }

    /// Paints a waterfall trace with optional dashed connectors and delta/total captions.
    static int paintWaterfall(Canvas canvas, ChartLayout layout, WaterfallTrace trace,
                              TextLayoutEngine engine, FontFallbackChain fonts,
                              Locale locale, ThemePalette palette) {
        int n = trace.pointCount();
        if (n == 0) return 0;
        var xs = trace.x();
        double halfStep = CartesianPlotModel.medianHalfStep(xs);
        float pxPerUnit = (float) (layout.plotRect.width() / layout.xRange.span());
        float barW = Math.max(4f, (float) (halfStep * 2.0 * pxPerUnit) * trace.barWidthFraction());
        Color incCol = trace.increasingColor() != null ? trace.increasingColor() : palette.positive();
        Color decCol = trace.decreasingColor() != null ? trace.decreasingColor() : palette.negative();
        Color totCol = trace.totalColor() != null ? trace.totalColor() : palette.accent();
        var connStroke = Stroke.width(1f).dashed(3f, 2.5f);
        var connBrush = Brush.solid(ChartChrome.withAlpha(palette.borderStrong(), 0.7f));
        int vertices = 0;

        for (int i = 0; i < n; i++) {
            float cx = (float) layout.xToScreen(xs.get(i));
            float py0 = (float) layout.yToScreen(trace.barStart(i), trace.yAxis());
            float py1 = (float) layout.yToScreen(trace.barEnd(i), trace.yAxis());
            if (!Float.isFinite(cx) || !Float.isFinite(py0) || !Float.isFinite(py1)) continue;

            var m = trace.measure(i);
            Color base = m == WaterfallMeasure.TOTAL ? totCol
                    : (trace.barEnd(i) >= trace.barStart(i) ? incCol : decCol);
            var brush = Brush.solid(ChartChrome.withAlpha(base, trace.opacity()));
            float top = Math.min(py0, py1);
            float bot = Math.max(py0, py1);
            float bh = Math.max(1.5f, bot - top);
            float bx = cx - barW * 0.5f;
            float r = Math.min(trace.cornerRadius(), Math.min(barW * 0.35f, bh * 0.35f));
            if (r > 0.5f) {
                canvas.fillRoundedRect(RoundedRect.of(bx, top, barW, bh, r), brush);
            } else {
                canvas.fillRect(new Rect(bx, top, barW, bh), brush);
            }
            vertices += 4;

            if (trace.showConnectors() && i + 1 < n) {
                float nextCx = (float) layout.xToScreen(xs.get(i + 1));
                float connY = py1;
                if (Float.isFinite(nextCx) && Float.isFinite(connY)) {
                    var cp = Path.builder();
                    cp.moveTo(bx + barW, connY);
                    cp.lineTo(nextCx - barW * 0.5f, connY);
                    canvas.strokePath(cp.build(), connStroke, connBrush);
                }
            }

            if (trace.showValues() && barW >= 24f) {
                double val = m == WaterfallMeasure.TOTAL ? trace.runningTotal(i) : trace.values().get(i);
                String text = m == WaterfallMeasure.RELATIVE && val > 0.0
                        ? "+" + LinearScale.formatCompact(val, 1.0, locale)
                        : LinearScale.formatCompact(val, 1.0, locale);
                var tl = ChartRenderer.shapeText(engine, fonts, text, 9.5f, palette.textSecondary());
                float ty = trace.barEnd(i) >= trace.barStart(i) ? top - tl.extent().height() - 2f : bot + 2f;
                canvas.drawGlyphRuns(tl.glyphRuns(), cx - tl.extent().width() * 0.5f, ty,
                        Brush.solid(palette.textSecondary()));
            }
        }
        return vertices;
    }

    /// Projects cached Marching Squares bands and isoline segments onto the active plot viewport.
    static int paintContour(Canvas canvas, ChartLayout layout, ContourTrace trace, ThemePalette palette) {
        var geom = trace.geometry();
        double[] levels = geom.thresholds();
        int bandCount = Math.max(1, levels.length - 1);
        ColorScale scale = trace.colorScale();
        int vertices = 0;

        if (trace.filled()) {
            for (var poly : geom.bands()) {
                double[] pxs = poly.xs();
                double[] pys = poly.ys();
                if (pxs.length < 3) continue;
                var pb = Path.builder();
                boolean started = false;
                for (int i = 0; i < pxs.length; i++) {
                    float sx = (float) layout.xToScreen(pxs[i]);
                    float sy = (float) layout.yToScreen(pys[i], trace.yAxis());
                    if (!Float.isFinite(sx) || !Float.isFinite(sy)) continue;
                    if (!started) { pb.moveTo(sx, sy); started = true; }
                    else pb.lineTo(sx, sy);
                }
                if (started) {
                    pb.closePath();
                    double t = (poly.levelIndex() + 0.5) / bandCount;
                    canvas.fillPath(pb.build(), FillRule.NON_ZERO,
                            Brush.solid(ChartChrome.withAlpha(scale.sample(t), trace.opacity())));
                    vertices += pxs.length;
                }
            }
        }

        if (trace.showLines()) {
            var stroke = Stroke.width(trace.lineWidth()).capRound();
            if (trace.lineColor() != null || trace.filled()) {
                Color col = trace.lineColor() != null ? trace.lineColor()
                        : ChartChrome.withAlpha(Color.argb8(0xff0f172a), 0.35f * trace.opacity());
                var pb = Path.builder();
                for (var seg : geom.segments()) {
                    float x0 = (float) layout.xToScreen(seg.x0());
                    float y0 = (float) layout.yToScreen(seg.y0(), trace.yAxis());
                    float x1 = (float) layout.xToScreen(seg.x1());
                    float y1 = (float) layout.yToScreen(seg.y1(), trace.yAxis());
                    if (!Float.isFinite(x0) || !Float.isFinite(y0) || !Float.isFinite(x1) || !Float.isFinite(y1)) continue;
                    pb.moveTo(x0, y0);
                    pb.lineTo(x1, y1);
                    vertices += 2;
                }
                var path = pb.build();
                if (!path.isEmpty()) canvas.strokePath(path, stroke, Brush.solid(col));
            } else {
                // Batch isoline segments by contour level so each level emits one stroke draw call.
                var levelPaths = new Path.@Nullable Builder[levels.length];
                for (var seg : geom.segments()) {
                    float x0 = (float) layout.xToScreen(seg.x0());
                    float y0 = (float) layout.yToScreen(seg.y0(), trace.yAxis());
                    float x1 = (float) layout.xToScreen(seg.x1());
                    float y1 = (float) layout.yToScreen(seg.y1(), trace.yAxis());
                    if (!Float.isFinite(x0) || !Float.isFinite(y0) || !Float.isFinite(x1) || !Float.isFinite(y1)) continue;
                    int lvl = Math.clamp(seg.levelIndex(), 0, levels.length - 1);
                    Path.@Nullable Builder pb = levelPaths[lvl];
                    if (pb == null) {
                        pb = Path.builder();
                        levelPaths[lvl] = pb;
                    }
                    pb.moveTo(x0, y0);
                    pb.lineTo(x1, y1);
                    vertices += 2;
                }
                for (int lvl = 0; lvl < levelPaths.length; lvl++) {
                    Path.@Nullable Builder pb = levelPaths[lvl];
                    if (pb == null) continue;
                    var path = pb.build();
                    if (path.isEmpty()) continue;
                    double t = (double) lvl / bandCount;
                    canvas.strokePath(path, stroke,
                            Brush.solid(ChartChrome.withAlpha(scale.sample(t), trace.opacity())));
                }
            }
        }
        return vertices;
    }

    /// Formats a tooltip row string for a waterfall bar.
    static String formatWaterfallTooltip(WaterfallTrace trace, int index, Locale locale) {
        String lab = trace.labels() != null ? trace.labels().label(index)
                : LinearScale.formatCompact(trace.x().get(index), 1.0, locale);
        var m = trace.measure(index);
        double total = trace.runningTotal(index);
        if (m == WaterfallMeasure.TOTAL) {
            return String.format(locale, "%s (%s): Total %.2f", trace.name(), lab, total);
        }
        double val = trace.values().get(index);
        String sign = m == WaterfallMeasure.RELATIVE && val >= 0.0 ? "+" : "";
        return String.format(locale, "%s (%s): %s%.2f (Total %.2f)", trace.name(), lab, sign, val, total);
    }

    /// Formats a tooltip row string for a bilinearly interpolated contour hover point.
    static String formatContourTooltip(ContourTrace trace, double x, double y, double z, Locale locale) {
        return String.format(locale, "%s (%.2f, %.2f): %.2f", trace.name(), x, y, z);
    }

    /// Convenience wrapper delegating to the shared ColorBar renderer for {@link HeatmapTrace}.
    static void paintColorBar(Canvas canvas, Rect barRect, HeatmapTrace trace,
                              TextLayoutEngine engine, FontFallbackChain fonts,
                              Locale locale, ThemePalette palette) {
        paintColorBar(canvas, barRect, trace.effectiveZMin(), trace.effectiveZMax(), trace.colorScale(),
                trace.colorBarTitle(), trace.valueFormatter(), engine, fonts, locale, palette);
    }

    /// Paints a pre-binned histogram trace.
    static int paintHistogram(Canvas canvas, ChartLayout layout, HistogramTrace trace,
                              Color color, ThemePalette palette) {
        int bins = trace.binCount();
        if (bins == 0) return 0;
        var brush = Brush.solid(ChartChrome.withAlpha(color, trace.opacity()));
        var strokeBrush = Brush.solid(ChartChrome.withAlpha(color, Math.min(1f, trace.opacity() + 0.18f)));
        float basePy = (float) layout.yToScreen(0.0, trace.yAxis());
        if (!Float.isFinite(basePy)) basePy = layout.plotRect.maxY();
        int vertices = 0;

        for (int b = 0; b < bins; b++) {
            double hVal = trace.binValue(b);
            if (!(hVal > 0.0) || !Double.isFinite(hVal)) continue;
            float px0 = (float) layout.xToScreen(trace.binLeft(b));
            float px1 = (float) layout.xToScreen(trace.binRight(b));
            float py1 = (float) layout.yToScreen(hVal, trace.yAxis());
            if (!Float.isFinite(px0) || !Float.isFinite(px1) || !Float.isFinite(py1)) continue;
            float rawW = Math.abs(px1 - px0);
            float gap = rawW * trace.barGapFraction();
            float left = Math.min(px0, px1) + gap * 0.5f;
            float bw = Math.max(1f, rawW - gap);
            if (left + bw < layout.plotRect.x() || left > layout.plotRect.maxX()) continue;
            float top = Math.min(py1, basePy);
            float bh = Math.max(1f, Math.abs(basePy - py1));
            float r = Math.min(trace.cornerRadius(), Math.min(bw * 0.35f, bh * 0.35f));
            if (r > 0.5f) {
                var rr = RoundedRect.of(left, top, bw, bh, r);
                canvas.fillRoundedRect(rr, brush);
                canvas.strokeRoundedRect(rr, 0.75f, strokeBrush);
            } else {
                var rect = new Rect(left, top, bw, bh);
                canvas.fillRect(rect, brush);
                canvas.strokeRoundedRect(RoundedRect.of(left, top, bw, bh, 0f), 0.75f, strokeBrush);
            }
            vertices += 4;
        }
        return vertices;
    }

    /// Paints Tukey box-and-whisker summaries with optional mean diamond and outlier dots.
    static int paintBoxPlot(Canvas canvas, ChartLayout layout, BoxPlotTrace trace,
                            Color color, ThemePalette palette) {
        var boxes = trace.boxes();
        if (boxes.isEmpty()) return 0;

        double minSpacing = Double.POSITIVE_INFINITY;
        for (int i = 1; i < boxes.size(); i++) {
            double d = Math.abs(boxes.get(i).position() - boxes.get(i - 1).position());
            if (d > 1e-9 && d < minSpacing) minSpacing = d;
        }
        if (!Double.isFinite(minSpacing)) minSpacing = 1.0;

        float pxPerUnit = (float) (layout.plotRect.width() / layout.xRange.span());
        float boxW = Math.clamp((float) (minSpacing * pxPerUnit) * trace.boxWidthFraction(), 8f, 64f);
        float capW = boxW * 0.55f;

        Color lineCol = ChartChrome.withAlpha(color, trace.opacity());
        Color fillCol = ChartChrome.withAlpha(color, trace.opacity() * trace.fillAlpha());
        var lineBrush = Brush.solid(lineCol);
        var fillBrush = Brush.solid(fillCol);
        var stroke = Stroke.width(1.4f).capRound();
        int vertices = 0;

        for (BoxSummary s : boxes) {
            if (s.sampleCount() == 0) continue;
            float cx = (float) layout.xToScreen(s.position());
            float pyLow = (float) layout.yToScreen(s.whiskerLow(), trace.yAxis());
            float pyQ1 = (float) layout.yToScreen(s.q1(), trace.yAxis());
            float pyMed = (float) layout.yToScreen(s.median(), trace.yAxis());
            float pyQ3 = (float) layout.yToScreen(s.q3(), trace.yAxis());
            float pyHigh = (float) layout.yToScreen(s.whiskerHigh(), trace.yAxis());
            if (!Float.isFinite(cx) || !Float.isFinite(pyLow) || !Float.isFinite(pyHigh)) continue;

            // Whisker stems and caps.
            var whisker = Path.builder();
            whisker.moveTo(cx, pyHigh);
            whisker.lineTo(cx, pyQ3);
            whisker.moveTo(cx - capW * 0.5f, pyHigh);
            whisker.lineTo(cx + capW * 0.5f, pyHigh);
            whisker.moveTo(cx, pyQ1);
            whisker.lineTo(cx, pyLow);
            whisker.moveTo(cx - capW * 0.5f, pyLow);
            whisker.lineTo(cx + capW * 0.5f, pyLow);
            canvas.strokePath(whisker.build(), stroke, lineBrush);

            // IQR box.
            float boxTop = Math.min(pyQ1, pyQ3);
            float boxH = Math.max(2f, Math.abs(pyQ1 - pyQ3));
            var rr = RoundedRect.of(cx - boxW * 0.5f, boxTop, boxW, boxH, 2.5f);
            canvas.fillRoundedRect(rr, fillBrush);
            canvas.strokeRoundedRect(rr, 1.4f, lineBrush);

            // Median bar.
            canvas.fillRect(new Rect(cx - boxW * 0.5f, pyMed - 1.1f, boxW, 2.2f), lineBrush);

            // Optional mean diamond.
            if (trace.showMean() && Double.isFinite(s.mean())) {
                float pyMean = (float) layout.yToScreen(s.mean(), trace.yAxis());
                if (Float.isFinite(pyMean)) {
                    float r = 3.8f;
                    var d = Path.builder();
                    d.moveTo(cx, pyMean - r);
                    d.lineTo(cx + r, pyMean);
                    d.lineTo(cx, pyMean + r);
                    d.lineTo(cx - r, pyMean);
                    d.closePath();
                    var dp = d.build();
                    canvas.fillPath(dp, FillRule.NON_ZERO, Brush.solid(palette.surface()));
                    canvas.strokePath(dp, Stroke.width(1.4f), lineBrush);
                }
            }

            // Optional outlier dots.
            if (trace.showOutliers()) {
                for (double o : s.outliers()) {
                    float pyO = (float) layout.yToScreen(o, trace.yAxis());
                    if (!Float.isFinite(pyO)) continue;
                    canvas.fillCircle(cx, pyO, 3f, Brush.solid(ChartChrome.withAlpha(color, trace.opacity() * 0.6f)));
                    canvas.strokeCircle(cx, pyO, 3f, 1f, lineBrush);
                }
            }
            vertices += 8 + s.outliers().length;
        }
        return vertices;
    }

    /// Formats a tooltip row string for a candlestick bar.
    static String formatCandlestickTooltip(CandlestickTrace trace, int index, Locale locale) {
        double o = trace.open().get(index);
        double h = trace.high().get(index);
        double l = trace.low().get(index);
        double c = trace.close().get(index);
        double pct = Math.abs(o) > 1e-12 ? ((c - o) / o) * 100.0 : 0.0;
        String sign = pct >= 0.0 ? "+" : "";
        return String.format(locale, "%s: O %.2f H %.2f L %.2f C %.2f (%s%.2f%%)",
                trace.name(), o, h, l, c, sign, pct);
    }

    /// Resolves a heatmap cell hit returning {@code [col, row]} or null when outside matrix bounds.
    static int @Nullable [] hitHeatmapCell(HeatmapTrace trace, double hoverX, double hoverY) {
        int col = nearestCenterIndex(trace.xCenters(), hoverX);
        int row = nearestCenterIndex(trace.yCenters(), hoverY);
        if (col < 0 || row < 0) return null;
        double hx = cellHalfExtent(trace.xCenters(), col);
        double hy = cellHalfExtent(trace.yCenters(), row);
        if (Math.abs(hoverX - trace.xCenters().get(col)) > hx * 1.05
                || Math.abs(hoverY - trace.yCenters().get(row)) > hy * 1.05) {
            return null;
        }
        return new int[]{col, row};
    }

    /// Formats a tooltip row string for a heatmap cell hit.
    static String formatHeatmapTooltip(HeatmapTrace trace, int col, int row, Locale locale) {
        String xLab = trace.xLabels() != null ? trace.xLabels().label(col)
                : LinearScale.formatCompact(trace.xCenters().get(col), 1.0, locale);
        String yLab = trace.yLabels() != null ? trace.yLabels().label(row)
                : LinearScale.formatCompact(trace.yCenters().get(row), 1.0, locale);
        double val = trace.valueAt(col, row);
        String zStr = trace.valueFormatter() != null ? trace.valueFormatter().apply(val)
                : LinearScale.formatCompact(val, (trace.effectiveZMax() - trace.effectiveZMin()) / 10.0, locale);
        return trace.name() + " [" + xLab + ", " + yLab + "]: " + zStr;
    }

    /// Finds the histogram bin index containing {@code hoverX}, or {@code -1}.
    static int hitHistogramBin(HistogramTrace trace, double hoverX) {
        int bins = trace.binCount();
        for (int b = 0; b < bins; b++) {
            double left = trace.binLeft(b);
            double right = trace.binRight(b);
            if (hoverX >= left && (hoverX < right || (b == bins - 1 && hoverX <= right))) {
                return b;
            }
        }
        return -1;
    }

    /// Formats a tooltip row string for one histogram bin.
    static String formatHistogramTooltip(HistogramTrace trace, int bin, Locale locale) {
        double left = trace.binLeft(bin);
        double right = trace.binRight(bin);
        double val = trace.binValue(bin);
        String valFmt = trace.normalization() == HistogramNorm.COUNT
                ? String.format(locale, "%.0f", val)
                : String.format(locale, "%.3f", val);
        return String.format(locale, "%s [%.2f, %.2f): %s", trace.name(), left, right, valFmt);
    }

    /// Formats a tooltip row string for one box summary group.
    static String formatBoxTooltip(BoxPlotTrace trace, BoxSummary s, Locale locale) {
        String base = String.format(locale, "%s (%s): Max %.2f Q3 %.2f Med %.2f Q1 %.2f Min %.2f",
                trace.name(), s.label(), s.whiskerHigh(), s.q3(), s.median(), s.q1(), s.whiskerLow());
        return s.outliers().length > 0 ? base + " [" + s.outliers().length + " outliers]" : base;
    }

    /// Returns the bar rectangle width for the ColorBar strip placed on the right margin.
    static Rect colorBarRect(Rect plotRect, float rightReserveOffset) {
        return new Rect(plotRect.maxX() + rightReserveOffset + 10f, plotRect.y(),
                COLOR_BAR_WIDTH, plotRect.height());
    }

    /// Computes half cell width/height around index {@code i} along a coordinate center array.
    private static double cellHalfExtent(DoubleColumn centers, int i) {
        int n = centers.size();
        if (n <= 1) return 0.5;
        if (i == 0) return Math.abs(centers.get(1) - centers.get(0)) * 0.5;
        if (i == n - 1) return Math.abs(centers.get(n - 1) - centers.get(n - 2)) * 0.5;
        double left = Math.abs(centers.get(i) - centers.get(i - 1)) * 0.5;
        double right = Math.abs(centers.get(i + 1) - centers.get(i)) * 0.5;
        return Math.min(left, right);
    }

    /// Finds the nearest center index along an ascending or unsorted center column.
    private static int nearestCenterIndex(DoubleColumn centers, double target) {
        if (centers.isEmpty()) return -1;
        if (centers.isMonotonicIncreasing()) return centers.nearestIndex(target);
        int best = -1;
        double bestDist = Double.POSITIVE_INFINITY;
        for (int i = 0; i < centers.size(); i++) {
            double v = centers.get(i);
            if (!Double.isFinite(v)) continue;
            double d = Math.abs(v - target);
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }

    /// Picks white or near-black ink for maximum luminance contrast over {@code background}.
    static Color contrastInk(Color background) {
        Color lin = background.toLinearSrgb();
        double luminance = 0.2126 * lin.c0() + 0.7152 * lin.c1() + 0.0722 * lin.c2();
        return luminance > 0.36 ? Color.argb8(0xff0f172a) : Color.WHITE;
    }
}
