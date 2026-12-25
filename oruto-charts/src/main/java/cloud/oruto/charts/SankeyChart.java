package cloud.oruto.charts;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.charts.scale.LinearScale;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.EventPhase;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.RoutedEventContext;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.FillRule;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Shadow;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.tree.DisplayListNode;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.text.FontFallbackChain;
import cloud.oruto.text.TextLayoutEngine;
import cloud.oruto.widgets.theme.Theme;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Interactive vector Sankey flow chart highlighting connected cubic Bézier ribbons on node or link hover,
/// with clean {@code :oruto-print} PDF export support.
@NotNullByDefault
public final class SankeyChart extends Widget implements OverlayPainter {
    private static final float PAD = 14f;
    private static final ThreadLocal<TextLayoutEngine> ENGINE = ThreadLocal.withInitial(TextLayoutEngine::new);

    private final ReadableSignal<SankeyModel> modelSource;
    private final Signal<@Nullable Integer> hoveredNodeIdx = Signal.of(null);
    private final Signal<@Nullable Integer> hoveredLinkIdx = Signal.of(null);
    private @Nullable Consumer<Scene> pdfExporter;

    private @Nullable SankeyLayout.Result lastLayout;
    private @Nullable Rect lastExportBtn;

    private SankeyChart(ReadableSignal<SankeyModel> source) {
        this.modelSource = Objects.requireNonNull(source, "source");
        focusable(false);
        style(s -> s.cursor(CursorShape.POINTER));
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
    }

    public static SankeyChart of(SankeyModel model) {
        return new SankeyChart(Signal.of(Objects.requireNonNull(model, "model")));
    }

    public static SankeyChart controlled(ReadableSignal<SankeyModel> model) {
        return new SankeyChart(Objects.requireNonNull(model, "model"));
    }

    public SankeyChart onExportPdf(@Nullable Consumer<Scene> exporter) {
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
                theme, fonts, locale, null, null, false));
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
        var res = renderInto(canvas, modelSource.peek(), area, Theme.from(env),
                env.get(TextWidget.FONTS), env.get(Environment.LOCALE),
                hoveredNodeIdx.peek(), hoveredLinkIdx.peek(), pdfExporter != null);
        lastLayout = res.layout;
        lastExportBtn = res.exportBtn;
    }

    private static RenderResult renderInto(Canvas canvas, SankeyModel model, Rect area, Theme theme,
                                           FontFallbackChain fonts, Locale locale,
                                           @Nullable Integer hoveredNode, @Nullable Integer hoveredLink,
                                           boolean showExport) {
        float w = area.width(), h = area.height();
        var palette = theme.palette();
        var engine = ENGINE.get();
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

        @Nullable Rect exportBtn = null;
        if (showExport) {
            exportBtn = new Rect(w - PAD - 24f, PAD - 2f, 24f, 24f);
            canvas.fillRoundedRect(RoundedRect.of(exportBtn.x(), exportBtn.y(), 24f, 24f, 5f),
                    Brush.solid(palette.surfaceElevated()));
            canvas.strokeRoundedRect(RoundedRect.of(exportBtn.x(), exportBtn.y(), 24f, 24f, 5f),
                    1f, Brush.solid(palette.borderSubtle()));
            float bx = exportBtn.centerX(), by = exportBtn.centerY();
            var p = Path.builder();
            p.moveTo(bx - 4f, by - 5f); p.lineTo(bx + 1.5f, by - 5f); p.lineTo(bx + 4f, by - 2.5f);
            p.lineTo(bx + 4f, by + 5f); p.lineTo(bx - 4f, by + 5f); p.closePath();
            p.moveTo(bx, by - 1.5f); p.lineTo(bx, by + 3f);
            p.moveTo(bx - 2f, by + 1f); p.lineTo(bx, by + 3f); p.lineTo(bx + 2f, by + 1f);
            canvas.strokePath(p.build(), Stroke.width(1.3f).capRound().joinRound(), Brush.solid(palette.textSecondary()));
        }

        // Reserve subtle label space on edges so outer column labels fit inside card cleanly.
        float flowX = PAD + 4f;
        float flowW = Math.max(80f, w - PAD * 2f - 8f);
        Rect flowArea = new Rect(flowX, top + 4f, flowW, Math.max(40f, h - top - PAD - 8f));
        var layout = SankeyLayout.layout(model, flowArea);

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
            canvas.fillPath(ribbon.build(), FillRule.NON_ZERO, Brush.solid(withAlpha(pl.color(), alpha)));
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
            float lx = pn.column() >= lastCol ? (b.x() - tl.extent().width() - 6f) : (b.maxX() + 6f);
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
                                     cloud.oruto.widgets.theme.ThemePalette palette) {
        var tl = ChartRenderer.shapeText(engine, fonts, text, 10.5f, palette.textPrimary());
        float cw = tl.extent().width() + 20f;
        float ch = tl.extent().height() + 12f;
        float tx = Math.clamp(ax - cw * 0.5f, 6f, Math.max(6f, w - cw - 6f));
        float ty = Math.clamp(ay - ch - 6f, 6f, Math.max(6f, h - ch - 6f));
        var box = RoundedRect.of(tx, ty, cw, ch, 6f);
        canvas.drawShadow(box, Shadow.outer(0f, 3f, 8f, Color.srgb(0f, 0f, 0f, 0.16f)));
        canvas.fillRoundedRect(box, Brush.solid(palette.surfaceElevated()));
        canvas.strokeRoundedRect(box, 1f, Brush.solid(palette.border()));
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
        var bounds = worldBounds();
        @Nullable var layout = lastLayout;
        if (bounds == null || layout == null) return;
        var e = cx.event();
        float lx = e.x() - bounds.x();
        float ly = e.y() - bounds.y();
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

    private @Nullable Rect worldBounds() {
        var snap = runtime().lastHitTestSnapshot();
        if (snap == null) return null;
        for (var entry : snap.entries()) if (entry.widget() == this) return entry.worldBounds();
        return null;
    }

    private static Color withAlpha(Color c, float a) {
        Color s = c.toSrgb();
        return Color.srgb(s.c0(), s.c1(), s.c2(), Math.clamp(a, 0f, 1f));
    }

    @NotNullByDefault
    private record RenderResult(SankeyLayout.Result layout, @Nullable Rect exportBtn) {}
}
