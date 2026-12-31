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
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.theme.Theme;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Interactive vector Sankey flow chart highlighting connected cubic Bézier ribbons on node or link hover,
/// with clean {@code :oruto-print} PDF export support.
@NotNullByDefault
public final class SankeyChartWidget extends Widget implements OverlayPainter {
    private static final float PAD = 14f;

    private final ReadableSignal<SankeyModel> modelSource;
    private final Signal<@Nullable Integer> hoveredNodeIdx = Signal.of(null);
    private final Signal<@Nullable Integer> hoveredLinkIdx = Signal.of(null);
    private @Nullable Consumer<Scene> pdfExporter;

    private @Nullable SankeyModel cachedLayoutModel;
    private @Nullable Rect cachedFlowArea;
    private @Nullable SankeyLayout.Result lastLayout;
    private @Nullable Rect lastExportBtn;

    private SankeyChartWidget(ReadableSignal<SankeyModel> source) {
        this.modelSource = Objects.requireNonNull(source, "source");
        focusable(false);
        style(s -> s.cursor(CursorShape.POINTER));
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
    }

    public static SankeyChartWidget of(SankeyModel model) {
        return new SankeyChartWidget(Signal.of(Objects.requireNonNull(model, "model")));
    }

    public static SankeyChartWidget controlled(ReadableSignal<SankeyModel> model) {
        return new SankeyChartWidget(Objects.requireNonNull(model, "model"));
    }

    public SankeyChartWidget onExportPDF(@Nullable Consumer<Scene> exporter) {
        checkMutation();
        this.pdfExporter = exporter;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the latest computed Sankey layout snapshot for testing and diagnostics.
    @Nullable SankeyLayout.Result lastLayout() {
        return lastLayout;
    }

    /// Captures the Sankey diagram as a clean vector {@link Scene} ready for {@code :oruto-print}.
    public Scene snapshotScene(Size logicalSize) {
        var env = environment();
        var theme = Theme.from(env);
        var fonts = env.get(TextWidget.FONTS);
        var locale = env.get(Environment.LOCALE);
        var dl = DisplayList.record(c -> renderInto(c, modelSource.peek(),
                new Rect(0f, 0f, logicalSize.width(), logicalSize.height()),
                theme, fonts, locale, null, null, false, null));
        return Scene.of(0L, logicalSize, 1f, theme.palette().surface(), new DisplayListNode(1L, Point.ZERO, dl));
    }

    @Override protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            modelSource.get();
            Theme.from(environment());
            hoveredNodeIdx.get();
            hoveredLinkIdx.get();
        });
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 720f;
        float h = Float.isFinite(limits.maxHeight()) ? Math.min(340f, limits.maxHeight()) : 320f;
        var s = limits.constrain(new Size(w, h));
        return LayoutMetrics.of(s.width(), s.height());
    }

    @Override public void paintOverlay(Canvas canvas, Rect area) {
        var env = environment();
        var model = modelSource.peek();
        var res = renderInto(canvas, model, area, Theme.from(env),
                env.get(TextWidget.FONTS), env.get(Environment.LOCALE),
                hoveredNodeIdx.peek(), hoveredLinkIdx.peek(), pdfExporter != null, this);
        lastLayout = res.layout;
        lastExportBtn = res.exportBtn;
    }

    private static RenderResult renderInto(Canvas canvas, SankeyModel model, Rect area, Theme theme,
                                           FontFallbackChain fonts, Locale locale,
                                           @Nullable Integer hoveredNode, @Nullable Integer hoveredLink,
                                           boolean showExport, @Nullable SankeyChartWidget cacheOwner) {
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
            top += sl.extent().height() + 6f;
        }

        @Nullable Rect exportBtn = showExport ? ChartChrome.paintExportPDFButton(canvas, w, PAD, palette) : null;

        // Reserve subtle label space on edges so outer column labels fit inside card cleanly.
        float flowX = PAD + 4f;
        float flowW = Math.max(80f, w - PAD * 2f - 8f);
        Rect flowArea = new Rect(flowX, top + 4f, flowW, Math.max(40f, h - top - PAD - 8f));
        SankeyLayout.Result layout;
        if (cacheOwner != null && cacheOwner.lastLayout != null
                && cacheOwner.cachedLayoutModel == model
                && flowArea.equals(cacheOwner.cachedFlowArea)) {
            layout = cacheOwner.lastLayout;
        } else {
            layout = SankeyLayout.layout(model, flowArea);
            if (cacheOwner != null) {
                cacheOwner.cachedLayoutModel = model;
                cacheOwner.cachedFlowArea = flowArea;
            }
        }

        boolean anyHover = hoveredNode != null || hoveredLink != null;

        // Draw cubic Bézier ribbons first.
        for (var pl : layout.links()) {
            boolean connected = (hoveredLink != null && hoveredLink == pl.linkIndex())
                    || (hoveredNode != null && (hoveredNode == pl.sourceNodeIndex() || hoveredNode == pl.targetNodeIndex()));
            float alpha = !anyHover ? model.linkOpacity() : (connected ? 0.78f : 0.12f);
            float midX = (pl.x0() + pl.x1()) * 0.5f;
            var ribbon = Path.builder();
            ribbon.moveTo(pl.x0(), pl.y0Start());
            ribbon.cubicTo(midX, pl.y0Start(), midX, pl.y1Start(), pl.x1(), pl.y1Start());
            ribbon.lineTo(pl.x1(), pl.y1End());
            ribbon.cubicTo(midX, pl.y1End(), midX, pl.y0End(), pl.x0(), pl.y0End());
            ribbon.closePath();
            canvas.fillPath(ribbon.build(), FillRule.NON_ZERO, Brush.solid(ChartChrome.withAlpha(pl.color(), alpha)));
            @Nullable String linkLabel = pl.link().label();
            if (linkLabel != null && !linkLabel.isEmpty() && Math.abs(pl.y0End() - pl.y0Start()) >= 12f) {
                var ll = ChartRenderer.shapeText(engine, fonts, linkLabel, 9.5f, palette.textPrimary());
                float lx = midX - ll.extent().width() * 0.5f;
                float ly = ((pl.y0Start() + pl.y0End() + pl.y1Start() + pl.y1End()) * 0.25f)
                        - ll.extent().height() * 0.5f;
                canvas.drawGlyphRuns(ll.glyphRuns(), lx, ly,
                        Brush.solid(ChartChrome.withAlpha(palette.textPrimary(), anyHover && !connected ? 0.25f : 0.9f)));
            }
        }

        // Draw nodes and crisp aligned labels.
        int lastCol = Math.max(0, layout.columnCount() - 1);
        for (int i = 0; i < layout.nodes().size(); i++) {
            var pn = layout.nodes().get(i);
            var b = pn.bounds();
            boolean active = (hoveredNode != null && hoveredNode == i)
                    || (hoveredLink != null && isNodeOnLink(layout, i, hoveredLink));
            var rr = RoundedRect.of(b.x(), b.y(), b.width(), b.height(), 2.5f);
            canvas.fillRoundedRect(rr, Brush.solid(pn.color()));
            if (active) {
                canvas.strokeRoundedRect(rr, 1.8f, Brush.solid(palette.accent()));
            }
            var tl = ChartRenderer.shapeText(engine, fonts, pn.node().label(), 10.5f, palette.textPrimary());
            float lx = (lastCol > 0 && pn.column() >= lastCol)
                    ? (b.x() - tl.extent().width() - 6f)
                    : (b.maxX() + 6f);
            lx = Math.clamp(lx, PAD, Math.max(PAD, w - PAD - tl.extent().width()));
            float ly = b.centerY() - tl.extent().height() * 0.5f;
            canvas.drawGlyphRuns(tl.glyphRuns(), lx, ly, Brush.solid(palette.textPrimary()));
        }

        // Tooltip for hovered node or link.
        if (hoveredNode != null && hoveredNode >= 0 && hoveredNode < layout.nodes().size()) {
            var pn = layout.nodes().get(hoveredNode);
            String inS = fmt(pn.inFlow(), model, locale);
            String outS = fmt(pn.outFlow(), model, locale);
            String text = pn.node().label() + "  (in " + inS + " / out " + outS + ")";
            paintTooltip(canvas, engine, fonts, text, pn.bounds().centerX(), pn.bounds().y(), w, h, palette);
        } else if (hoveredLink != null && hoveredLink >= 0 && hoveredLink < layout.links().size()) {
            var pl = layout.links().get(hoveredLink);
            var src = layout.nodes().get(pl.sourceNodeIndex());
            var dst = layout.nodes().get(pl.targetNodeIndex());
            double pct = src.outFlow() > 0.0 ? (pl.link().value() / src.outFlow()) * 100.0 : 0.0;
            String text = String.format(locale, "%s -> %s: %s (%.1f%%)",
                    src.node().label(), dst.node().label(), fmt(pl.link().value(), model, locale), pct);
            float mx = (pl.x0() + pl.x1()) * 0.5f;
            float my = (pl.y0Start() + pl.y1Start()) * 0.5f;
            paintTooltip(canvas, engine, fonts, text, mx, my, w, h, palette);
        }

        return new RenderResult(layout, exportBtn);
    }

    private static void paintTooltip(Canvas canvas, TextLayoutEngine engine, FontFallbackChain fonts,
                                     String text, float ax, float ay, float w, float h,
                                     org.glavo.oruto.theme.ThemePalette palette) {
        var tl = ChartRenderer.shapeText(engine, fonts, text, 10.5f, palette.textPrimary());
        float cw = tl.extent().width() + 20f;
        float ch = tl.extent().height() + 12f;
        float tx = Math.clamp(ax - cw * 0.5f, 6f, Math.max(6f, w - cw - 6f));
        float ty = Math.clamp(ay - ch - 6f, 6f, Math.max(6f, h - ch - 6f));
        var box = RoundedRect.of(tx, ty, cw, ch, 6f);
        ChartChrome.paintTooltipBox(canvas, box, palette);
        canvas.drawGlyphRuns(tl.glyphRuns(), tx + 10f, ty + 6f, Brush.solid(palette.textPrimary()));
    }

    private static boolean isNodeOnLink(SankeyLayout.Result layout, int nodeIdx, int linkIdx) {
        if (linkIdx < 0 || linkIdx >= layout.links().size()) return false;
        var pl = layout.links().get(linkIdx);
        return pl.sourceNodeIndex() == nodeIdx || pl.targetNodeIndex() == nodeIdx;
    }

    private static String fmt(double val, SankeyModel model, Locale locale) {
        return model.valueFormatter() != null ? model.valueFormatter().apply(val)
                : LinearScale.formatCompact(val, val, locale);
    }

    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var bounds = ChartChrome.worldBounds(this, runtime().lastHitTestSnapshot());
        @Nullable var layout = lastLayout;
        if (bounds == null || layout == null) return;
        var e = cx.event();
        float lx = cx.localX();
        float ly = cx.localY();
        switch (e.action()) {
            case MOVE -> {
                @Nullable Integer nodeHit = null;
                for (int i = 0; i < layout.nodes().size(); i++) {
                    if (layout.nodes().get(i).bounds().contains(lx, ly)) {
                        nodeHit = i;
                        break;
                    }
                }
                @Nullable Integer linkHit = null;
                if (nodeHit == null) {
                    for (var pl : layout.links()) {
                        if (pl.hitTest(lx, ly)) {
                            linkHit = pl.linkIndex();
                            break;
                        }
                    }
                }
                if (!Objects.equals(nodeHit, hoveredNodeIdx.peek()) || !Objects.equals(linkHit, hoveredLinkIdx.peek())) {
                    Integer fn = nodeHit, fl = linkHit;
                    Signal.batch(() -> {
                        hoveredNodeIdx.set(fn);
                        hoveredLinkIdx.set(fl);
                    });
                }
            }
            case LEAVE -> Signal.batch(() -> {
                hoveredNodeIdx.set(null);
                hoveredLinkIdx.set(null);
            });
            case DOWN -> {
                if (lastExportBtn != null && lastExportBtn.contains(lx, ly) && pdfExporter != null) {
                    pdfExporter.accept(snapshotScene(new Size(bounds.width(), bounds.height())));
                    cx.stopPropagation();
                }
            }
            default -> {}
        }
    }

    @NotNullByDefault
    private record RenderResult(SankeyLayout.Result layout, @Nullable Rect exportBtn) {}
}
