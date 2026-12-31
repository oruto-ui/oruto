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
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.charts.PolarChartPainter.LegendHit;
import org.glavo.oruto.charts.PolarChartPainter.SliceArc;

/// Interactive vector Pie / Donut chart supporting slice pull-out, dynamic percentage recalculation,
/// legend toggle/isolate, tooltip readouts, and direct {@code :oruto-print} PDF export.
@NotNullByDefault
public final class PieChartWidget extends Widget implements OverlayPainter {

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

    private PieChartWidget(ReadableSignal<PieChartModel> source) {
        this.modelSource = Objects.requireNonNull(source, "source");
        focusable(false);
        style(s -> s.cursor(CursorShape.POINTER));
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
    }

    public static PieChartWidget of(PieChartModel model) {
        return new PieChartWidget(Signal.of(Objects.requireNonNull(model, "model")));
    }

    public static PieChartWidget controlled(ReadableSignal<PieChartModel> model) {
        return new PieChartWidget(Objects.requireNonNull(model, "model"));
    }

    public PieChartWidget selectedSlice(Signal<@Nullable String> signal) {
        checkBeforeMount();
        this.selectedIdSignal = Objects.requireNonNull(signal, "signal");
        return this;
    }

    public PieChartWidget onSliceSelect(@Nullable Consumer<@Nullable PieSlice> listener) {
        checkMutation();
        this.selectListener = listener;
        return this;
    }

    public PieChartWidget onExportPDF(@Nullable Consumer<Scene> exporter) {
        checkMutation();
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
        var dl = DisplayList.record(c -> PolarChartPainter.renderInto(c, modelSource.peek(),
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
        var result = PolarChartPainter.renderInto(canvas, modelSource.peek(), area, Theme.from(env),
                env.get(TextWidget.FONTS), env.get(Environment.LOCALE),
                hiddenIds.peek(), selectedIdSignal.peek(), hoveredId.peek(), pdfExporter != null);
        lastArcs = result.arcs();
        lastLegends = result.legends();
        lastExportBtn = result.exportBtn();
        lastCenterX = result.cx();
        lastCenterY = result.cy();
        lastOuterR = result.outerR();
        lastInnerR = result.innerR();
    }

    /// Builds a closed pie wedge or annular donut sector path using exact cubic Bézier arc segments ({@code <= 90°}).
    static Path buildWedgePath(float cx, float cy, float outerR, float innerR, double a0, double a1) {
        return PolarChartPainter.buildWedgePath(cx, cy, outerR, innerR, a0, a1);
    }

    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var bounds = ChartChrome.worldBounds(this, runtime().lastHitTestSnapshot());
        if (bounds == null) return;
        var e = cx.event();
        float lx = cx.localX();
        float ly = cx.localY();
        switch (e.action()) {
            case MOVE -> {
                @Nullable SliceArc hit = hitSlice(lx, ly);
                @Nullable String nextId = hit != null ? hit.slice().id() : null;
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
                    if (leg.bounds().contains(lx, ly)) {
                        handleLegendClick(leg.id(), e);
                        cx.stopPropagation();
                        return;
                    }
                }
                @Nullable SliceArc hit = hitSlice(lx, ly);
                if (hit != null) {
                    String id = hit.slice().id();
                    @Nullable String next = id.equals(selectedIdSignal.peek()) ? null : id;
                    selectedIdSignal.set(next);
                    if (selectListener != null) selectListener.accept(next != null ? hit.slice() : null);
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
            double norm = (((ang - arc.startRad()) % twoPi) + twoPi) % twoPi + arc.startRad();
            if (norm >= arc.startRad() && norm <= arc.endRad()) return arc;
        }
        return null;
    }
}
