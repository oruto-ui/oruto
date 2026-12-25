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
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Shadow;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.tree.DisplayListNode;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.text.FontFallbackChain;
import cloud.oruto.text.TextLayoutEngine;
import cloud.oruto.widgets.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Interactive squarified Treemap chart with hierarchical drill-down breadcrumbs,
/// high-contrast adaptive tile labels, hover tooltips, and {@code :oruto-print} PDF export.
@NotNullByDefault
public final class TreemapChart extends Widget implements OverlayPainter {
    private static final float PAD = 12f;
    private static final ThreadLocal<TextLayoutEngine> ENGINE = ThreadLocal.withInitial(TextLayoutEngine::new);

    private final ReadableSignal<TreemapModel> modelSource;
    private final Signal<@Nullable String> drillRootId = Signal.of(null);
    private final Signal<@Nullable String> hoveredId = Signal.of(null);
    private @Nullable Consumer<TreemapNode> selectListener;
    private @Nullable Consumer<Scene> pdfExporter;

    private List<SquarifiedTreemapLayout.Tile> lastTiles = List.of();
    private List<CrumbHit> lastCrumbs = List.of();
    private @Nullable Rect lastExportBtn;

    private TreemapChart(ReadableSignal<TreemapModel> source) {
        this.modelSource = Objects.requireNonNull(source, "source");
        focusable(false);
        style(s -> s.cursor(CursorShape.POINTER));
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
    }

    public static TreemapChart of(TreemapModel model) {
        return new TreemapChart(Signal.of(Objects.requireNonNull(model, "model")));
    }

    public static TreemapChart controlled(ReadableSignal<TreemapModel> model) {
        return new TreemapChart(Objects.requireNonNull(model, "model"));
    }

    public TreemapChart onNodeSelect(@Nullable Consumer<TreemapNode> listener) {
        this.selectListener = listener;
        return this;
    }

    public TreemapChart onExportPdf(@Nullable Consumer<Scene> exporter) {
        this.pdfExporter = exporter;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the ID of the node currently occupying the full treemap viewport.
    public String currentRootId() {
        @Nullable String id = drillRootId.peek();
        return id != null ? id : modelSource.peek().root().id();
    }

    /// Drills down into the specified branch or node ID when present in the tree.
    public void drillDown(String nodeId) {
        @Nullable TreemapNode found = modelSource.peek().root().findById(nodeId);
        if (found != null) {
            drillRootId.set(found.id());
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Returns the drill-down view back to the root node.
    public void resetDrillDown() {
        drillRootId.set(null);
        markDirty(DirtyDomain.PAINT);
    }

    /// Captures the current drill-down view as a clean vector {@link Scene}.
    public Scene snapshotScene(Size logicalSize) {
        var env = environment();
        var theme = Theme.from(env);
        var fonts = env.get(TextWidget.FONTS);
        var locale = env.get(Environment.LOCALE);
        var dl = DisplayList.record(c -> renderInto(c, modelSource.peek(),
                new Rect(0f, 0f, logicalSize.width(), logicalSize.height()),
                theme, fonts, locale, drillRootId.peek(), null, false));
        return Scene.of(0L, logicalSize, 1f, theme.palette().surface(), new DisplayListNode(1L, Point.ZERO, dl));
    }

    @Override protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            modelSource.get();
            Theme.from(environment());
            drillRootId.get();
            hoveredId.get();
        });
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 680f;
        float h = Float.isFinite(limits.maxHeight()) ? Math.min(340f, limits.maxHeight()) : 320f;
        var s = limits.constrain(new Size(w, h));
        return LayoutMetrics.of(s.width(), s.height());
    }

    @Override public void paintOverlay(Canvas canvas, Rect area) {
        var env = environment();
        var res = renderInto(canvas, modelSource.peek(), area, Theme.from(env),
                env.get(TextWidget.FONTS), env.get(Environment.LOCALE),
                drillRootId.peek(), hoveredId.peek(), pdfExporter != null);
        lastTiles = res.tiles;
        lastCrumbs = res.crumbs;
        lastExportBtn = res.exportBtn;
    }

    private static RenderResult renderInto(Canvas canvas, TreemapModel model, Rect area, Theme theme,
                                           FontFallbackChain fonts, Locale locale,
                                           @Nullable String activeRootId, @Nullable String hoveredId,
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
            top += sl.extent().height() + 4f;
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

        // Resolve drill-down root and breadcrumb chain.
        TreemapNode root = model.root();
        TreemapNode current = activeRootId != null ? root.findById(activeRootId) : root;
        if (current == null) current = root;
        var pathNodes = root.pathTo(current.id());
        if (pathNodes == null) pathNodes = List.of(root);

        var crumbs = new ArrayList<CrumbHit>(pathNodes.size());
        float cx = PAD;
        for (int i = 0; i < pathNodes.size(); i++) {
            var n = pathNodes.get(i);
            boolean last = i == pathNodes.size() - 1;
            Color ink = last ? palette.textPrimary() : palette.accent();
            var tl = ChartRenderer.shapeText(engine, fonts, n.label(), 11f, ink);
            var hitRect = new Rect(cx, top, tl.extent().width() + 4f, 18f);
            canvas.drawGlyphRuns(tl.glyphRuns(), cx + 2f, top + 2f, Brush.solid(ink));
            crumbs.add(new CrumbHit(n.id(), hitRect));
            cx += hitRect.width();
            if (!last) {
                var sep = ChartRenderer.shapeText(engine, fonts, ">", 11f, palette.textSecondary());
                canvas.drawGlyphRuns(sep.glyphRuns(), cx + 2f, top + 2f, Brush.solid(palette.textSecondary()));
                cx += sep.extent().width() + 6f;
            }
        }
        top += 22f;

        Rect treeRect = new Rect(PAD, top, Math.max(20f, w - PAD * 2f), Math.max(20f, h - top - PAD));
        var tiles = SquarifiedTreemapLayout.layout(current, treeRect, model.palette(),
                model.padding(), model.headerHeight());

        @Nullable SquarifiedTreemapLayout.Tile hoveredTile = null;
        for (var tile : tiles) {
            var b = tile.bounds();
            boolean isHovered = tile.node().id().equals(hoveredId);
            if (isHovered) hoveredTile = tile;
            var rr = RoundedRect.of(b.x(), b.y(), b.width(), b.height(), Math.min(model.cornerRadius(), Math.min(b.width(), b.height()) * 0.25f));
            Color fill = tile.node().isLeaf() ? tile.color() : withAlpha(tile.color(), 0.26f);
            canvas.fillRoundedRect(rr, Brush.solid(fill));
            canvas.strokeRoundedRect(rr, isHovered ? 2f : 1f,
                    Brush.solid(isHovered ? palette.accent() : (tile.node().isLeaf() ? withAlpha(palette.surface(), 0.6f) : tile.color())));

            Color ink = tile.node().isLeaf() ? ExtendedTracePainter.contrastInk(fill) : palette.textPrimary();
            canvas.withClip(b, clip -> {
                if (b.width() >= 34f && b.height() >= 18f) {
                    var tl = ChartRenderer.shapeText(engine, fonts, tile.node().label(),
                            tile.node().isLeaf() ? 10.5f : 10.5f, ink);
                    if (tl.extent().width() <= b.width() - 8f) {
                        clip.drawGlyphRuns(tl.glyphRuns(), b.x() + 5f, b.y() + 3f, Brush.solid(ink));
                    }
                    if (tile.node().isLeaf() && b.height() >= 36f) {
                        String val = model.valueFormatter() != null ? model.valueFormatter().apply(tile.node().totalValue())
                                : LinearScale.formatCompact(tile.node().totalValue(), tile.node().totalValue(), locale);
                        var vl = ChartRenderer.shapeText(engine, fonts, val, 9.5f, withAlpha(ink, 0.85f));
                        if (vl.extent().width() <= b.width() - 8f) {
                            clip.drawGlyphRuns(vl.glyphRuns(), b.x() + 5f, b.y() + 18f, Brush.solid(withAlpha(ink, 0.85f)));
                        }
                    }
                }
            });
        }

        // Hover tooltip.
        if (hoveredTile != null) {
            double totalRoot = Math.max(1e-12, root.totalValue());
            double totalView = Math.max(1e-12, current.totalValue());
            String val = model.valueFormatter() != null ? model.valueFormatter().apply(hoveredTile.node().totalValue())
                    : LinearScale.formatCompact(hoveredTile.node().totalValue(), totalView / 10.0, locale);
            String line1 = hoveredTile.pathLabel();
            String line2 = String.format(locale, "%s (%.1f%% view, %.1f%% total)",
                    val, (hoveredTile.node().totalValue() / totalView) * 100.0,
                    (hoveredTile.node().totalValue() / totalRoot) * 100.0);
            var t1 = ChartRenderer.shapeText(engine, fonts, line1, 10.5f, palette.textPrimary());
            var t2 = ChartRenderer.shapeText(engine, fonts, line2, 10.5f, palette.textSecondary());
            float cw = Math.max(t1.extent().width(), t2.extent().width()) + 20f;
            float ch = t1.extent().height() + t2.extent().height() + 16f;
            float tx = Math.clamp(hoveredTile.bounds().centerX(), 6f, Math.max(6f, w - cw - 6f));
            float ty = Math.clamp(hoveredTile.bounds().y() + 8f, 6f, Math.max(6f, h - ch - 6f));
            var box = RoundedRect.of(tx, ty, cw, ch, 6f);
            canvas.drawShadow(box, Shadow.outer(0f, 3f, 8f, Color.srgb(0f, 0f, 0f, 0.16f)));
            canvas.fillRoundedRect(box, Brush.solid(palette.surfaceElevated()));
            canvas.strokeRoundedRect(box, 1f, Brush.solid(palette.border()));
            canvas.drawGlyphRuns(t1.glyphRuns(), tx + 10f, ty + 6f, Brush.solid(palette.textPrimary()));
            canvas.drawGlyphRuns(t2.glyphRuns(), tx + 10f, ty + 10f + t1.extent().height(), Brush.solid(palette.textSecondary()));
        }

        return new RenderResult(tiles, crumbs, exportBtn);
    }

    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var bounds = worldBounds();
        if (bounds == null) return;
        var e = cx.event();
        float lx = e.x() - bounds.x();
        float ly = e.y() - bounds.y();
        switch (e.action()) {
            case MOVE -> {
                @Nullable SquarifiedTreemapLayout.Tile hit = hitTile(lx, ly);
                @Nullable String nextId = hit != null ? hit.node().id() : null;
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
                for (var crumb : lastCrumbs) {
                    if (crumb.bounds.contains(lx, ly)) {
                        drillDown(crumb.nodeId);
                        cx.stopPropagation();
                        return;
                    }
                }
                @Nullable SquarifiedTreemapLayout.Tile hit = hitTile(lx, ly);
                if (hit != null) {
                    if (selectListener != null) selectListener.accept(hit.node());
                    if (modelSource.peek().enableDrillDown() && !hit.node().isLeaf()) {
                        drillDown(hit.node().id());
                    }
                    cx.stopPropagation();
                }
            }
            default -> {}
        }
    }

    /// Deepest tile under {@code (lx, ly)} wins hit-testing so leaves take precedence over enclosing branches.
    private @Nullable SquarifiedTreemapLayout.Tile hitTile(float lx, float ly) {
        @Nullable SquarifiedTreemapLayout.Tile best = null;
        for (var tile : lastTiles) {
            if (tile.bounds().contains(lx, ly)) {
                if (best == null || tile.depth() >= best.depth()) best = tile;
            }
        }
        return best;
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
    private record CrumbHit(String nodeId, Rect bounds) {}
    @NotNullByDefault
    private record RenderResult(List<SquarifiedTreemapLayout.Tile> tiles, List<CrumbHit> crumbs,
                                @Nullable Rect exportBtn) {}
}
