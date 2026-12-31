package org.glavo.oruto.charts;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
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
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.charts.PolarChartPainter.LegendHit;

/// Interactive vector Radar / Polar chart with polygon or circle grids, spoke hover highlight,
/// unified multi-series tooltip, legend toggle/isolate, and {@code :oruto-print} PDF export.
@NotNullByDefault
public final class PolarChartWidget extends Widget implements OverlayPainter {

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

    private PolarChartWidget(ReadableSignal<PolarChartModel> source) {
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

    public static PolarChartWidget of(PolarChartModel model) {
        return new PolarChartWidget(Signal.of(Objects.requireNonNull(model, "model")));
    }

    public static PolarChartWidget controlled(ReadableSignal<PolarChartModel> model) {
        return new PolarChartWidget(Objects.requireNonNull(model, "model"));
    }

    public PolarChartWidget onExportPDF(@Nullable Consumer<Scene> exporter) {
        checkMutation();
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
        var dl = DisplayList.record(c -> PolarChartPainter.renderInto(c, modelSource.peek(),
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
        var res = PolarChartPainter.renderInto(canvas, modelSource.peek(), area, Theme.from(env),
                env.get(TextWidget.FONTS), env.get(Environment.LOCALE),
                hiddenIds.peek(), hoveredSpoke.peek(), pdfExporter != null);
        lastLegends = res.legends();
        lastExportBtn = res.exportBtn();
        lastCx = res.cx();
        lastCy = res.cy();
        lastRadius = res.radius();
        lastSpokeCount = res.spokeCount();
        lastStartRad = res.startRad();
    }

    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var bounds = ChartChrome.worldBounds(this, runtime().lastHitTestSnapshot());
        if (bounds == null) return;
        var e = cx.event();
        float lx = cx.localX();
        float ly = cx.localY();
        switch (e.action()) {
            case MOVE -> {
                var plot = org.glavo.oruto.core.input.HitShape.circle(lastCx, lastCy, lastRadius + 30f);
                if (!plot.contains(lx, ly, 0f, 0f) || lastSpokeCount <= 0) {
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
                    if (leg.bounds().contains(lx, ly)) {
                        handleLegendClick(leg.id(), e);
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
}
