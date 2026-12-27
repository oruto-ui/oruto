package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.scale.LinearScale;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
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
import org.glavo.oruto.widgets.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Interactive vector Pie / Donut chart supporting slice pull-out, dynamic percentage recalculation,
/// legend toggle/isolate, tooltip readouts, and direct {@code :oruto-print} PDF export.
@NotNullByDefault
public final class PieChart extends Widget implements OverlayPainter {
    private static final float PAD = 12f;

    private final ReadableSignal<PieChartModel> modelSource;
    private Signal<@Nullable String> selectedIdSignal = Signal.of(null);
    private @Nullable Consumer<@Nullable PieSlice> selectListener;
    private final Signal<@Unmodifiable Set<String>> hiddenIds = Signal.of(Set.of());
    private final Signal<@Nullable String> hoveredId = Signal.of(null);
    private @Nullable Consumer<Scene> pdfExporter;

    private List<SliceArc> lastArcs = List.of();
    private List<LegendHit> lastLegends = List.of();
    private @Nullable Rect lastExportBtn;
    private float lastCenterX, lastCenterY, lastOuterR, lastInnerR;
    private final ChartChrome.LegendClickState legendClicks = new ChartChrome.LegendClickState();

    private PieChart(ReadableSignal<PieChartModel> source) {
        this.modelSource = Objects.requireNonNull(source, "source");
        focusable(false);
        style(s -> s.cursor(CursorShape.POINTER));
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
    }

    public static PieChart of(PieChartModel model) {
        return new PieChart(Signal.of(Objects.requireNonNull(model, "model")));
    }

    public static PieChart controlled(ReadableSignal<PieChartModel> model) {
        return new PieChart(Objects.requireNonNull(model, "model"));
    }

    public PieChart selectedSlice(Signal<@Nullable String> signal) {
        this.selectedIdSignal = Objects.requireNonNull(signal, "signal");
        return this;
    }

    public PieChart onSliceSelect(@Nullable Consumer<@Nullable PieSlice> listener) {
        this.selectListener = listener;
        return this;
    }

    public PieChart onExportPdf(@Nullable Consumer<Scene> exporter) {
        this.pdfExporter = exporter;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    public @Unmodifiable Set<String> hiddenSliceIds() {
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
                theme, fonts, locale, hiddenIds.peek(), selectedIdSignal.peek(), null, false));
        return Scene.of(0L, logicalSize, 1f, theme.palette().surface(), new DisplayListNode(1L, Point.ZERO, dl));
    }

    @Override protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            modelSource.get();
            Theme.from(environment());
            hiddenIds.get();
            selectedIdSignal.get();
            hoveredId.get();
        });
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 460f;
        float h = Float.isFinite(limits.maxHeight()) ? Math.min(320f, limits.maxHeight()) : 300f;
        var s = limits.constrain(new Size(w, h));
        return LayoutMetrics.of(s.width(), s.height());
    }

    @Override public void paintOverlay(Canvas canvas, Rect area) {
        var env = environment();
        var result = renderInto(canvas, modelSource.peek(), area, Theme.from(env),
                env.get(TextWidget.FONTS), env.get(Environment.LOCALE),
                hiddenIds.peek(), selectedIdSignal.peek(), hoveredId.peek(), pdfExporter != null);
        lastArcs = result.arcs;
        lastLegends = result.legends;
        lastExportBtn = result.exportBtn;
        lastCenterX = result.cx;
        lastCenterY = result.cy;
        lastOuterR = result.outerR;
        lastInnerR = result.innerR;
    }

    private static RenderResult renderInto(Canvas canvas, PieChartModel model, Rect area, Theme theme,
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
                    Color ink = ExtendedTracePainter.contrastInk(col);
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

        return new RenderResult(arcs, legends, exportBtn, cx, cy, outerR, innerR);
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

    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var bounds = ChartChrome.worldBounds(this, runtime().lastHitTestSnapshot());
        if (bounds == null) return;
        var e = cx.event();
        float lx = e.x() - bounds.x();
        float ly = e.y() - bounds.y();
        switch (e.action()) {
            case MOVE -> {
                @Nullable SliceArc hit = hitSlice(lx, ly);
                @Nullable String nextId = hit != null ? hit.slice.id() : null;
                if (!Objects.equals(nextId, hoveredId.peek())) {
                    hoveredId.set(nextId);
                }
            }
            case LEAVE -> hoveredId.set(null);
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
                @Nullable SliceArc hit = hitSlice(lx, ly);
                if (hit != null) {
                    String id = hit.slice.id();
                    @Nullable String next = id.equals(selectedIdSignal.peek()) ? null : id;
                    selectedIdSignal.set(next);
                    if (selectListener != null) selectListener.accept(next != null ? hit.slice : null);
                    cx.stopPropagation();
                } else if (selectedIdSignal.peek() != null) {
                    selectedIdSignal.set(null);
                    if (selectListener != null) selectListener.accept(null);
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
    private void handleLegendClick(String sliceId, PointerEvent event) {
        var model = modelSource.peek();
        var allIds = new ArrayList<String>(model.slices().size());
        for (var s : model.slices()) allIds.add(s.id());
        hiddenIds.set(legendClicks.onClick(sliceId, event, hiddenIds.peek(), allIds));
        markDirty(DirtyDomain.PAINT);
    }

    private @Nullable SliceArc hitSlice(float lx, float ly) {
        float dx = lx - lastCenterX;
        float dy = ly - lastCenterY;
        float dist = (float) Math.hypot(dx, dy);
        if (dist < lastInnerR || dist > lastOuterR + 12f) return null;
        double ang = Math.atan2(dy, dx);
        double twoPi = Math.PI * 2.0;
        for (var arc : lastArcs) {
            double norm = (((ang - arc.startRad) % twoPi) + twoPi) % twoPi + arc.startRad;
            if (norm >= arc.startRad && norm <= arc.endRad) return arc;
        }
        return null;
    }

    @NotNullByDefault
    private record SliceArc(PieSlice slice, Color color, double startRad, double endRad,
                            double pct, float cx, float cy, double midAngle) {}
    @NotNullByDefault
    private record LegendHit(String id, Rect bounds) {}
    @NotNullByDefault
    private record RenderResult(List<SliceArc> arcs, List<LegendHit> legends, @Nullable Rect exportBtn,
                                float cx, float cy, float outerR, float innerR) {}
}
