package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.data.DataDecimator;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.trace.AreaTrace;
import org.glavo.oruto.charts.trace.BarTrace;
import org.glavo.oruto.charts.trace.CandlestickTrace;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.widgets.theme.Theme;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Interactive overview minimap and dual-handle horizontal range slider synchronized to a {@link Signal} X domain.
@NotNullByDefault
public final class RangeSliderStrip extends Widget implements OverlayPainter {
    /// Drag interaction mode.
    @NotNullByDefault
    private enum DragMode {
        NONE,
        LEFT_HANDLE,
        RIGHT_HANDLE,
        WINDOW
    }

    /// Hit target half-width around each grab handle.
    private static final float HANDLE_HIT_PX = 8f;
    /// Double-click reset threshold in nanoseconds.
    private static final long DOUBLE_CLICK_NANOS = 350_000_000L;

    /// Reactive plot model backing the miniature overview.
    private final ReadableSignal<CartesianPlotModel> modelSource;
    /// Shared X range signal updated by handle and window drags.
    private final Signal<@Nullable AxisRange> xRangeSignal;
    /// Optional hidden trace IDs signal matching the primary chart.
    private @Nullable ReadableSignal<@Unmodifiable Set<String>> hiddenTraces;
    /// Preferred logical strip height.
    private float stripHeight = 46f;
    /// Reusable primitive index buffer for zero-boxing overview decimation.
    private final DataDecimator.IndexBuffer indexBuf = new DataDecimator.IndexBuffer(512);

    /// Active drag state.
    private DragMode dragMode = DragMode.NONE;
    private int dragPointerId = -1;
    private float dragStartX;
    private @Nullable AxisRange dragStartRange;
    private @Nullable AxisRange lastFullRange;
    private float lastStripWidth;
    private long lastClickNanos = Long.MIN_VALUE / 2;

    /// Creates a strip bound to a reactive plot model and shared X range signal.
    private RangeSliderStrip(ReadableSignal<CartesianPlotModel> modelSource, Signal<@Nullable AxisRange> xRangeSignal) {
        this.modelSource = Objects.requireNonNull(modelSource, "modelSource");
        this.xRangeSignal = Objects.requireNonNull(xRangeSignal, "xRangeSignal");
        focusable(false);
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
    }

    /// Creates a range slider linked to a reactive {@link CartesianPlotModel}.
    public static RangeSliderStrip of(ReadableSignal<CartesianPlotModel> model, Signal<@Nullable AxisRange> xRange) {
        return new RangeSliderStrip(model, xRange);
    }

    /// Creates a range slider linked to a static {@link CartesianPlotModel}.
    public static RangeSliderStrip of(CartesianPlotModel model, Signal<@Nullable AxisRange> xRange) {
        return new RangeSliderStrip(Signal.of(Objects.requireNonNull(model, "model")), xRange);
    }

    /// Sets the preferred logical height of the slider strip.
    public RangeSliderStrip height(float logicalPx) {
        this.stripHeight = Math.max(24f, logicalPx);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Optionally hides the same traces hidden in the primary chart.
    public RangeSliderStrip hiddenTraces(@Nullable ReadableSignal<@Unmodifiable Set<String>> hidden) {
        this.hiddenTraces = hidden;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Watches model, theme, and X range changes while mounted.
    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            modelSource.get();
            xRangeSignal.get();
            Theme.from(environment());
            if (hiddenTraces != null) hiddenTraces.get();
        });
    }

    /// Releases any active pointer capture and clears drag flags on unmount.
    @Override
    protected void onUnmount() {
        if (dragPointerId >= 0) {
            runtime().inputDispatcher().releasePointerCapture(dragPointerId);
            dragPointerId = -1;
        }
        dragMode = DragMode.NONE;
        dragStartRange = null;
        super.onUnmount();
    }

    /// Requests full available width and {@link #stripHeight}.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
        var s = limits.constrain(new Size(w, stripHeight));
        return LayoutMetrics.of(s.width(), s.height());
    }

    /// Paints the miniature silhouette, dim curtains, active window border, and grab handles.
    @Override
    public void paintOverlay(Canvas canvas, Rect area) {
        float w = area.width();
        float h = area.height();
        if (w < 24f || h < 16f) return;

        var theme = Theme.from(environment());
        var palette = theme.palette();
        var model = modelSource.peek();
        @Unmodifiable Set<String> hidden = hiddenTraces != null ? hiddenTraces.peek() : Set.of();

        var auto = model.computeAutoRanges(hidden);
        AxisRange full = auto.x();
        AxisRange active = xRangeSignal.peek() != null ? xRangeSignal.peek() : full;
        lastFullRange = full;
        lastStripWidth = w;

        var bg = RoundedRect.of(0f, 0f, w, h, 5f);
        canvas.fillRoundedRect(bg, Brush.solid(palette.surfaceSubtle()));
        canvas.strokeRoundedRect(bg, 1f, Brush.solid(palette.borderSubtle()));

        // Render miniature silhouette of the first suitable primary trace.
        canvas.withClip(bg, clip -> paintOverviewSilhouette(clip, model, hidden, full, auto.y(), w, h, palette.accent()));

        // Clamp active window pixel edges.
        float wx0 = (float) Math.clamp(((active.min() - full.min()) / full.span()) * w, 0.0, w);
        float wx1 = (float) Math.clamp(((active.max() - full.min()) / full.span()) * w, wx0 + 2.0, w);

        var curtain = Brush.solid(ChartChrome.withAlpha(palette.overlayScrim(), 0.28f));
        if (wx0 > 0.5f) canvas.fillRect(new Rect(0f, 0f, wx0, h), curtain);
        if (wx1 < w - 0.5f) canvas.fillRect(new Rect(wx1, 0f, w - wx1, h), curtain);

        // Active window frame.
        canvas.strokeRoundedRect(RoundedRect.of(wx0, 0.5f, Math.max(2f, wx1 - wx0), h - 1f, 3f),
                1.5f, Brush.solid(palette.accent()));

        // Left & right grab handles.
        paintHandle(canvas, wx0, h, palette.surfaceElevated(), palette.accent());
        paintHandle(canvas, wx1, h, palette.surfaceElevated(), palette.accent());
    }

    /// Draws one crisp vertical grab pill centered at {@code x}.
    private static void paintHandle(Canvas canvas, float x, float h, Color fill, Color stroke) {
        float hw = 6f;
        float hh = Math.min(h - 6f, 22f);
        float hx = Math.clamp(x - hw * 0.5f, 0f, Float.MAX_VALUE);
        var pill = RoundedRect.of(hx, (h - hh) * 0.5f, hw, hh, 2.5f);
        canvas.fillRoundedRect(pill, Brush.solid(fill));
        canvas.strokeRoundedRect(pill, 1.2f, Brush.solid(stroke));
    }

    /// Renders a lightweight decimated silhouette of the primary data series.
    private void paintOverviewSilhouette(Canvas canvas, CartesianPlotModel model, Set<String> hidden,
                                         AxisRange fullX, AxisRange fullY, float w, float h, Color accent) {
        int buckets = Math.max(32, (int) Math.ceil(w * 0.5f));
        for (var trace : model.traces()) {
            if (hidden.contains(trace.id())) continue;
            @Nullable DoubleColumn xs = null;
            @Nullable DoubleColumn ys = null;
            boolean bar = false;
            switch (trace) {
                case LineTrace l -> { xs = l.x(); ys = l.y(); }
                case AreaTrace a -> { xs = a.x(); ys = a.y(); }
                case CandlestickTrace c -> { xs = c.x(); ys = c.close(); }
                case BarTrace b -> { xs = b.x(); ys = b.y(); bar = true; }
                default -> {}
            }
            if (xs == null || ys == null || xs.isEmpty() || ys.isEmpty()) continue;

            if (bar) {
                var brush = Brush.solid(ChartChrome.withAlpha(accent, 0.35f));
                int n = Math.min(xs.size(), ys.size());
                float bw = Math.max(1f, (w / Math.max(1, n)) * 0.7f);
                var xScale = model.xAxis().scale();
                var yScale = model.yAxis().scale();
                for (int i = 0; i < n; i++) {
                    double xv = xs.get(i), yv = ys.get(i);
                    double tx = xScale.toNormalized(xv, fullX);
                    double ty = yScale.toNormalized(yv, fullY);
                    if (!Double.isFinite(tx) || !Double.isFinite(ty)) continue;
                    float px = (float) (tx * w);
                    float py = (float) (h - ty * (h - 6f) - 3f);
                    canvas.fillRect(new Rect(px - bw * 0.5f, py, bw, Math.max(1f, h - py)), brush);
                }
                return;
            }

            DataDecimator.minMaxBuckets(xs, ys, fullX.min(), fullX.max(), buckets, indexBuf);
            if (indexBuf.size() < 2) return;
            var xScale = model.xAxis().scale();
            var yScale = model.yAxis().scale();
            var line = Path.builder();
            var fill = Path.builder();
            boolean inSeg = false;
            boolean anyDrawn = false;
            float firstX = 0f, lastX = 0f;
            for (int k = 0; k < indexBuf.size(); k++) {
                int idx = indexBuf.get(k);
                double tx = xScale.toNormalized(xs.get(idx), fullX);
                double ty = yScale.toNormalized(ys.get(idx), fullY);
                if (!Double.isFinite(tx) || !Double.isFinite(ty)) {
                    if (inSeg) {
                        fill.lineTo(lastX, h);
                        fill.lineTo(firstX, h);
                        fill.closePath();
                        inSeg = false;
                    }
                    continue;
                }
                float px = (float) (tx * w);
                float py = (float) (h - ty * (h - 8f) - 4f);
                if (!inSeg) {
                    line.moveTo(px, py);
                    fill.moveTo(px, h);
                    fill.lineTo(px, py);
                    firstX = px;
                    inSeg = true;
                    anyDrawn = true;
                } else {
                    line.lineTo(px, py);
                    fill.lineTo(px, py);
                }
                lastX = px;
            }
            if (inSeg) {
                fill.lineTo(lastX, h);
                fill.lineTo(firstX, h);
                fill.closePath();
            }
            if (anyDrawn) {
                canvas.fillPath(fill.build(), FillRule.NON_ZERO, Brush.solid(ChartChrome.withAlpha(accent, 0.14f)));
                canvas.strokePath(line.build(), Stroke.width(1.2f), Brush.solid(ChartChrome.withAlpha(accent, 0.72f)));
            }
            return;
        }
    }

    /// Processes handle drags, center window panning, track jump clicks, and double-click resets.
    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        @Nullable AxisRange full = lastFullRange;
        if (full == null || lastStripWidth <= 0f) return;
        var bounds = ChartChrome.worldBounds(this, runtime().lastHitTestSnapshot());
        if (bounds == null) return;
        var e = cx.event();
        float lx = e.x() - bounds.x();
        AxisRange active = xRangeSignal.peek() != null ? xRangeSignal.peek() : full;
        float wx0 = (float) (((active.min() - full.min()) / full.span()) * lastStripWidth);
        float wx1 = (float) (((active.max() - full.min()) / full.span()) * lastStripWidth);

        switch (e.action()) {
            case MOVE -> {
                if (dragPointerId == e.pointerId() && dragStartRange != null) {
                    applyDrag(lx, full);
                    cx.stopPropagation();
                    return;
                }
                if (Math.abs(lx - wx0) <= HANDLE_HIT_PX || Math.abs(lx - wx1) <= HANDLE_HIT_PX) {
                    style(s -> s.cursor(CursorShape.RESIZE_EW));
                } else if (lx > wx0 && lx < wx1) {
                    style(s -> s.cursor(CursorShape.GRAB));
                } else {
                    style(s -> s.cursor(CursorShape.POINTER));
                }
            }
            case DOWN -> {
                long delta = e.timestampNanos() - lastClickNanos;
                boolean isDouble = delta >= 0L && delta <= DOUBLE_CLICK_NANOS;
                lastClickNanos = e.timestampNanos();
                if (isDouble) {
                    lastClickNanos = Long.MIN_VALUE / 2;
                    xRangeSignal.set(null);
                    markDirty(DirtyDomain.PAINT);
                    cx.stopPropagation();
                    return;
                }
                if (Math.abs(lx - wx0) <= HANDLE_HIT_PX) {
                    dragMode = DragMode.LEFT_HANDLE;
                } else if (Math.abs(lx - wx1) <= HANDLE_HIT_PX) {
                    dragMode = DragMode.RIGHT_HANDLE;
                } else if (lx > wx0 && lx < wx1) {
                    dragMode = DragMode.WINDOW;
                } else {
                    // Jump center to clicked position preserving current span.
                    double clickX = full.min() + (lx / lastStripWidth) * full.span();
                    double half = active.span() * 0.5;
                    double lo = Math.max(full.min(), Math.min(full.max() - active.span(), clickX - half));
                    xRangeSignal.set(new AxisRange(lo, lo + active.span()));
                    markDirty(DirtyDomain.PAINT);
                    cx.stopPropagation();
                    return;
                }
                dragPointerId = e.pointerId();
                dragStartX = lx;
                dragStartRange = active;
                runtime().inputDispatcher().setPointerCapture(dragPointerId, this, null);
                cx.stopPropagation();
            }
            case UP, CANCEL -> {
                if (dragPointerId == e.pointerId()) {
                    runtime().inputDispatcher().releasePointerCapture(dragPointerId);
                    dragPointerId = -1;
                    dragMode = DragMode.NONE;
                    dragStartRange = null;
                    cx.stopPropagation();
                }
            }
            default -> {}
        }
    }

    /// Updates {@link #xRangeSignal} while dragging a handle or window.
    private void applyDrag(float lx, AxisRange full) {
        @Nullable AxisRange start = dragStartRange;
        if (start == null) return;
        double deltaX = ((lx - dragStartX) / lastStripWidth) * full.span();
        double minSpan = Math.max(1e-9, full.span() * 0.01);
        switch (dragMode) {
            case LEFT_HANDLE -> {
                double maxLo = start.max() - minSpan;
                double minLo = Math.min(full.min(), maxLo);
                double lo = Math.clamp(start.min() + deltaX, minLo, maxLo);
                xRangeSignal.set(AxisRange.safe(lo, start.max()));
            }
            case RIGHT_HANDLE -> {
                double minHi = start.min() + minSpan;
                double maxHi = Math.max(full.max(), minHi);
                double hi = Math.clamp(start.max() + deltaX, minHi, maxHi);
                xRangeSignal.set(AxisRange.safe(start.min(), hi));
            }
            case WINDOW -> {
                double span = start.span();
                double maxLo = Math.max(full.min(), full.max() - span);
                double lo = Math.clamp(start.min() + deltaX, full.min(), maxLo);
                xRangeSignal.set(AxisRange.safe(lo, lo + span));
            }
            case NONE -> {}
        }
        markDirty(DirtyDomain.PAINT);
    }
}
