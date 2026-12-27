package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.LinearScale;
import org.glavo.oruto.charts.trace.MarkerShape;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.theme.Theme;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Interactive vector Radar / Polar chart with polygon or circle grids, spoke hover highlight,
/// unified multi-series tooltip, legend toggle/isolate, and {@code :oruto-print} PDF export.
@NotNullByDefault
public final class PolarChart extends Widget implements OverlayPainter {
    private static final float PAD = 12f;

    private final ReadableSignal<PolarChartModel> modelSource;
    private final Signal<@Unmodifiable Set<String>> hiddenIds;
    private final Signal<@Nullable Integer> hoveredSpoke = Signal.of(null);
    private @Nullable Consumer<Scene> pdfExporter;

    private List<LegendHit> lastLegends = List.of();
    private @Nullable Rect lastExportBtn;
    private float lastCx, lastCy, lastRadius;
    private int lastSpokeCount;
    private double lastStartRad;
    private final ChartChrome.LegendClickState legendClicks = new ChartChrome.LegendClickState();

    private PolarChart(ReadableSignal<PolarChartModel> source) {
        this.modelSource = Objects.requireNonNull(source, "source");
        var initialHidden = new LinkedHashSet<String>();
        for (var t : source.peek().traces()) {
            if (!t.initiallyVisible()) initialHidden.add(t.id());
        }
        this.hiddenIds = Signal.of(initialHidden.isEmpty() ? Set.of() : Set.copyOf(initialHidden));
        focusable(false);
        style(s -> s.cursor(CursorShape.CROSSHAIR));
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
    }

    public static PolarChart of(PolarChartModel model) {
        return new PolarChart(Signal.of(Objects.requireNonNull(model, "model")));
    }

    public static PolarChart controlled(ReadableSignal<PolarChartModel> model) {
        return new PolarChart(Objects.requireNonNull(model, "model"));
    }

    public PolarChart onExportPdf(@Nullable Consumer<Scene> exporter) {
        this.pdfExporter = exporter;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    public @Unmodifiable Set<String> hiddenTraceIds() {
        return hiddenIds.peek();
    }

    /// Captures a clean vector {@link Scene} snapshot suitable for {@code :oruto-print}.
    public Scene snapshotScene(Size logicalSize) {
        var env = environment();
        var theme = Theme.from(env);
        var fonts = env.get(TextWidget.FONTS);
        var locale = env.get(Environment.LOCALE);
        var dl = DisplayList.record(c -> renderInto(c, modelSource.peek(),
                new Rect(0f, 0f, logicalSize.width(), logicalSize.height()),
                theme, fonts, locale, hiddenIds.peek(), null, false));
        return Scene.of(0L, logicalSize, 1f, theme.palette().surface(), new DisplayListNode(1L, Point.ZERO, dl));
    }

    @Override protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            modelSource.get();
            Theme.from(environment());
            hiddenIds.get();
            hoveredSpoke.get();
        });
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 460f;
        float h = Float.isFinite(limits.maxHeight()) ? Math.min(340f, limits.maxHeight()) : 320f;
        var s = limits.constrain(new Size(w, h));
        return LayoutMetrics.of(s.width(), s.height());
    }

    @Override public void paintOverlay(Canvas canvas, Rect area) {
        var env = environment();
        var res = renderInto(canvas, modelSource.peek(), area, Theme.from(env),
                env.get(TextWidget.FONTS), env.get(Environment.LOCALE),
                hiddenIds.peek(), hoveredSpoke.peek(), pdfExporter != null);
        lastLegends = res.legends;
        lastExportBtn = res.exportBtn;
        lastCx = res.cx;
        lastCy = res.cy;
        lastRadius = res.radius;
        lastSpokeCount = res.spokeCount;
        lastStartRad = res.startRad;
    }

    private static RenderResult renderInto(Canvas canvas, PolarChartModel model, Rect area, Theme theme,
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

        return new RenderResult(legends, exportBtn, cx, cy, radius, spokeCount, startRad);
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

    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var bounds = ChartChrome.worldBounds(this, runtime().lastHitTestSnapshot());
        if (bounds == null) return;
        var e = cx.event();
        float lx = e.x() - bounds.x();
        float ly = e.y() - bounds.y();
        switch (e.action()) {
            case MOVE -> {
                float dist = (float) Math.hypot(lx - lastCx, ly - lastCy);
                if (dist > lastRadius + 30f || lastSpokeCount <= 0) {
                    hoveredSpoke.set(null);
                    return;
                }
                double ang = Math.atan2(ly - lastCy, lx - lastCx) - lastStartRad;
                double twoPi = Math.PI * 2.0;
                ang = ((ang % twoPi) + twoPi) % twoPi;
                double step = twoPi / lastSpokeCount;
                int idx = (int) Math.round(ang / step) % lastSpokeCount;
                if (!Objects.equals(idx, hoveredSpoke.peek())) {
                    hoveredSpoke.set(idx);
                }
            }
            case LEAVE -> hoveredSpoke.set(null);
            case DOWN -> {
                if (lastExportBtn != null && lastExportBtn.contains(lx, ly) && pdfExporter != null) {
                    pdfExporter.accept(snapshotScene(new Size(bounds.width(), bounds.height())));
                    cx.stopPropagation();
                    return;
                }
                for (var leg : lastLegends) {
                    if (leg.bounds.contains(lx, ly)) {
                        handleLegendClick(leg.id, e);
                        cx.stopPropagation();
                        return;
                    }
                }
            }
            default -> {}
        }
    }

    /// Ends any partial legend click sequence.
    @Override
    protected void onUnmount() {
        legendClicks.reset();
        super.onUnmount();
    }

    /// Toggles visibility or isolates an item on a second click.
    private void handleLegendClick(String traceId, PointerEvent event) {
        var model = modelSource.peek();
        var allIds = new ArrayList<String>(model.traces().size());
        for (var t : model.traces()) allIds.add(t.id());
        hiddenIds.set(legendClicks.onClick(traceId, event, hiddenIds.peek(), allIds));
        markDirty(DirtyDomain.PAINT);
    }

    @NotNullByDefault
    private record LegendHit(String id, Rect bounds) {}
    @NotNullByDefault
    private record RenderResult(List<LegendHit> legends, @Nullable Rect exportBtn,
                                float cx, float cy, float radius, int spokeCount, double startRad) {}
}
