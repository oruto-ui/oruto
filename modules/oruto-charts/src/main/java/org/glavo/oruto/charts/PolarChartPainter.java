package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.charts.scale.LinearScale;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.widgets.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.trace.MarkerShape;
import org.glavo.oruto.text.TextLayoutResult;

/// Paints radial plots and pie or donut sectors for live and exported charts.
@NotNullByDefault
final class PolarChartPainter {
    /// No instances.
    private PolarChartPainter() {}

    /// Outer chart inset in logical pixels.
    private static final float PAD = 12f;

    /// Paints radial traces and records spoke hit geometry.
    static PolarResult renderInto(Canvas canvas, PolarChartModel model, Rect area, Theme theme,
                                           FontFallbackChain fonts, Locale locale,
                                           Set<String> hidden, @Nullable Integer hoveredSpoke,
                                           boolean showExport) {
        float w = area.width(), h = area.height();
        var palette = theme.palette();
        var engine = ChartChrome.textEngine();
        var card = RoundedRect.of(0f, 0f, w, h, 8f);
        canvas.fillRoundedRect(card, Brush.solid(palette.surface()));
        canvas.strokeRoundedRect(card, 1f, Brush.solid(palette.borderSubtle()));

        float top = PAD;
        if (!model.title().isEmpty()) {
            var tl = ChartRenderer.shapeText(engine, fonts, model.title(), 14.5f, palette.textPrimary());
            canvas.drawGlyphRuns(tl.glyphRuns(), PAD, top, Brush.solid(palette.textPrimary()));
            top += tl.extent().height() + 2f;
        }
        if (!model.subtitle().isEmpty()) {
            var sl = ChartRenderer.shapeText(engine, fonts, model.subtitle(), 11.5f, palette.textSecondary());
            canvas.drawGlyphRuns(sl.glyphRuns(), PAD, top, Brush.solid(palette.textSecondary()));
            top += sl.extent().height() + 4f;
        }

        @Nullable Rect exportBtn = showExport ? ChartChrome.paintExportPdfButton(canvas, w, PAD, palette) : null;

        var legends = new ArrayList<LegendHit>(model.traces().size());
        float legendRightReserve = 0f;
        float legendBottomReserve = 0f;
        if (model.legendPosition() == LegendPosition.TOP && !model.traces().isEmpty()) {
            float lx = PAD;
            for (int i = 0; i < model.traces().size(); i++) {
                var t = model.traces().get(i);
                if (!t.showInLegend()) continue;
                boolean isHidden = hidden.contains(t.id());
                Color col = model.colorOf(i);
                var tl = ChartRenderer.shapeText(engine, fonts, t.name(), 11f,
                        isHidden ? palette.textDisabled() : palette.textSecondary());
                float iw = tl.extent().width() + 26f;
                if (lx > PAD && lx + iw > w - PAD - (showExport ? 32f : 0f)) { lx = PAD; top += 20f; }
                var rect = new Rect(lx, top, iw - 6f, 18f);
                canvas.fillRoundedRect(RoundedRect.of(rect.x(), rect.centerY() - 4f, 10f, 8f, 2f),
                        Brush.solid(isHidden ? ChartChrome.withAlpha(col, 0.25f) : col));
                canvas.drawGlyphRuns(tl.glyphRuns(), rect.x() + 14f, rect.centerY() - tl.extent().height() * 0.5f,
                        Brush.solid(isHidden ? palette.textDisabled() : palette.textSecondary()));
                legends.add(new LegendHit(t.id(), rect));
                lx += iw;
            }
            top += 22f;
        } else if (model.legendPosition() == LegendPosition.RIGHT && !model.traces().isEmpty()) {
            float maxLW = 80f;
            for (var t : model.traces()) {
                if (!t.showInLegend()) continue;
                var tl = ChartRenderer.shapeText(engine, fonts, t.name(), 11f, palette.textSecondary());
                maxLW = Math.max(maxLW, tl.extent().width() + 28f);
            }
            legendRightReserve = Math.min(w * 0.36f, maxLW + 12f);
        } else if (model.legendPosition() == LegendPosition.BOTTOM && !model.traces().isEmpty()) {
            float lx = PAD;
            int rows = 1;
            for (var t : model.traces()) {
                if (!t.showInLegend()) continue;
                var tl = ChartRenderer.shapeText(engine, fonts, t.name(), 11f, palette.textSecondary());
                float iw = tl.extent().width() + 26f;
                if (lx > PAD && lx + iw > w - PAD) { lx = PAD; rows++; }
                lx += iw;
            }
            legendBottomReserve = rows * 20f + 4f;
        }

        int spokeCount = model.categories() != null ? model.categories().size() : 6;
        if (model.categories() == null) {
            for (var t : model.traces()) spokeCount = Math.max(spokeCount, t.values().size());
        }
        spokeCount = Math.max(3, spokeCount);

        double maxR = 0.0;
        for (var t : model.traces()) {
            if (hidden.contains(t.id())) continue;
            if (t.values().finiteCount() > 0) maxR = Math.max(maxR, t.values().max());
        }
        AxisRange rRange = model.radialRange() != null ? model.radialRange()
                : AxisRange.safe(0.0, maxR > 0.0 ? maxR : 1.0);

        float plotAvailW = Math.max(40f, w - PAD * 2f - legendRightReserve);
        float plotAvailH = Math.max(40f, h - top - PAD - legendBottomReserve);
        float cx = PAD + plotAvailW * 0.5f;
        float cy = top + plotAvailH * 0.5f;
        float labelMargin = model.categories() != null ? 44f : 22f;
        float radius = Math.max(20f, Math.min(plotAvailW - labelMargin * 2f, plotAvailH - labelMargin * 2f) * 0.5f);
        double startRad = Math.toRadians(model.startAngleDegrees());
        double stepRad = (Math.PI * 2.0) / spokeCount;

        // Concentric grid rings.
        var gridStroke = Stroke.width(1f);
        var gridBrush = Brush.solid(ChartChrome.withAlpha(palette.borderSubtle(), 0.9f));
        for (int ring = 1; ring <= model.radialTickCount(); ring++) {
            float rr = radius * ((float) ring / model.radialTickCount());
            if (model.gridStyle() == PolarGridStyle.CIRCLE) {
                canvas.strokeCircle(cx, cy, rr, 1f, gridBrush);
            } else {
                var poly = Path.builder();
                for (int s = 0; s < spokeCount; s++) {
                    double a = startRad + s * stepRad;
                    float px = cx + (float) Math.cos(a) * rr;
                    float py = cy + (float) Math.sin(a) * rr;
                    if (s == 0) poly.moveTo(px, py); else poly.lineTo(px, py);
                }
                poly.closePath();
                canvas.strokePath(poly.build(), gridStroke, gridBrush);
            }
            double rv = rRange.min() + rRange.span() * ((double) ring / model.radialTickCount());
            var tl = ChartRenderer.shapeText(engine, fonts, LinearScale.formatCompact(rv, rRange.span() / 4.0, locale),
                    9.5f, palette.textSecondary());
            canvas.drawGlyphRuns(tl.glyphRuns(), cx + 4f, cy - rr - tl.extent().height() * 0.5f,
                    Brush.solid(palette.textSecondary()));
        }

        // Radial spokes & category labels.
        for (int s = 0; s < spokeCount; s++) {
            double a = startRad + s * stepRad;
            float sx = cx + (float) Math.cos(a) * radius;
            float sy = cy + (float) Math.sin(a) * radius;
            boolean active = hoveredSpoke != null && hoveredSpoke == s;
            var sp = Path.builder();
            sp.moveTo(cx, cy);
            sp.lineTo(sx, sy);
            canvas.strokePath(sp.build(), Stroke.width(active ? 1.8f : 1f),
                    Brush.solid(active ? palette.accent() : ChartChrome.withAlpha(palette.border(), 0.7f)));
            if (model.categories() != null && s < model.categories().size()) {
                String label = model.categories().label(s);
                var tl = ChartRenderer.shapeText(engine, fonts, label, 10.5f,
                        active ? palette.textPrimary() : palette.textSecondary());
                float lx = cx + (float) Math.cos(a) * (radius + 14f);
                float ly = cy + (float) Math.sin(a) * (radius + 14f);
                float cos = (float) Math.cos(a);
                float dx = cos > 0.25f ? 0f : (cos < -0.25f ? -tl.extent().width() : -tl.extent().width() * 0.5f);
                canvas.drawGlyphRuns(tl.glyphRuns(), lx + dx, ly - tl.extent().height() * 0.5f,
                        Brush.solid(active ? palette.textPrimary() : palette.textSecondary()));
            }
        }

        // Traces.
        for (int i = 0; i < model.traces().size(); i++) {
            var trace = model.traces().get(i);
            if (hidden.contains(trace.id())) continue;
            int n = trace.values().size();
            if (n == 0) continue;
            Color col = model.colorOf(i);
            var pb = Path.builder();
            boolean inSeg = false;
            boolean anyPoint = false;
            boolean sawGap = false;
            var pts = new ArrayList<Point>(n);
            for (int k = 0; k < n; k++) {
                double rv = trace.values().get(k);
                double thetaDeg = trace.thetaDegrees() != null && k < trace.thetaDegrees().size()
                        ? trace.thetaDegrees().get(k) : Double.NaN;
                if (!Double.isFinite(rv) || (trace.thetaDegrees() != null && k < trace.thetaDegrees().size() && !Double.isFinite(thetaDeg))) {
                    inSeg = false;
                    sawGap = true;
                    continue;
                }
                double t = Math.clamp((rv - rRange.min()) / rRange.span(), 0.0, 1.2);
                double a = trace.thetaDegrees() != null && k < trace.thetaDegrees().size()
                        ? startRad + Math.toRadians(thetaDeg)
                        : (startRad + k * stepRad);
                float px = cx + (float) (Math.cos(a) * radius * t);
                float py = cy + (float) (Math.sin(a) * radius * t);
                pts.add(new Point(px, py));
                if (!inSeg) {
                    pb.moveTo(px, py);
                    inSeg = true;
                    anyPoint = true;
                } else {
                    pb.lineTo(px, py);
                }
            }
            if (!anyPoint) continue;
            if (trace.closed() && !sawGap) pb.closePath();
            var path = pb.build();
            if (trace.closed() && !sawGap && trace.fillAlpha() > 0f) {
                canvas.fillPath(path, FillRule.NON_ZERO, Brush.solid(ChartChrome.withAlpha(col, trace.opacity() * trace.fillAlpha())));
            }
            canvas.strokePath(path, Stroke.width(trace.lineWidth()).capRound().joinRound(),
                    Brush.solid(ChartChrome.withAlpha(col, trace.opacity())));
            if (trace.markerShape() != MarkerShape.NONE && trace.markerSize() > 0f) {
                float mr = trace.markerSize() * 0.5f;
                var mFill = Brush.solid(ChartChrome.withAlpha(col, trace.opacity()));
                var mOutline = Brush.solid(palette.surface());
                for (var pt : pts) {
                    paintPolarMarker(canvas, trace.markerShape(), pt.x(), pt.y(), mr, mFill, mOutline);
                }
            }
        }

        // Interactive legend for RIGHT or BOTTOM placement.
        if (legendRightReserve > 0f) {
            float lx = w - PAD - legendRightReserve + 8f;
            float ly = top + 6f;
            for (int i = 0; i < model.traces().size(); i++) {
                var t = model.traces().get(i);
                if (!t.showInLegend()) continue;
                boolean isHidden = hidden.contains(t.id());
                Color col = model.colorOf(i);
                Color ink = isHidden ? palette.textDisabled() : palette.textSecondary();
                var tl = ChartRenderer.shapeText(engine, fonts, t.name(), 11f, ink);
                float rh = Math.max(18f, tl.extent().height() + 4f);
                var rect = new Rect(lx, ly, legendRightReserve - 10f, rh);
                canvas.fillRoundedRect(RoundedRect.of(rect.x(), rect.centerY() - 4f, 10f, 8f, 2f),
                        Brush.solid(isHidden ? ChartChrome.withAlpha(col, 0.25f) : col));
                canvas.drawGlyphRuns(tl.glyphRuns(), rect.x() + 14f, rect.centerY() - tl.extent().height() * 0.5f,
                        Brush.solid(ink));
                legends.add(new LegendHit(t.id(), rect));
                ly += rh + 2f;
            }
        } else if (legendBottomReserve > 0f) {
            float lx = PAD;
            float ly = h - PAD - legendBottomReserve + 4f;
            for (int i = 0; i < model.traces().size(); i++) {
                var t = model.traces().get(i);
                if (!t.showInLegend()) continue;
                boolean isHidden = hidden.contains(t.id());
                Color col = model.colorOf(i);
                Color ink = isHidden ? palette.textDisabled() : palette.textSecondary();
                var tl = ChartRenderer.shapeText(engine, fonts, t.name(), 11f, ink);
                float iw = tl.extent().width() + 26f;
                if (lx > PAD && lx + iw > w - PAD) { lx = PAD; ly += 20f; }
                var rect = new Rect(lx, ly, iw - 6f, 18f);
                canvas.fillRoundedRect(RoundedRect.of(rect.x(), rect.centerY() - 4f, 10f, 8f, 2f),
                        Brush.solid(isHidden ? ChartChrome.withAlpha(col, 0.25f) : col));
                canvas.drawGlyphRuns(tl.glyphRuns(), rect.x() + 14f, rect.centerY() - tl.extent().height() * 0.5f,
                        Brush.solid(ink));
                legends.add(new LegendHit(t.id(), rect));
                lx += iw;
            }
        }

        // Unified spoke hover tooltip.
        if (hoveredSpoke != null && hoveredSpoke >= 0 && hoveredSpoke < spokeCount) {
            int sp = hoveredSpoke;
            String header = model.categories() != null && sp < model.categories().size()
                    ? model.categories().label(sp) : ("Axis " + sp);
            var hl = ChartRenderer.shapeText(engine, fonts, header, 11f, palette.textPrimary());
            var rows = new ArrayList<TextLayoutResult>();
            var cols = new ArrayList<Color>();
            float maxW = hl.extent().width();
            for (int i = 0; i < model.traces().size(); i++) {
                var t = model.traces().get(i);
                if (hidden.contains(t.id()) || sp >= t.values().size()) continue;
                double v = t.values().get(sp);
                if (!Double.isFinite(v)) continue;
                var tl = ChartRenderer.shapeText(engine, fonts,
                        t.name() + ": " + LinearScale.formatCompact(v, rRange.span() / 10.0, locale),
                        10.5f, palette.textSecondary());
                rows.add(tl);
                cols.add(model.colorOf(i));
                maxW = Math.max(maxW, tl.extent().width() + 14f);
            }
            if (!rows.isEmpty()) {
                float cw = maxW + 20f;
                float ch = hl.extent().height() + 16f + rows.size() * 16f;
                float tx = Math.clamp(cx + radius * 0.35f, 6f, Math.max(6f, w - cw - 6f));
                float ty = Math.clamp(top + 8f, 6f, Math.max(6f, h - ch - 6f));
                var box = RoundedRect.of(tx, ty, cw, ch, 6f);
                ChartChrome.paintTooltipBox(canvas, box, palette);
                float ry = ty + 7f;
                canvas.drawGlyphRuns(hl.glyphRuns(), tx + 10f, ry, Brush.solid(palette.textPrimary()));
                ry += hl.extent().height() + 5f;
                for (int i = 0; i < rows.size(); i++) {
                    canvas.fillCircle(tx + 14f, ry + 6f, 3f, Brush.solid(cols.get(i)));
                    canvas.drawGlyphRuns(rows.get(i).glyphRuns(), tx + 22f, ry, Brush.solid(palette.textSecondary()));
                    ry += 16f;
                }
            }
        }

        return new PolarResult(legends, exportBtn, cx, cy, radius, spokeCount, startRad);
    }

    /// Draws a polar trace vertex marker honoring {@link MarkerShape}.
    private static void paintPolarMarker(Canvas canvas, MarkerShape shape, float cx, float cy, float r,
                                         Brush fill, Brush outline) {
        switch (shape) {
            case NONE -> {}
            case CIRCLE -> {
                canvas.fillCircle(cx, cy, r, fill);
                canvas.strokeCircle(cx, cy, r, 1f, outline);
            }
            case SQUARE -> {
                var rr = RoundedRect.of(cx - r, cy - r, r * 2f, r * 2f, 0f);
                canvas.fillRect(new Rect(cx - r, cy - r, r * 2f, r * 2f), fill);
                canvas.strokeRoundedRect(rr, 1f, outline);
            }
            case DIAMOND -> {
                var p = Path.builder();
                p.moveTo(cx, cy - r); p.lineTo(cx + r, cy); p.lineTo(cx, cy + r); p.lineTo(cx - r, cy); p.closePath();
                var path = p.build();
                canvas.fillPath(path, FillRule.NON_ZERO, fill);
                canvas.strokePath(path, Stroke.width(1f), outline);
            }
            case TRIANGLE_UP -> {
                var p = Path.builder();
                p.moveTo(cx, cy - r); p.lineTo(cx + r * 0.95f, cy + r * 0.85f); p.lineTo(cx - r * 0.95f, cy + r * 0.85f); p.closePath();
                var path = p.build();
                canvas.fillPath(path, FillRule.NON_ZERO, fill);
                canvas.strokePath(path, Stroke.width(1f), outline);
            }
            case CROSS -> {
                var p = Path.builder();
                p.moveTo(cx - r, cy); p.lineTo(cx + r, cy);
                p.moveTo(cx, cy - r); p.lineTo(cx, cy + r);
                canvas.strokePath(p.build(), Stroke.width(Math.max(1.4f, r * 0.4f)).capRound(), fill);
            }
            case RING -> canvas.strokeCircle(cx, cy, r, Math.max(1.5f, r * 0.45f), fill);
        }
    }

    /// Interactive legend bounds.
    @NotNullByDefault
    record LegendHit(String id, Rect bounds) {}
    /// Spoke geometry for pointer feedback.
    @NotNullByDefault
    record PolarResult(List<LegendHit> legends, @Nullable Rect exportBtn,
                                float cx, float cy, float radius, int spokeCount, double startRad) {}

    /// Paints pie and donut slices and records their hit arcs.
    static PieResult renderInto(Canvas canvas, PieChartModel model, Rect area, Theme theme,
                                           FontFallbackChain fonts, Locale locale,
                                           Set<String> hidden, @Nullable String selectedId,
                                           @Nullable String hoveredId, boolean showExport) {
        float w = area.width(), h = area.height();
        var palette = theme.palette();
        var engine = ChartChrome.textEngine();
        var card = RoundedRect.of(0f, 0f, w, h, 8f);
        canvas.fillRoundedRect(card, Brush.solid(palette.surface()));
        canvas.strokeRoundedRect(card, 1f, Brush.solid(palette.borderSubtle()));

        float top = PAD;
        if (!model.title().isEmpty()) {
            var tl = ChartRenderer.shapeText(engine, fonts, model.title(), 14.5f, palette.textPrimary());
            canvas.drawGlyphRuns(tl.glyphRuns(), PAD, top, Brush.solid(palette.textPrimary()));
            top += tl.extent().height() + 2f;
        }
        if (!model.subtitle().isEmpty()) {
            var sl = ChartRenderer.shapeText(engine, fonts, model.subtitle(), 11.5f, palette.textSecondary());
            canvas.drawGlyphRuns(sl.glyphRuns(), PAD, top, Brush.solid(palette.textSecondary()));
            top += sl.extent().height() + 4f;
        }

        @Nullable Rect exportBtn = showExport ? ChartChrome.paintExportPdfButton(canvas, w, PAD, palette) : null;

        double total = 0.0;
        for (var slice : model.slices()) {
            if (!hidden.contains(slice.id())) total += slice.value();
        }

        // Reserve legend area for RIGHT, TOP, or BOTTOM positions.
        float legendReserve = 0f;
        float bottomReserve = 0f;
        var legends = new ArrayList<LegendHit>(model.slices().size());
        if (model.legendPosition() == LegendPosition.RIGHT && !model.slices().isEmpty()) {
            float maxLW = 80f;
            for (var s : model.slices()) {
                var tl = ChartRenderer.shapeText(engine, fonts, s.label(), 11f, palette.textSecondary());
                maxLW = Math.max(maxLW, tl.extent().width() + 30f);
            }
            legendReserve = Math.min(w * 0.42f, maxLW + 12f);
        } else if (model.legendPosition() == LegendPosition.TOP && !model.slices().isEmpty()) {
            float lx = PAD;
            float maxX = w - PAD - (showExport ? 32f : 0f);
            for (int i = 0; i < model.slices().size(); i++) {
                var s = model.slices().get(i);
                boolean isHidden = hidden.contains(s.id());
                Color col = model.colorOf(i);
                Color ink = isHidden ? palette.textDisabled() : palette.textSecondary();
                var tl = ChartRenderer.shapeText(engine, fonts, s.label(), 11f, ink);
                float iw = tl.extent().width() + 26f;
                if (lx > PAD && lx + iw > maxX) {
                    lx = PAD;
                    top += 20f;
                }
                var rect = new Rect(lx, top, iw - 6f, 18f);
                canvas.fillRoundedRect(RoundedRect.of(rect.x(), rect.centerY() - 4f, 10f, 8f, 2f),
                        Brush.solid(isHidden ? ChartChrome.withAlpha(col, 0.25f) : col));
                canvas.drawGlyphRuns(tl.glyphRuns(), rect.x() + 14f, rect.centerY() - tl.extent().height() * 0.5f,
                        Brush.solid(ink));
                legends.add(new LegendHit(s.id(), rect));
                lx += iw;
            }
            top += 22f;
        } else if (model.legendPosition() == LegendPosition.BOTTOM && !model.slices().isEmpty()) {
            float rowW = w - PAD * 2f;
            float lx = PAD;
            int rows = 1;
            for (var s : model.slices()) {
                var tl = ChartRenderer.shapeText(engine, fonts, s.label(), 11f, palette.textSecondary());
                float iw = tl.extent().width() + 26f;
                if (lx > PAD && lx + iw > PAD + rowW) {
                    lx = PAD;
                    rows++;
                }
                lx += iw;
            }
            bottomReserve = rows * 20f + 4f;
        }

        float availW = Math.max(40f, w - PAD * 2f - legendReserve);
        float availH = Math.max(40f, h - top - PAD - bottomReserve);
        float outerR = Math.max(16f, Math.min(availW, availH) * 0.44f - Math.max(model.pullOnHover(), model.pullOnSelect()));
        float innerR = outerR * model.holeRatio();
        float cx = PAD + availW * 0.5f;
        float cy = top + availH * 0.5f;

        var arcs = new ArrayList<SliceArc>(model.slices().size());
        if (total > 0.0) {
            double cursorRad = Math.toRadians(model.startAngleDegrees());
            double padRad = Math.toRadians(model.padAngleDegrees());
            int visibleCount = 0;
            for (var s : model.slices()) {
                if (!hidden.contains(s.id()) && s.value() > 0.0) visibleCount++;
            }
            double effectivePad = visibleCount > 1 ? padRad : 0.0;

            for (int i = 0; i < model.slices().size(); i++) {
                var s = model.slices().get(i);
                if (hidden.contains(s.id()) || s.value() <= 0.0) continue;
                double sweep = (s.value() / total) * (Math.PI * 2.0);
                double a0 = cursorRad + effectivePad * 0.5;
                double a1 = cursorRad + sweep - effectivePad * 0.5;
                if (a1 < a0) { a0 = cursorRad; a1 = cursorRad + sweep; }
                double mid = (a0 + a1) * 0.5;
                float pull = s.id().equals(selectedId) ? model.pullOnSelect()
                        : (s.id().equals(hoveredId) ? model.pullOnHover() : 0f);
                float scx = cx + (float) Math.cos(mid) * pull;
                float scy = cy + (float) Math.sin(mid) * pull;
                Color col = model.colorOf(i);
                Path wedge = buildWedgePath(scx, scy, outerR, innerR, a0, a1);
                canvas.fillPath(wedge, FillRule.NON_ZERO, Brush.solid(col));
                if (s.id().equals(selectedId) || s.id().equals(hoveredId)) {
                    canvas.strokePath(wedge, Stroke.width(1.6f), Brush.solid(palette.surface()));
                }

                double pct = (s.value() / total) * 100.0;
                arcs.add(new SliceArc(s, col, cursorRad, cursorRad + sweep, pct, scx, scy, mid));

                if (model.showLabels() && sweep >= 0.35 && outerR >= 44f) {
                    float lr = innerR > 0f ? (innerR + outerR) * 0.5f : outerR * 0.64f;
                    String text = String.format(locale, "%.0f%%", pct);
                    Color ink = StatisticalSeriesPainter.contrastInk(col);
                    var tl = ChartRenderer.shapeText(engine, fonts, text, 10.5f, ink);
                    canvas.drawGlyphRuns(tl.glyphRuns(),
                            scx + (float) Math.cos(mid) * lr - tl.extent().width() * 0.5f,
                            scy + (float) Math.sin(mid) * lr - tl.extent().height() * 0.5f,
                            Brush.solid(ink));
                }
                cursorRad += sweep;
            }
        }

        // Donut center titles.
        if (innerR > 22f && (!model.centerTitle().isEmpty() || !model.centerSubtitle().isEmpty())) {
            var ct = model.centerTitle().isEmpty() ? null
                    : ChartRenderer.shapeText(engine, fonts, model.centerTitle(), 14f, palette.textPrimary());
            var cs = model.centerSubtitle().isEmpty() ? null
                    : ChartRenderer.shapeText(engine, fonts, model.centerSubtitle(), 10.5f, palette.textSecondary());
            float totalH = (ct != null ? ct.extent().height() : 0f)
                    + (cs != null ? cs.extent().height() : 0f) + (ct != null && cs != null ? 2f : 0f);
            float y = cy - totalH * 0.5f;
            if (ct != null) {
                canvas.drawGlyphRuns(ct.glyphRuns(), cx - ct.extent().width() * 0.5f, y, Brush.solid(palette.textPrimary()));
                y += ct.extent().height() + 2f;
            }
            if (cs != null) {
                canvas.drawGlyphRuns(cs.glyphRuns(), cx - cs.extent().width() * 0.5f, y, Brush.solid(palette.textSecondary()));
            }
        }

        // Interactive legend (RIGHT or BOTTOM).
        if (legendReserve > 0f) {
            float lx = w - PAD - legendReserve + 8f;
            float ly = top + 6f;
            for (int i = 0; i < model.slices().size(); i++) {
                var s = model.slices().get(i);
                boolean isHidden = hidden.contains(s.id());
                Color col = model.colorOf(i);
                Color swatch = isHidden ? ChartChrome.withAlpha(col, 0.25f) : col;
                Color ink = isHidden ? palette.textDisabled() : palette.textSecondary();
                var tl = ChartRenderer.shapeText(engine, fonts, s.label(), 11f, ink);
                float rh = Math.max(18f, tl.extent().height() + 4f);
                var rect = new Rect(lx, ly, legendReserve - 10f, rh);
                canvas.fillRoundedRect(RoundedRect.of(rect.x(), rect.centerY() - 4f, 10f, 8f, 2f), Brush.solid(swatch));
                canvas.drawGlyphRuns(tl.glyphRuns(), rect.x() + 15f, rect.centerY() - tl.extent().height() * 0.5f, Brush.solid(ink));
                legends.add(new LegendHit(s.id(), rect));
                ly += rh + 2f;
            }
        } else if (bottomReserve > 0f) {
            float lx = PAD;
            float ly = h - PAD - bottomReserve + 4f;
            for (int i = 0; i < model.slices().size(); i++) {
                var s = model.slices().get(i);
                boolean isHidden = hidden.contains(s.id());
                Color col = model.colorOf(i);
                Color swatch = isHidden ? ChartChrome.withAlpha(col, 0.25f) : col;
                Color ink = isHidden ? palette.textDisabled() : palette.textSecondary();
                var tl = ChartRenderer.shapeText(engine, fonts, s.label(), 11f, ink);
                float iw = tl.extent().width() + 26f;
                if (lx > PAD && lx + iw > w - PAD) {
                    lx = PAD;
                    ly += 20f;
                }
                var rect = new Rect(lx, ly, iw - 6f, 18f);
                canvas.fillRoundedRect(RoundedRect.of(rect.x(), rect.centerY() - 4f, 10f, 8f, 2f), Brush.solid(swatch));
                canvas.drawGlyphRuns(tl.glyphRuns(), rect.x() + 14f, rect.centerY() - tl.extent().height() * 0.5f, Brush.solid(ink));
                legends.add(new LegendHit(s.id(), rect));
                lx += iw;
            }
        }

        // Hover tooltip.
        if (hoveredId != null) {
            for (var arc : arcs) {
                if (!arc.slice.id().equals(hoveredId)) continue;
                String valStr = model.valueFormatter() != null ? model.valueFormatter().apply(arc.slice.value())
                        : LinearScale.formatCompact(arc.slice.value(), arc.slice.value(), locale);
                String text = String.format(locale, "%s: %s (%.1f%%)", arc.slice.label(), valStr, arc.pct);
                var tl = ChartRenderer.shapeText(engine, fonts, text, 11f, palette.textPrimary());
                float cw = tl.extent().width() + 20f;
                float ch = tl.extent().height() + 12f;
                float tx = Math.clamp(arc.cx + (float) Math.cos(arc.midAngle) * outerR * 0.6f, 6f, Math.max(6f, w - cw - 6f));
                float ty = Math.clamp(arc.cy + (float) Math.sin(arc.midAngle) * outerR * 0.6f - ch - 4f, 6f, Math.max(6f, h - ch - 6f));
                var box = RoundedRect.of(tx, ty, cw, ch, 6f);
                ChartChrome.paintTooltipBox(canvas, box, palette);
                canvas.drawGlyphRuns(tl.glyphRuns(), tx + 10f, ty + 6f, Brush.solid(palette.textPrimary()));
                break;
            }
        }

        return new PieResult(arcs, legends, exportBtn, cx, cy, outerR, innerR);
    }

    /// Builds a closed pie wedge or annular donut sector path using exact cubic Bézier arc segments ({@code <= 90°}).
    static Path buildWedgePath(float cx, float cy, float outerR, float innerR, double a0, double a1) {
        var p = Path.builder();
        double sweep = a1 - a0;
        if (sweep <= 1e-6) return p.build();
        int segs = Math.max(1, (int) Math.ceil(Math.abs(sweep) / (Math.PI * 0.5)));
        double step = sweep / segs;
        double k = (4.0 / 3.0) * Math.tan(step * 0.25);

        p.moveTo(cx + (float) Math.cos(a0) * outerR, cy + (float) Math.sin(a0) * outerR);
        double ang = a0;
        for (int i = 0; i < segs; i++) {
            double next = ang + step;
            double cos0 = Math.cos(ang), sin0 = Math.sin(ang);
            double cos1 = Math.cos(next), sin1 = Math.sin(next);
            p.cubicTo(
                    cx + (float) ((cos0 - k * sin0) * outerR), cy + (float) ((sin0 + k * cos0) * outerR),
                    cx + (float) ((cos1 + k * sin1) * outerR), cy + (float) ((sin1 - k * cos1) * outerR),
                    cx + (float) (cos1 * outerR), cy + (float) (sin1 * outerR));
            ang = next;
        }
        if (innerR > 0.5f) {
            p.lineTo(cx + (float) Math.cos(a1) * innerR, cy + (float) Math.sin(a1) * innerR);
            ang = a1;
            for (int i = 0; i < segs; i++) {
                double next = ang - step;
                double cos0 = Math.cos(ang), sin0 = Math.sin(ang);
                double cos1 = Math.cos(next), sin1 = Math.sin(next);
                p.cubicTo(
                        cx + (float) ((cos0 + k * sin0) * innerR), cy + (float) ((sin0 - k * cos0) * innerR),
                        cx + (float) ((cos1 - k * sin1) * innerR), cy + (float) ((sin1 + k * cos1) * innerR),
                        cx + (float) (cos1 * innerR), cy + (float) (sin1 * innerR));
                ang = next;
            }
        } else {
            p.lineTo(cx, cy);
        }
        p.closePath();
        return p.build();
    }

    /// Angular extent of a visible slice.
    @NotNullByDefault
    record SliceArc(PieSlice slice, Color color, double startRad, double endRad,
                            double pct, float cx, float cy, double midAngle) {}
    /// Slice geometry for pointer feedback.
    @NotNullByDefault
    record PieResult(List<SliceArc> arcs, List<LegendHit> legends, @Nullable Rect exportBtn,
                                float cx, float cy, float outerR, float innerR) {}
}
