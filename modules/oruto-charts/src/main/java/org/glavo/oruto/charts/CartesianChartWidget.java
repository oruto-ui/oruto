package org.glavo.oruto.charts;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.YAxisSlot;
import org.glavo.oruto.charts.trace.AreaTrace;
import org.glavo.oruto.charts.trace.BarTrace;
import org.glavo.oruto.charts.trace.CandlestickTrace;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.charts.trace.ScatterTrace;
import org.glavo.oruto.charts.trace.SweepTrace;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.ClickSequenceTracker;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.ScaleGestureRecognizer;
import org.glavo.oruto.core.input.ScaleUpdateEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.spi.surface.SoftwareRefreshHint;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.theme.Theme;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Interactive Plotly-style Cartesian chart widget supporting wheel zoom, smart 1D/2D box zoom,
/// panning, unified hover crosshairs, legend toggle/isolate, floating ModeBar, keyboard navigation,
/// multi-chart linked signals, and clean vector PDF scene snapshots.
@NotNullByDefault
public final class CartesianChartWidget extends Widget implements OverlayPainter {
    /// Minimum drag distance in logical pixels to trigger box zoom.
    private static final float MIN_BOX_DRAG_PX = 10f;

    /// Reactive plot model source.
    private final ReadableSignal<CartesianPlotModel> modelSource;
    /// Active X range signal (may be externally shared across charts).
    private Signal<@Nullable AxisRange> xRangeSignal = Signal.of(null);
    /// Active primary Y range signal (may be externally shared).
    private Signal<@Nullable AxisRange> yRangeSignal = Signal.of(null);
    /// Active secondary Y range signal.
    private Signal<@Nullable AxisRange> y2RangeSignal = Signal.of(null);
    /// Active point selection brushing signal.
    private Signal<@Nullable ChartSelection> selectionSignal = Signal.of(null);
    /// Optional listener notified when brush selection changes.
    private @Nullable Consumer<@Nullable ChartSelection> selectionListener;
    /// Optional listener invoked after commit when natural left/right margins change (for subplot alignment).
    private @Nullable Runnable naturalMarginsListener;
    /// Minimum left/right margins enforced for pixel-exact vertical subplot axis alignment.
    private float minLeftMargin;
    private float minRightMargin;
    /// Last reported natural margins.
    private float lastNaturalLeft;
    private float lastNaturalRight;
    /// Hovered data X coordinate signal (may be externally shared across linked charts).
    private Signal<@Nullable Double> hoverXSignal = Signal.of(null);
    /// Local hovered data Y coordinate for non-monotonic Euclidean scatter matching.
    private final Signal<@Nullable Double> hoverYSignal = Signal.of(null);
    /// Hidden trace identifiers mutated by legend click / double-click isolation.
    private final Signal<@Unmodifiable Set<String>> hiddenTraces;
    /// Currently active drag interaction tool.
    private final Signal<ChartTool> toolSignal = Signal.of(ChartTool.ZOOM_BOX);
    /// Optional PDF export callback enabled in the ModeBar.
    private @Nullable Consumer<Scene> pdfExporter;
    /// Optional frame stats listener reporting decimation compression.
    private @Nullable Consumer<ChartRenderStats> statsListener;

    /// Latest computed layout snapshot used for input hit-testing and coordinate conversion.
    private @Nullable ChartLayout lastLayout;
    /// Pointer capture identifier when dragging, or {@code -1} when idle.
    private int dragPointerId = -1;
    /// Whether the current drag is panning instead of box-zooming.
    private boolean dragIsPan;
    /// Drag start coordinates in chart-local pixels.
    private float dragStartX, dragStartY;
    /// Active box-zoom rectangle in chart-local pixels.
    private @Nullable Rect activeBoxZoom;
    /// Ranges captured at pan drag start for drift-free translation.
    private @Nullable AxisRange panStartX, panStartY, panStartY2;
    /// Whether Space is currently held to temporarily activate panning.
    private boolean spaceHeld;
    /// Whether pointer currently hovers inside the chart bounds.
    private boolean pointerInside;
    /// Index of the hovered ModeBar button, or {@code -1}.
    private int hoveredModeBarIndex = -1;
    /// Consecutive clicks on this surface.
    private final ClickSequenceTracker clicks = new ClickSequenceTracker(Duration.ofMillis(350), 6f, 16f);
    /// Legend click/double-click toggle and isolation state machine.
    private final ChartChrome.LegendClickState legendClicks = new ChartChrome.LegendClickState();
    /// Cached auto-ranges keyed by {@code (model, hiddenTraces)} to avoid rescanning large datasets on hover.
    private @Nullable CartesianPlotModel cachedAutoModel;
    private @Unmodifiable Set<String> cachedAutoHidden = Set.of();
    private @Nullable CartesianPlotModel.AutoRanges cachedAutoRanges;
    /// Retains only the latest viewport while hover and drag overlays change.
    private @Nullable ChartRenderer.Plot cachedPlot;
    /// Last reported stats signature to avoid spamming listeners with identical counts.
    private @Nullable ChartRenderStats lastReportedStats;
    /// Refresh hint recommended for the most recent overlay paint on e-paper media.
    private SoftwareRefreshHint lastRefreshHint = SoftwareRefreshHint.AUTO;

    /// Constructs a chart bound to a reactive plot model.
    private CartesianChartWidget(ReadableSignal<CartesianPlotModel> modelSource) {
        this.modelSource = Objects.requireNonNull(modelSource, "modelSource");
        this.hiddenTraces = Signal.of(modelSource.peek().initialHiddenTraceIds());
        focusable(true);
        style(s -> s.cursor(CursorShape.CROSSHAIR));
        addGestureRecognizer(ScaleGestureRecognizer.builder()
                .pointerFilter(e -> e.kind() == PointerKind.TOUCH)
                .canStart(e -> insidePlot(e.focalPointX(), e.focalPointY()))
                .onStart(e -> clicks.reset())
                .onUpdate(this::scalePlot)
                .onEnd(e -> repaintInteraction()).build());
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
        onKey(EventPhase.AT_TARGET, this::handleKey);
    }

    /// Creates an interactive chart displaying a static {@link CartesianPlotModel}.
    public static CartesianChartWidget of(CartesianPlotModel model) {
        return new CartesianChartWidget(Signal.of(Objects.requireNonNull(model, "model")));
    }

    /// Creates an interactive chart reacting live to updates on {@code model}.
    public static CartesianChartWidget controlled(ReadableSignal<CartesianPlotModel> model) {
        return new CartesianChartWidget(Objects.requireNonNull(model, "model"));
    }

    /// Binds the active zoomed X range to an external signal for multi-chart synchronization.
    public CartesianChartWidget xRange(Signal<@Nullable AxisRange> sharedXRange) {
        checkBeforeMount();
        this.xRangeSignal = Objects.requireNonNull(sharedXRange, "sharedXRange");
        return this;
    }

    /// Binds the active zoomed primary Y range to an external signal.
    public CartesianChartWidget yRange(Signal<@Nullable AxisRange> sharedYRange) {
        checkBeforeMount();
        this.yRangeSignal = Objects.requireNonNull(sharedYRange, "sharedYRange");
        return this;
    }

    /// Binds the active zoomed secondary Y range to an external signal.
    public CartesianChartWidget secondaryYRange(Signal<@Nullable AxisRange> sharedY2Range) {
        checkBeforeMount();
        this.y2RangeSignal = Objects.requireNonNull(sharedY2Range, "sharedY2Range");
        return this;
    }

    /// Binds the hovered X data coordinate to an external signal so linked charts sync crosshairs live.
    public CartesianChartWidget hoverX(Signal<@Nullable Double> sharedHoverX) {
        checkBeforeMount();
        this.hoverXSignal = Objects.requireNonNull(sharedHoverX, "sharedHoverX");
        return this;
    }

    /// Sets the initial drag tool ({@link ChartTool#ZOOM_BOX} or {@link ChartTool#PAN}).
    public CartesianChartWidget tool(ChartTool initialTool) {
        checkMutation();
        toolSignal.set(Objects.requireNonNull(initialTool, "initialTool"));
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables the ModeBar PDF export action delivering a clean vector {@link Scene} snapshot.
    public CartesianChartWidget onExportPDF(@Nullable Consumer<Scene> exporter) {
        checkMutation();
        this.pdfExporter = exporter;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Registers a listener receiving {@link ChartRenderStats} after rendering.
    public CartesianChartWidget onStats(@Nullable Consumer<ChartRenderStats> listener) {
        checkMutation();
        this.statsListener = listener;
        return this;
    }

    /// Binds active brush selection state to an external signal.
    public CartesianChartWidget selection(Signal<@Nullable ChartSelection> sharedSelection) {
        checkBeforeMount();
        this.selectionSignal = Objects.requireNonNull(sharedSelection, "sharedSelection");
        return this;
    }

    /// Registers a listener invoked whenever brush selection changes.
    public CartesianChartWidget onSelectionChange(@Nullable Consumer<@Nullable ChartSelection> listener) {
        checkMutation();
        this.selectionListener = listener;
        return this;
    }

    /// Enforces minimum left and right margins in logical pixels so stacked subplots align vertically.
    public CartesianChartWidget minMargins(float leftPx, float rightPx) {
        checkMutation();
        float l = Math.max(0f, leftPx);
        float r = Math.max(0f, rightPx);
        if (Math.abs(l - minLeftMargin) > 0.25f || Math.abs(r - minRightMargin) > 0.25f) {
            this.minLeftMargin = l;
            this.minRightMargin = r;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the active brush selection, or {@code null} when empty.
    public @Nullable ChartSelection activeSelection() {
        return selectionSignal.peek();
    }

    /// Clears the active brush selection.
    public void clearSelection() {
        if (selectionSignal.peek() != null) {
            selectionSignal.set(null);
            if (selectionListener != null) selectionListener.accept(null);
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Returns the reactive plot model source (used by {@link SubplotGridWidget}).
    ReadableSignal<CartesianPlotModel> modelSource() {
        return modelSource;
    }

    /// Returns the hidden traces signal (used by {@link SubplotGridWidget} and {@link RangeSliderStripWidget}).
    ReadableSignal<@Unmodifiable Set<String>> hiddenTracesSignal() {
        return hiddenTraces;
    }

    /// Registers a callback fired after commit when natural Y-axis margins change.
    void onNaturalMarginsChange(@Nullable Runnable listener) {
        this.naturalMarginsListener = listener;
    }

    /// Returns the currently active X range override ({@code null} when autoscaled).
    public @Nullable AxisRange activeXRange() {
        return xRangeSignal.peek();
    }

    /// Returns the currently active primary Y range override ({@code null} when autoscaled).
    public @Nullable AxisRange activeYRange() {
        return yRangeSignal.peek();
    }

    /// Returns the currently active secondary Y range override ({@code null} when autoscaled).
    public @Nullable AxisRange activeSecondaryYRange() {
        return y2RangeSignal.peek();
    }

    /// Returns the immutable set of trace IDs currently hidden via legend interaction.
    public @Unmodifiable Set<String> hiddenTraceIds() {
        return hiddenTraces.peek();
    }

    /// Returns the latest computed inner plot rectangle in chart-local coordinates, or {@link Rect#EMPTY}.
    public Rect plotAreaBounds() {
        return lastLayout != null ? lastLayout.plotRect : Rect.EMPTY;
    }

    /// Returns the latest computed layout snapshot for tests and diagnostics.
    @Nullable ChartLayout lastLayout() {
        return lastLayout;
    }

    /// Resets all zoomed axis overrides back to automatic domain fitting.
    public void resetAxes() {
        clicks.reset();
        Signal.batch(() -> {
            xRangeSignal.set(null);
            yRangeSignal.set(null);
            y2RangeSignal.set(null);
        });
        markDirty(DirtyDomain.PAINT);
    }

    /// Captures the current chart state (zoom, hidden traces, theme, locale, fonts) as a clean vector {@link Scene}.
    public Scene snapshotScene(Size logicalSize) {
        var env = environment();
        var view = new ChartViewState(xRangeSignal.peek(), yRangeSignal.peek(), y2RangeSignal.peek(),
                hiddenTraces.peek(), null, null, null, false, selectionSignal.peek(),
                minLeftMargin, minRightMargin);
        return ChartRenderer.renderScene(modelSource.peek(), logicalSize, Theme.from(env),
                env.get(TextWidget.FONTS), env.get(Environment.LOCALE), view);
    }

    /// Subscribes paint invalidation to model, sweep series, theme, zoom, hover, and legend signals while mounted.
    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            var model = modelSource.get();
            for (var trace : model.traces()) {
                if (trace instanceof SweepTrace sweep) {
                    sweep.series().revision().get();
                }
            }
            Theme.from(environment());
            xRangeSignal.get();
            yRangeSignal.get();
            y2RangeSignal.get();
            hoverXSignal.get();
            hoverYSignal.get();
            hiddenTraces.get();
            selectionSignal.get();
            toolSignal.get();
        });
    }

    /// Releases any active pointer capture and clears interaction flags on unmount.
    @Override
    protected void onUnmount() {
        legendClicks.reset();
        clicks.reset();
        if (dragPointerId >= 0) {
            runtime().inputDispatcher().releasePointerCapture(dragPointerId);
            dragPointerId = -1;
        }
        activeBoxZoom = null;
        spaceHeld = false;
        pointerInside = false;
        hoveredModeBarIndex = -1;
        cachedPlot = null;
        super.onUnmount();
    }

    /// Requests a comfortable default plot footprint while respecting parent flex constraints.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 680f;
        float h = Float.isFinite(limits.maxHeight()) ? Math.min(360f, limits.maxHeight()) : 320f;
        var s = limits.constrain(new Size(w, h));
        return LayoutMetrics.of(s.width(), s.height());
    }

    /// Returns the currently cached static background/trace DisplayList (for reuse verification).
    public org.glavo.oruto.scene.@Nullable DisplayList cachedBackgroundList() {
        return cachedPlot == null ? null : cachedPlot.background();
    }

    /// Returns the currently cached foreground axes DisplayList (for reuse verification).
    public org.glavo.oruto.scene.@Nullable DisplayList cachedAxesList() {
        return cachedPlot == null ? null : cachedPlot.axes();
    }

    /// Returns the software refresh hint suggested by the latest render pass (e.g. {@code FAST_PARTIAL} on e-paper sweep).
    public SoftwareRefreshHint lastRefreshHint() {
        return lastRefreshHint;
    }

    /// Delegates vector rendering to {@link ChartRenderer} and caches the frame's {@link ChartLayout}.
    @Override
    public void paintOverlay(Canvas canvas, Rect area) {
        var env = environment();
        var model = modelSource.peek();
        var hidden = hiddenTraces.peek();
        if (cachedAutoRanges == null || cachedAutoModel != model || !Objects.equals(cachedAutoHidden, hidden)) {
            cachedAutoModel = model;
            cachedAutoHidden = hidden;
            cachedAutoRanges = model.computeAutoRanges(hidden);
        }
        var view = new ChartViewState(
                xRangeSignal.peek(),
                yRangeSignal.peek(),
                y2RangeSignal.peek(),
                hidden,
                hoverXSignal.peek(),
                hoverYSignal.peek(),
                activeBoxZoom,
                true,
                selectionSignal.peek(),
                minLeftMargin,
                minRightMargin);
        var key = new ChartRenderer.PlotKey(model, area, Theme.from(env), env.get(TextWidget.FONTS),
                env.get(Environment.LOCALE), view, pdfExporter != null);
        if (cachedPlot == null || !cachedPlot.key.equals(key)) {
            cachedPlot = new ChartRenderer.Plot(key, cachedAutoRanges);
        }
        var layout = cachedPlot.draw(canvas, view, toolSignal.peek(), hoveredModeBarIndex, pointerInside);
        lastRefreshHint = env.get(Environment.DISPLAY_MEDIUM) == DisplayMedium.E_PAPER
                && cachedPlot.lastIncrementalSweepOnly()
                ? SoftwareRefreshHint.FAST_PARTIAL
                : SoftwareRefreshHint.AUTO;
        lastLayout = layout;
        if (naturalMarginsListener != null
                && (Math.abs(layout.naturalLeftMargin - lastNaturalLeft) > 0.5f
                        || Math.abs(layout.naturalRightMargin - lastNaturalRight) > 0.5f)) {
            lastNaturalLeft = layout.naturalLeftMargin;
            lastNaturalRight = layout.naturalRightMargin;
            var cb = naturalMarginsListener;
            runtime().scheduleAfterCommit(() -> {
                if (isMounted()) cb.run();
            });
        }
        if (statsListener != null && !layout.stats.equals(lastReportedStats)) {
            var reported = layout.stats;
            var listener = statsListener;
            lastReportedStats = reported;
            runtime().scheduleAfterCommit(() -> {
                if (isMounted()) listener.accept(reported);
            });
        }
    }

    /// Handles pointer hover, ModeBar buttons, legend toggle/isolate, wheel zoom, box zoom, pan, and double-click reset.
    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        @Nullable ChartLayout layout = lastLayout;
        if (layout == null) return;
        var e = cx.event();
        var bounds = ChartChrome.worldBounds(this, runtime().lastHitTestSnapshot());
        if (bounds == null) return;
        float lx = cx.localX();
        float ly = cx.localY();

        switch (e.action()) {
            case MOVE -> {
                boolean wasInside = pointerInside;
                pointerInside = lx >= 0 && ly >= 0 && lx < bounds.width() && ly < bounds.height();
                if (dragPointerId == e.pointerId()) {
                    handleDragMove(layout, lx, ly);
                    cx.stopPropagation();
                    return;
                }
                boolean dirty = pointerInside != wasInside;
                int nextHoverBtn = findModeBarButton(layout, lx, ly);
                if (nextHoverBtn != hoveredModeBarIndex) {
                    hoveredModeBarIndex = nextHoverBtn;
                    dirty = true;
                }
                if (layout.plotRect.contains(lx, ly)) {
                    double hx = layout.screenToX(lx);
                    double hy = layout.screenToY(ly, org.glavo.oruto.charts.scale.YAxisSlot.PRIMARY);
                    Signal.batch(() -> {
                        hoverXSignal.set(hx);
                        hoverYSignal.set(hy);
                    });
                    dirty = true;
                } else if (hoverXSignal.peek() != null) {
                    Signal.batch(() -> {
                        hoverXSignal.set(null);
                        hoverYSignal.set(null);
                    });
                    dirty = true;
                }
                if (dirty) markDirty(DirtyDomain.PAINT);
            }
            case LEAVE -> {
                pointerInside = false;
                hoveredModeBarIndex = -1;
                if (dragPointerId < 0) {
                    Signal.batch(() -> {
                        hoverXSignal.set(null);
                        hoverYSignal.set(null);
                    });
                }
                markDirty(DirtyDomain.PAINT);
            }
            case DOWN -> {
                runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
                // The first touch retains its interruptible capture until the pinch wins.
                if (dragPointerId >= 0) return;
                // 1. Check ModeBar buttons.
                int btnIdx = findModeBarButton(layout, lx, ly);
                if (btnIdx >= 0) {
                    invokeModeBarAction(layout.modeBarButtons.get(btnIdx).action(), layout);
                    cx.stopPropagation();
                    return;
                }
                // 2. Check Legend toggle / double-click isolate.
                for (var hit : layout.legendHits) {
                    if (hit.bounds().contains(lx, ly)) {
                        handleLegendClick(hit.traceId(), e);
                        cx.stopPropagation();
                        return;
                    }
                }
                // 3. Plot area drag or double-click reset.
                if (layout.plotRect.contains(lx, ly)) {
                    if (clicks.record(mountId(), e) == 2 && e.button() <= 1) {
                        resetAxes();
                        cx.stopPropagation();
                        return;
                    }
                    dragPointerId = e.pointerId();
                    dragIsPan = toolSignal.peek() == ChartTool.PAN || e.button() == 2 || e.button() == 3 || spaceHeld;
                    dragStartX = lx;
                    dragStartY = ly;
                    panStartX = layout.xRange;
                    panStartY = layout.yRange;
                    panStartY2 = layout.y2Range;
                    activeBoxZoom = null;
                    runtime().inputDispatcher().setPointerCapture(dragPointerId, this, null,
                            e.kind() == PointerKind.TOUCH ? PointerCaptureMode.INTERRUPTIBLE : PointerCaptureMode.EXCLUSIVE);
                    cx.stopPropagation();
                }
            }
            case UP -> {
                if (dragPointerId != e.pointerId()) return;
                runtime().inputDispatcher().releasePointerCapture(dragPointerId);
                dragPointerId = -1;
                if (!dragIsPan) {
                    if (toolSignal.peek() == ChartTool.BOX_SELECT) {
                        applyBoxSelect(layout, lx, ly);
                    } else {
                        applyBoxZoom(layout, lx, ly);
                    }
                }
                activeBoxZoom = null;
                panStartX = null;
                panStartY = null;
                panStartY2 = null;
                markDirty(DirtyDomain.PAINT);
                cx.stopPropagation();
            }
            case CANCEL -> {
                if (dragPointerId != e.pointerId()) return;
                runtime().inputDispatcher().releasePointerCapture(dragPointerId);
                dragPointerId = -1;
                activeBoxZoom = null;
                panStartX = panStartY = panStartY2 = null;
                clicks.reset();
                repaintInteraction();
            }
            case MAGNIFY -> {
                if (!layout.plotRect.contains(lx, ly) || e.gestureScale() == 1f) return;
                zoomAroundPoint(layout, lx, ly, 1.0 / e.gestureScale());
                cx.preventDefault();
                cx.stopPropagation();
            }
            case SCROLL -> {
                if (!layout.plotRect.contains(lx, ly)) return;
                double delta = e.scrollDeltaY();
                if (delta == 0.0) return;
                double factor = delta > 0.0 ? 1.15 : (1.0 / 1.15);
                zoomAroundPoint(layout, lx, ly, factor);
                cx.preventDefault();
                cx.stopPropagation();
            }
            default -> {}
        }
    }

    /// Handles keyboard pan, zoom, reset, and box-zoom cancellation when focused.
    private void handleKey(RoutedEventContext<KeyEvent> cx) {
        var e = cx.event();
        if (e.physicalKey() == PhysicalKey.SPACE) {
            spaceHeld = e.action() == KeyAction.DOWN;
            return;
        }
        if (e.action() != KeyAction.DOWN) return;
        @Nullable ChartLayout layout = lastLayout;
        if (layout == null) return;

        if (e.physicalKey() == PhysicalKey.ESCAPE) {
            boolean handled = false;
            if (activeBoxZoom != null || dragPointerId >= 0) {
                if (dragPointerId >= 0) {
                    runtime().inputDispatcher().releasePointerCapture(dragPointerId);
                    dragPointerId = -1;
                }
                activeBoxZoom = null;
                markDirty(DirtyDomain.PAINT);
                handled = true;
            }
            if (selectionSignal.peek() != null) {
                clearSelection();
                handled = true;
            }
            if (handled) {
                cx.stopPropagation();
                return;
            }
        }

        switch (e.physicalKey()) {
            case LEFT -> panByFraction(layout, -0.10, 0.0);
            case RIGHT -> panByFraction(layout, 0.10, 0.0);
            case UP -> panByFraction(layout, 0.0, 0.10);
            case DOWN -> panByFraction(layout, 0.0, -0.10);
            case HOME, DIGIT_0 -> resetAxes();
            default -> {
                @Nullable String t = e.text();
                if ("+".equals(t) || "=".equals(t)) {
                    zoomAroundPoint(layout, layout.plotRect.centerX(), layout.plotRect.centerY(), 1.0 / 1.25);
                } else if ("-".equals(t)) {
                    zoomAroundPoint(layout, layout.plotRect.centerX(), layout.plotRect.centerY(), 1.25);
                } else {
                    return;
                }
            }
        }
        cx.preventDefault();
        cx.stopPropagation();
    }

    /// Updates either the box-zoom marquee or translated pan ranges during active drag.
    private void handleDragMove(ChartLayout layout, float lx, float ly) {
        var pr = layout.plotRect;
        float cx = Math.clamp(lx, pr.x(), pr.maxX());
        float cy = Math.clamp(ly, pr.y(), pr.maxY());
        if (dragIsPan && panStartX != null && panStartY != null) {
            double dxNorm = -(lx - dragStartX) / Math.max(1f, pr.width());
            double dyNormRaw = (ly - dragStartY) / Math.max(1f, pr.height());
            if (layout.xSpec.inverted()) dxNorm = -dxNorm;
            double dyNorm = layout.ySpec.inverted() ? -dyNormRaw : dyNormRaw;
            double dy2Norm = layout.y2Spec != null && layout.y2Spec.inverted() ? -dyNormRaw : dyNormRaw;
            AxisRange nx = layout.xSpec.scale().panNormalized(panStartX, dxNorm);
            AxisRange ny = layout.ySpec.scale().panNormalized(panStartY, dyNorm);
            @Nullable AxisRange ny2 = (panStartY2 != null && layout.y2Spec != null)
                    ? layout.y2Spec.scale().panNormalized(panStartY2, dy2Norm) : null;
            Signal.batch(() -> {
                xRangeSignal.set(nx);
                yRangeSignal.set(ny);
                if (ny2 != null) y2RangeSignal.set(ny2);
            });
        } else {
            float x0 = Math.min(dragStartX, cx);
            float y0 = Math.min(dragStartY, cy);
            activeBoxZoom = new Rect(x0, y0, Math.abs(cx - dragStartX), Math.abs(cy - dragStartY));
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Applies smart 1D/2D zoom when releasing a box-zoom drag inside the plot area.
    private void applyBoxZoom(ChartLayout layout, float lx, float ly) {
        var pr = layout.plotRect;
        float cx = Math.clamp(lx, pr.x(), pr.maxX());
        float cy = Math.clamp(ly, pr.y(), pr.maxY());
        float dx = Math.abs(cx - dragStartX);
        float dy = Math.abs(cy - dragStartY);
        if (dx < MIN_BOX_DRAG_PX && dy < MIN_BOX_DRAG_PX) return;

        boolean zoomX = dx >= MIN_BOX_DRAG_PX;
        boolean zoomY = dy >= MIN_BOX_DRAG_PX;
        Signal.batch(() -> {
            if (zoomX) {
                double x0 = layout.screenToX(Math.min(dragStartX, cx));
                double x1 = layout.screenToX(Math.max(dragStartX, cx));
                if (Double.isFinite(x0) && Double.isFinite(x1) && Math.abs(x1 - x0) > 1e-12) {
                    xRangeSignal.set(new AxisRange(Math.min(x0, x1), Math.max(x0, x1)));
                }
            }
            if (zoomY) {
                double y0 = layout.screenToY(Math.max(dragStartY, cy), org.glavo.oruto.charts.scale.YAxisSlot.PRIMARY);
                double y1 = layout.screenToY(Math.min(dragStartY, cy), org.glavo.oruto.charts.scale.YAxisSlot.PRIMARY);
                if (Double.isFinite(y0) && Double.isFinite(y1) && Math.abs(y1 - y0) > 1e-12) {
                    yRangeSignal.set(new AxisRange(Math.min(y0, y1), Math.max(y0, y1)));
                }
                if (layout.y2Range != null && layout.y2Spec != null) {
                    double sy0 = layout.screenToY(Math.max(dragStartY, cy), org.glavo.oruto.charts.scale.YAxisSlot.SECONDARY);
                    double sy1 = layout.screenToY(Math.min(dragStartY, cy), org.glavo.oruto.charts.scale.YAxisSlot.SECONDARY);
                    if (Double.isFinite(sy0) && Double.isFinite(sy1) && Math.abs(sy1 - sy0) > 1e-12) {
                        y2RangeSignal.set(new AxisRange(Math.min(sy0, sy1), Math.max(sy0, sy1)));
                    }
                }
            }
        });
    }

    /// Zooms X, primary Y, and optional secondary Y around pixel anchor {@code (px, py)}.
    private void zoomAroundPoint(ChartLayout layout, float px, float py, double factor) {
        transformPlot(layout, px, py, 0, 0, factor);
    }

    /// Translates active ranges by normalized fractions of the current viewport span.
    private void panByFraction(ChartLayout layout, double dxNorm, double dyNorm) {
        transformPlot(layout, 0, 0, dxNorm, dyNorm, 1);
    }

    /// Structural teardown already invalidates the old frame.
    private void repaintInteraction() {
        if (!isMounted()) return;
        switch (runtime().currentPhase()) {
            case IDLE, EVENT_BATCH, POST_COMMIT_EFFECTS -> markDirty(DirtyDomain.PAINT);
            default -> {}
        }
    }

    /// Checks the centroid in chart-local coordinates.
    private boolean insidePlot(float x, float y) {
        @Nullable var bounds = ChartChrome.worldBounds(this, runtime().lastHitTestSnapshot());
        return lastLayout != null && bounds != null && lastLayout.plotRect.contains(x - bounds.x(), y - bounds.y());
    }

    /// Keeps the domain point under the moving centroid fixed to the fingers.
    private void scalePlot(ScaleUpdateEvent event) {
        @Nullable var layout = lastLayout;
        @Nullable var bounds = ChartChrome.worldBounds(this, runtime().lastHitTestSnapshot());
        if (layout == null || bounds == null || layout.plotRect.isEmpty()) return;
        if (event.focalDeltaX() == 0 && event.focalDeltaY() == 0 && event.scaleDelta() == 1) return;
        transformPlot(layout, event.focalPointX() - bounds.x(), event.focalPointY() - bounds.y(),
                -event.focalDeltaX() / layout.plotRect.width(), event.focalDeltaY() / layout.plotRect.height(),
                1.0 / event.scaleDelta());
    }

    /// Combines pan and zoom in one publication, including samples arriving before the next paint.
    private void transformPlot(ChartLayout layout, float px, float py, double dx, double dy, double factor) {
        var plot = layout.plotRect;
        if (plot.isEmpty()) return;
        double x = (px - plot.x()) / plot.width();
        double y = (plot.maxY() - py) / plot.height();
        var nx = transformAxis(layout.xSpec, Objects.requireNonNullElse(xRangeSignal.peek(), layout.xRange), x, dx, factor);
        var ny = transformAxis(layout.ySpec, Objects.requireNonNullElse(yRangeSignal.peek(), layout.yRange), y, dy, factor);
        @Nullable var ny2 = layout.y2Range != null && layout.y2Spec != null
                ? transformAxis(layout.y2Spec, Objects.requireNonNullElse(y2RangeSignal.peek(), layout.y2Range), y, dy, factor)
                : null;
        Signal.batch(() -> {
            xRangeSignal.set(nx);
            yRangeSignal.set(ny);
            if (ny2 != null) y2RangeSignal.set(ny2);
        });
        markDirty(DirtyDomain.PAINT);
    }

    /// Translates first, then zooms about the new focal point in the scale's visual space.
    private static AxisRange transformAxis(AxisSpec spec, AxisRange range, double focal, double delta, double factor) {
        var scale = spec.scale();
        if (delta != 0) range = scale.panNormalized(range, spec.inverted() ? -delta : delta);
        if (factor == 1) return range;
        double anchor = scale.fromNormalized(spec.inverted() ? 1 - focal : focal, range);
        return scale.zoomRange(range, anchor, factor);
    }

    /// Handles single-click visibility toggle and double-click trace isolation/restore in the legend.
    private void handleLegendClick(String traceId, PointerEvent event) {
        var model = modelSource.peek();
        var allIds = new ArrayList<String>(model.traces().size());
        for (var trace : model.traces()) {
            allIds.add(trace.id());
        }
        hiddenTraces.set(legendClicks.onClick(traceId, event, hiddenTraces.peek(), allIds));
        markDirty(DirtyDomain.PAINT);
    }

    /// Evaluates interior point indices inside the brushed marquee rectangle and updates {@link #selectionSignal}.
    private void applyBoxSelect(ChartLayout layout, float lx, float ly) {
        var pr = layout.plotRect;
        float cx = Math.clamp(lx, pr.x(), pr.maxX());
        float cy = Math.clamp(ly, pr.y(), pr.maxY());
        float dx = Math.abs(cx - dragStartX);
        float dy = Math.abs(cy - dragStartY);
        if (dx < 6f && dy < 6f) {
            clearSelection();
            return;
        }
        double x0 = layout.screenToX(Math.min(dragStartX, cx));
        double x1 = layout.screenToX(Math.max(dragStartX, cx));
        double y0 = layout.screenToY(Math.max(dragStartY, cy), YAxisSlot.PRIMARY);
        double y1 = layout.screenToY(Math.min(dragStartY, cy), YAxisSlot.PRIMARY);
        if (!Double.isFinite(x0) || !Double.isFinite(x1) || !Double.isFinite(y0) || !Double.isFinite(y1)) return;
        var xBounds = AxisRange.safe(Math.min(x0, x1), Math.max(x0, x1));
        var yBounds = AxisRange.safe(Math.min(y0, y1), Math.max(y0, y1));
        @Nullable AxisRange y2Bounds = null;
        if (layout.y2Range != null && layout.y2Spec != null) {
            double sy0 = layout.screenToY(Math.max(dragStartY, cy), YAxisSlot.SECONDARY);
            double sy1 = layout.screenToY(Math.min(dragStartY, cy), YAxisSlot.SECONDARY);
            if (Double.isFinite(sy0) && Double.isFinite(sy1)) {
                y2Bounds = AxisRange.safe(Math.min(sy0, sy1), Math.max(sy0, sy1));
            }
        }

        var model = modelSource.peek();
        var hidden = hiddenTraces.peek();
        var map = new java.util.LinkedHashMap<String, int[]>();
        for (var trace : model.traces()) {
            if (hidden.contains(trace.id())) continue;
            AxisRange targetY = (trace.yAxis() == YAxisSlot.SECONDARY && y2Bounds != null) ? y2Bounds : yBounds;
            int[] matched = collectSelectedIndices(trace, xBounds, targetY);
            if (matched.length > 0) map.put(trace.id(), matched);
        }
        var selection = map.isEmpty() ? null : new ChartSelection(xBounds, yBounds, y2Bounds, map);
        selectionSignal.set(selection);
        if (selectionListener != null) selectionListener.accept(selection);
    }

    /// Collects sorted primitive indices belonging to {@code trace} inside {@code xBounds x yBounds}.
    private static int[] collectSelectedIndices(org.glavo.oruto.charts.trace.Trace trace,
                                                AxisRange xBounds, AxisRange yBounds) {
        var buf = new org.glavo.oruto.charts.data.DataDecimator.IndexBuffer(64);
        switch (trace) {
            case ScatterTrace s -> {
                for (int i = 0; i < s.pointCount(); i++) {
                    if (xBounds.contains(s.x().get(i)) && yBounds.contains(s.y().get(i))) buf.add(i);
                }
            }
            case LineTrace l -> {
                for (int i = 0; i < l.pointCount(); i++) {
                    if (xBounds.contains(l.x().get(i)) && yBounds.contains(l.y().get(i))) buf.add(i);
                }
            }
            case AreaTrace a -> {
                for (int i = 0; i < a.pointCount(); i++) {
                    if (xBounds.contains(a.x().get(i)) && yBounds.contains(a.y().get(i))) buf.add(i);
                }
            }
            case BarTrace b -> {
                for (int i = 0; i < b.pointCount(); i++) {
                    double yv = b.y().get(i);
                    double lo = Math.min(0.0, yv), hi = Math.max(0.0, yv);
                    if (xBounds.contains(b.x().get(i)) && hi >= yBounds.min() && lo <= yBounds.max()) buf.add(i);
                }
            }
            case CandlestickTrace c -> {
                for (int i = 0; i < c.pointCount(); i++) {
                    if (xBounds.contains(c.x().get(i))
                            && c.high().get(i) >= yBounds.min() && c.low().get(i) <= yBounds.max()) buf.add(i);
                }
            }
            default -> {}
        }
        return buf.toArray();
    }

    /// Dispatches one ModeBar button action.
    private void invokeModeBarAction(ChartLayout.ModeBarAction action, ChartLayout layout) {
        switch (action) {
            case ZOOM_BOX -> toolSignal.set(ChartTool.ZOOM_BOX);
            case PAN -> toolSignal.set(ChartTool.PAN);
            case BOX_SELECT -> toolSignal.set(ChartTool.BOX_SELECT);
            case ZOOM_IN -> zoomAroundPoint(layout, layout.plotRect.centerX(), layout.plotRect.centerY(), 1.0 / 1.25);
            case ZOOM_OUT -> zoomAroundPoint(layout, layout.plotRect.centerX(), layout.plotRect.centerY(), 1.25);
            case RESET_AXES -> resetAxes();
            case EXPORT_PDF -> {
                if (pdfExporter != null) {
                    pdfExporter.accept(snapshotScene(new Size(layout.bounds.width(), layout.bounds.height())));
                }
            }
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Finds the ModeBar button index under local coordinates {@code (lx, ly)}, or {@code -1}.
    private static int findModeBarButton(ChartLayout layout, float lx, float ly) {
        for (int i = 0; i < layout.modeBarButtons.size(); i++) {
            if (layout.modeBarButtons.get(i).bounds().contains(lx, ly)) return i;
        }
        return -1;
    }
}
