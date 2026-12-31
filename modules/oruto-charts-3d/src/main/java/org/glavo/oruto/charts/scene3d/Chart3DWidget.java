package org.glavo.oruto.charts.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.ChartChrome;
import org.glavo.oruto.charts.ChartRenderer;
import org.glavo.oruto.charts.LegendPosition;
import org.glavo.oruto.charts.StatisticalSeriesPainter;
import org.glavo.oruto.charts.scale.AxisTick;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.scale.LinearScale;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene3d.Camera3D;
import org.glavo.oruto.scene3d.OrbitCameraController;
import org.glavo.oruto.scene3d.PickHit3D;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Viewport3DWidget;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.math.Vec4;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.Theme;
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

/// Interactive hardware Z-buffered 3D scientific chart embedding {@link Viewport3DWidget} with adaptive back-wall
/// grid planes, crisp 2D projected axis labels, continuous {@link ColorScale} bar, legend toggling/isolation,
/// floating camera ModeBar, hover ray-picking HUD, and {@code :oruto-print} PDF export support.
///
/// Stationary charts register zero frame tickers and update strictly on demand.
@NotNullByDefault
public final class Chart3DWidget extends ContainerWidget implements OverlayPainter {
    /// Outer logical padding.
    private static final float PAD = 12f;
    /// Color bar strip width when a continuous scale is active.
    private static final float COLORBAR_RESERVE = 64f;

    /// Reactive plot model source.
    private final ReadableSignal<Plot3DModel> modelSource;
    /// Interactive orbit camera controller shared with {@link #viewport}.
    private OrbitCameraController cameraController;
    /// Inner 3D viewport handling GPU/software Z-buffer rendering and camera gestures.
    private final Viewport3DWidget viewport;
    /// Hidden trace IDs toggled via the legend.
    private final Signal<@Unmodifiable Set<String>> hiddenIds;
    /// Currently hovered 3D trace/point readout.
    private final Signal<@Nullable Hover3DInfo> hovered = Signal.of(null);
    /// Pointer coordinates in local widget space for tooltip anchoring.
    private float hoverX, hoverY;
    /// Optional hover listener callback.
    private @Nullable Consumer<@Nullable Hover3DInfo> hoverListener;
    /// Optional PDF export callback receiving a self-contained {@link Scene}.
    private @Nullable Consumer<Scene> pdfExporter;

    /// Cached compiled trace meshes keyed by {@code (model, hiddenIds)}.
    private @Nullable Plot3DModel cachedModel;
    private @Unmodifiable Set<String> cachedHidden = Set.of();
    private @Nullable Plot3DMeshBuilder.CompiledPlot compiled;

    /// Interactive hit boxes captured during the latest overlay paint.
    private List<LegendHit> legendHits = List.of();
    private List<ModeButtonHit> modeButtons = List.of();
    private Rect lastPlotRect = new Rect(0f, 0f, 480f, 340f);
    private boolean pointerDown;
    private final ChartChrome.LegendClickState legendClicks = new ChartChrome.LegendClickState();

    /// Creates a 3D chart from a reactive model source.
    private Chart3DWidget(ReadableSignal<Plot3DModel> source) {
        this.modelSource = Objects.requireNonNull(source, "source");
        this.hiddenIds = Signal.of(initialHiddenIds(source.peek()));
        this.cameraController = defaultCamera();
        this.viewport = Viewport3DWidget.orbit(this.cameraController, this::buildScene);
        this.viewport.onCameraChanged(() -> {
            if (isMounted()) markDirty(DirtyDomain.PAINT);
        });
        children(this.viewport);
        style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surface())));
        onPointer(EventPhase.CAPTURING, this::handleCapturingPointer);
        onPointer(EventPhase.AT_TARGET, this::handleHoverPointer);
    }

    /// Collects IDs of traces configured with {@link Trace3D#initiallyVisible()} set to {@code false}.
    private static @Unmodifiable Set<String> initialHiddenIds(Plot3DModel model) {
        var hidden = new LinkedHashSet<String>();
        for (Trace3D t : model.traces()) {
            if (!t.initiallyVisible()) hidden.add(t.id());
        }
        return hidden.isEmpty() ? Set.of() : Set.copyOf(hidden);
    }

    /// Creates a default isometric camera controller framing all three axes cleanly.
    public static OrbitCameraController defaultCamera() {
        return new OrbitCameraController(Vec3.ZERO, 4.6f, 0.72f, 0.48f, 42f).distanceBounds(1.6f, 18f);
    }

    /// Creates a 3D chart displaying a static {@link Plot3DModel}.
    public static Chart3DWidget of(Plot3DModel model) {
        return new Chart3DWidget(Signal.of(Objects.requireNonNull(model, "model")));
    }

    /// Creates a 3D chart reactively bound to a {@link ReadableSignal} of {@link Plot3DModel}.
    public static Chart3DWidget controlled(ReadableSignal<Plot3DModel> model) {
        return new Chart3DWidget(Objects.requireNonNull(model, "model"));
    }

    /// Replaces the initial framing of the attached orbit controller.
    public Chart3DWidget camera(OrbitCameraController controller) {
        checkMutation();
        Objects.requireNonNull(controller, "controller");
        cameraController
                .target(controller.target())
                .distance(controller.distance())
                .azimuthRad(controller.azimuthRad())
                .elevationRad(controller.elevationRad())
                .fovYDegrees(controller.fovYDegrees());
        viewport.invalidateScene();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Selects hardware GPU 3D rendering (with lazy software fallback) or forces pure-Java software Z-buffering.
    public Chart3DWidget preferHardwareGPU(boolean value) {
        checkMutation();
        viewport.preferHardwareGPU(value);
        return this;
    }

    /// Returns whether hardware GPU 3D rendering is preferred.
    public boolean preferHardwareGPU() {
        return viewport.preferHardwareGPU();
    }

    /// Registers a listener notified whenever hover ray picking changes.
    public Chart3DWidget onHover(@Nullable Consumer<@Nullable Hover3DInfo> listener) {
        checkMutation();
        this.hoverListener = listener;
        return this;
    }

    /// Enables the PDF export button in the floating ModeBar.
    public Chart3DWidget onExportPDF(@Nullable Consumer<Scene> exporter) {
        checkMutation();
        this.pdfExporter = exporter;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Exposes the attached {@link OrbitCameraController}.
    public OrbitCameraController cameraController() {
        return cameraController;
    }

    /// Exposes the embedded {@link Viewport3DWidget}.
    public Viewport3DWidget viewport() {
        return viewport;
    }

    /// Switches camera to classic three-quarter isometric view.
    public Chart3DWidget viewIsometric() {
        cameraController.target(Vec3.ZERO).azimuthRad(0.72f).elevationRad(0.48f).distance(4.6f);
        viewport.invalidateScene();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Switches camera to top-down XY view.
    public Chart3DWidget viewTop() {
        cameraController.target(Vec3.ZERO).azimuthRad(0f).elevationRad(1.54f).distance(4.6f);
        viewport.invalidateScene();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Switches camera to front XZ view.
    public Chart3DWidget viewFront() {
        cameraController.target(Vec3.ZERO).azimuthRad(0f).elevationRad(0.02f).distance(4.6f);
        viewport.invalidateScene();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Resets the camera to its initial framing.
    public Chart3DWidget resetCamera() {
        viewport.resetView();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the currently hidden trace identifiers.
    public @Unmodifiable Set<String> hiddenTraceIds() {
        return hiddenIds.peek();
    }

    /// Captures a complete composite {@link Scene} containing the rendered 3D surface image
    /// and crisp vector 2D overlays (title, projected axis ticks/titles, legend, color bar) for {@code :oruto-print}.
    public Scene snapshotScene(Size logicalSize) {
        var env = environment();
        var theme = Theme.from(env);
        var fonts = env.get(TextWidget.FONTS);
        var locale = env.get(Environment.LOCALE);
        Plot3DModel model = modelSource.peek();
        @Unmodifiable Set<String> hidden = hiddenIds.peek();
        Plot3DMeshBuilder.CompiledPlot cp = ensureCompiled(model, hidden);
        Rect full = new Rect(0f, 0f, logicalSize.width(), logicalSize.height());
        LayoutInfo layout = computeLayout(full, model, cp);

        int w = Math.max(1, Math.round(layout.plotRect().width()));
        int h = Math.max(1, Math.round(layout.plotRect().height()));
        var ch = viewport.surfaceChannel();
        long rev = viewport.ensureSurfaceReady(w, h);
        if (isMounted() && (w != Math.round(lastPlotRect.width()) || h != Math.round(lastPlotRect.height()))) {
            viewport.markDirty(DirtyDomain.PAINT);
        }

        var dl = DisplayList.record(c -> {
            c.fillRect(full, Brush.solid(theme.palette().surface()));
            c.drawExternalSurface(ch.viewId(), rev, layout.plotRect(), ImageSampling.LINEAR, 1f);
            paintOverlayContent(c, full, model, cp, layout, theme, fonts, locale, hidden, null, false);
        });
        return Scene.of(0L, logicalSize, 1f, theme.palette().surface(), new DisplayListNode(1L, Point.ZERO, dl));
    }

    /// Subscribes to model, hidden trace, hover, and theme changes.
    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            modelSource.get();
            hiddenIds.get();
            hovered.get();
            Theme.from(environment());
        });
        watchLayout(() -> {
            modelSource.get();
            hiddenIds.get();
        });
    }

    /// Measures and places the embedded {@link Viewport3DWidget} strictly inside the computed plot area.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
        float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 420f;
        Size size = limits.constrain(new Size(w, h));
        Plot3DModel model = modelSource.peek();
        Plot3DMeshBuilder.CompiledPlot cp = ensureCompiled(model, hiddenIds.peek());
        var env = environment();
        LayoutInfo layout = computeLayout(new Rect(0f, 0f, size.width(), size.height()), model, cp);
        lastPlotRect = layout.plotRect();
        cx.layout(viewport, BoxConstraints.tightFor(
                Math.max(1f, layout.plotRect().width()),
                Math.max(1f, layout.plotRect().height())), false);
        cx.place(viewport, layout.plotRect().x(), layout.plotRect().y());
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Paints crisp 2D overlays (title, legend, projected axis labels, ColorBar, ModeBar, hover HUD) over {@link #viewport}.
    @Override
    public void paintOverlay(Canvas canvas, Rect area) {
        var env = environment();
        var theme = Theme.from(env);
        var fonts = env.get(TextWidget.FONTS);
        var locale = env.get(Environment.LOCALE);
        Plot3DModel model = modelSource.peek();
        @Unmodifiable Set<String> hidden = hiddenIds.peek();
        Plot3DMeshBuilder.CompiledPlot cp = ensureCompiled(model, hidden);
        LayoutInfo layout = computeLayout(area, model, cp);
        lastPlotRect = layout.plotRect();
        paintOverlayContent(canvas, area, model, cp, layout, theme, fonts, locale, hidden, hovered.peek(), true);
    }

    /// Builds or reuses the compiled trace geometry cache.
    private Plot3DMeshBuilder.CompiledPlot ensureCompiled(Plot3DModel model, @Unmodifiable Set<String> hidden) {
        if (compiled == null || cachedModel != model || !Objects.equals(cachedHidden, hidden)) {
            cachedModel = model;
            cachedHidden = hidden;
            compiled = Plot3DMeshBuilder.compile(model, hidden);
        }
        return compiled;
    }

    /// Builds the live {@link Scene3D} for the current camera position and active theme.
    private Scene3D buildScene(Camera3D camera) {
        Plot3DModel model = modelSource.get();
        Plot3DMeshBuilder.CompiledPlot cp = ensureCompiled(model, hiddenIds.get());
        var env = environment();
        var p = Theme.from(env).palette();
        var locale = env.get(Environment.LOCALE);
        Color wallFill = ChartChrome.withAlpha(p.surfaceSubtle(), 0.42f);
        Color grid = p.borderSubtle();
        Color spine = p.borderStrong();
        return Plot3DMeshBuilder.assembleScene(model, cp, camera, p.surface(), wallFill, grid, spine, locale);
    }

    /// Intercepts ModeBar and legend clicks before they reach {@link #viewport}.
    private void handleCapturingPointer(RoutedEventContext<PointerEvent> cx) {
        var ev = cx.event();
        Rect bounds = ChartChrome.worldBounds(this, runtime().lastHitTestSnapshot());
        if (bounds == null) return;
        float lx = ev.x() - bounds.x();
        float ly = ev.y() - bounds.y();

        if (ev.action() == PointerAction.DOWN && ev.button() <= 1) {
            for (ModeButtonHit btn : modeButtons) {
                if (btn.bounds().contains(lx, ly)) {
                    btn.action().run();
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
            }
            for (LegendHit leg : legendHits) {
                if (leg.bounds().contains(lx, ly)) {
                    handleLegendClick(leg.traceId(), ev);
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
            }
            pointerDown = true;
            setHover(null);
        } else if (ev.action() == PointerAction.UP || ev.action() == PointerAction.CANCEL) {
            pointerDown = false;
        } else if (ev.action() == PointerAction.MOVE) {
            if (!pointerDown && lastPlotRect.contains(lx, ly)) {
                hoverX = lx;
                hoverY = ly;
                updateHoverPick(lx - lastPlotRect.x(), ly - lastPlotRect.y());
            } else if (!pointerDown) {
                setHover(null);
            }
        } else if (ev.action() == PointerAction.LEAVE) {
            pointerDown = false;
            setHover(null);
        }
    }

    /// Clears hover when pointer exits or moves over non-plot overlay regions.
    private void handleHoverPointer(RoutedEventContext<PointerEvent> cx) {
        if (cx.event().action() == PointerAction.LEAVE) {
            setHover(null);
        }
    }

    /// Performs ray picking inside {@link #lastPlotRect} and updates {@link #hovered}.
    private void updateHoverPick(float px, float py) {
        float w = lastPlotRect.width();
        float h = lastPlotRect.height();
        if (w <= 1f || h <= 1f) {
            setHover(null);
            return;
        }
        Plot3DModel model = modelSource.peek();
        Plot3DMeshBuilder.CompiledPlot cp = ensureCompiled(model, hiddenIds.peek());
        Camera3D cam = cameraController.camera();
        Ray ray = cam.screenToRay(px / w, py / h, w / h);
        var pickScene = new Scene3D(cam, model.lights(), Color.TRANSPARENT, cp.traceNodes());
        @Nullable PickHit3D hit = pickScene.pick(ray);
        @Nullable Hover3DInfo info = hit == null ? null : Plot3DMeshBuilder.decodePick(cp, hit, model);
        setHover(info);
    }

    /// Updates hover signal and notifies optional listener.
    private void setHover(@Nullable Hover3DInfo next) {
        @Nullable Hover3DInfo prev = hovered.peek();
        if (Objects.equals(prev, next)) return;
        hovered.set(next);
        if (hoverListener != null) hoverListener.accept(next);
    }

    /// Ends any partial legend click sequence.
    @Override
    protected void onUnmount() {
        legendClicks.reset();
        super.onUnmount();
    }

    /// Single-click toggles trace visibility; double-click isolates or restores all traces.
    private void handleLegendClick(String traceId, PointerEvent event) {
        Plot3DModel model = modelSource.peek();
        var allIds = new ArrayList<String>(model.traces().size());
        for (Trace3D t : model.traces()) {
            if (t.showInLegend()) allIds.add(t.id());
        }
        hiddenIds.set(legendClicks.onClick(traceId, event, hiddenIds.peek(), allIds));
        viewport.invalidateScene();
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Computes reserved bands for title, legend, optional color bar, and inner 3D plot rectangle.
    private LayoutInfo computeLayout(Rect area, Plot3DModel model, Plot3DMeshBuilder.CompiledPlot cp) {
        float top = PAD;
        if (!model.title().isEmpty()) top += 22f;
        if (!model.subtitle().isEmpty()) top += 16f;
        if (!model.title().isEmpty() || !model.subtitle().isEmpty()) top += 4f;

        float bottom = PAD;
        float right = PAD;
        boolean hasLegend = model.legendPosition() != LegendPosition.NONE
                && model.traces().stream().anyMatch(Trace3D::showInLegend);
        if (hasLegend && model.legendPosition() == LegendPosition.TOP) {
            top += 24f;
        } else if (hasLegend && model.legendPosition() == LegendPosition.BOTTOM) {
            bottom += 24f;
        } else if (hasLegend && model.legendPosition() == LegendPosition.RIGHT) {
            right += 112f;
        }
        if (cp.colorBar() != null) {
            right += COLORBAR_RESERVE;
        }

        float plotW = Math.max(40f, area.width() - PAD - right);
        float plotH = Math.max(40f, area.height() - top - bottom);
        return new LayoutInfo(new Rect(PAD, top, plotW, plotH), hasLegend, cp.colorBar() != null);
    }

    /// Renders all 2D overlay layers cleanly onto {@code canvas}.
    private void paintOverlayContent(Canvas canvas, Rect area, Plot3DModel model, Plot3DMeshBuilder.CompiledPlot cp,
                                     LayoutInfo layout, Theme theme, FontFallbackChain fonts, Locale locale,
                                     @Unmodifiable Set<String> hidden, @Nullable Hover3DInfo hoverInfo,
                                     boolean interactive) {
        var p = theme.palette();
        float y = PAD;
        if (!model.title().isEmpty()) {
            drawText(canvas, model.title(), PAD, y, 14f, p.textPrimary(), fonts);
            y += 20f;
        }
        if (!model.subtitle().isEmpty()) {
            drawText(canvas, model.subtitle(), PAD, y, 11.5f, p.textSecondary(), fonts);
            y += 16f;
        }

        // Legend chips.
        var hits = new ArrayList<LegendHit>();
        if (layout.hasLegend()) {
            paintLegend(canvas, area, model, layout, y, theme, fonts, hidden, hits);
        }
        if (interactive) this.legendHits = hits;

        // Projected 2D axis ticks and titles.
        if (model.showAxesLabels()) {
            paintProjectedAxes(canvas, layout.plotRect(), model, cp.space(), p.textSecondary(), p.textPrimary(), fonts, locale);
        }

        // Optional continuous color bar.
        if (cp.colorBar() != null) {
            float barX = layout.plotRect().x() + layout.plotRect().width() + 12f;
            StatisticalSeriesPainter.paintColorBar(canvas,
                    new Rect(barX, layout.plotRect().y() + 16f, 12f, Math.max(48f, layout.plotRect().height() - 32f)),
                    cp.colorBar().min(), cp.colorBar().max(), cp.colorBar().scale(), cp.colorBar().title(),
                    null, ChartChrome.textEngine(), fonts, locale, p);
        }

        // Floating ModeBar (interactive view only).
        var buttons = new ArrayList<ModeButtonHit>();
        if (interactive && model.showModeBar()) {
            paintModeBar(canvas, area, layout.plotRect(), theme, fonts, buttons);
        }
        if (interactive) this.modeButtons = buttons;

        // Hover HUD tooltip.
        if (interactive && hoverInfo != null) {
            paintHoverHud(canvas, area, hoverInfo, cp.space(), theme, fonts, locale);
        }
    }

    /// Draws wrapping horizontal or stacked vertical legend items.
    private static void paintLegend(Canvas canvas, Rect area, Plot3DModel model, LayoutInfo layout, float startY,
                                    Theme theme, FontFallbackChain fonts,
                                    @Unmodifiable Set<String> hidden, List<LegendHit> hits) {
        var p = theme.palette();
        var engine = ChartChrome.textEngine();
        boolean vertical = model.legendPosition() == LegendPosition.RIGHT;
        float x = vertical ? layout.plotRect().x() + layout.plotRect().width()
                + (layout.hasColorBar() ? COLORBAR_RESERVE + 8f : 12f) : PAD;
        float y = model.legendPosition() == LegendPosition.BOTTOM
                ? layout.plotRect().y() + layout.plotRect().height() + 6f : startY;

        List<Trace3D> traces = model.traces();
        for (int i = 0; i < traces.size(); i++) {
            Trace3D t = traces.get(i);
            if (!t.showInLegend()) continue;
            boolean isHidden = hidden.contains(t.id());
            Color c = t.color() != null ? t.color() : model.palette().colorAt(i);
            var textLayout = ChartRenderer.shapeText(engine, fonts, t.name(), 11.5f,
                    isHidden ? p.textDisabled() : p.textPrimary());
            float chipW = 14f + textLayout.extent().width() + 8f;
            if (!vertical && x + chipW > area.width() - PAD && x > PAD) {
                x = PAD;
                y += 18f;
            }
            var chipRect = new Rect(x, y, chipW, 18f);
            Color dot = isHidden ? p.border() : c;
            Color ink = isHidden ? p.textDisabled() : p.textPrimary();
            canvas.fillRoundedRect(RoundedRect.of(x + 2f, y + 4f, 10f, 10f, 3f), Brush.solid(dot));
            canvas.drawGlyphRuns(textLayout.glyphRuns(), x + 15f, y + (18f - textLayout.extent().height()) * 0.5f,
                    Brush.solid(ink));
            hits.add(new LegendHit(t.id(), chipRect));
            if (vertical) y += 20f;
            else x += chipW + 6f;
        }
    }

    /// Projects tick endpoints and axis titles through {@code camera.viewProjectionMatrix(aspect)} onto 2D pixels.
    private void paintProjectedAxes(Canvas canvas, Rect plotRect, Plot3DModel model, Plot3DSpace space,
                                    Color tickColor, Color titleColor, FontFallbackChain fonts, Locale locale) {
        Camera3D cam = cameraController.camera();
        float w = plotRect.width(), h = plotRect.height();
        if (w <= 1f || h <= 1f) return;
        Mat4 vp = cam.viewProjectionMatrix(w / h);
        Vec3 camPos = cam.position();
        float hx = space.halfX(), hy = space.halfY(), hz = space.halfZ();
        float[] bw = space.backWallCoords(camPos);
        float bx = bw[0], by = bw[1], bz = bw[2];
        float fx = -bx, fy = -by, fz = -bz;

        var engine = ChartChrome.textEngine();
        List<AxisTick> xTicks = model.xAxis().scale().generateTicks(space.xRange(), model.xAxis().tickCountHint(), locale, model.xAxis().tickFormatter());
        List<AxisTick> yTicks = model.yAxis().scale().generateTicks(space.yRange(), model.yAxis().tickCountHint(), locale, model.yAxis().tickFormatter());
        List<AxisTick> zTicks = model.zAxis().scale().generateTicks(space.zRange(), model.zAxis().tickCountHint(), locale, model.zAxis().tickFormatter());

        float padOut = 0.14f;
        // X axis along front floor/ceiling edge.
        for (AxisTick t : xTicks) {
            float wx = (float) (-hx + 2.0 * hx * space.xScale().toNormalized(t.value(), space.xRange()));
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(wx, by, fz + (fz >= 0 ? padOut : -padOut)),
                    t.label(), 9.5f, tickColor, fonts);
        }
        if (!model.xAxis().title().isEmpty()) {
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(0f, by, fz + (fz >= 0 ? 0.34f : -0.34f)),
                    model.xAxis().title(), 11f, titleColor, fonts);
        }

        // Y axis along side floor/ceiling edge.
        for (AxisTick t : yTicks) {
            float wz = (float) (hy - 2.0 * hy * space.yScale().toNormalized(t.value(), space.yRange()));
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(fx + (fx >= 0 ? padOut : -padOut), by, wz),
                    t.label(), 9.5f, tickColor, fonts);
        }
        if (!model.yAxis().title().isEmpty()) {
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(fx + (fx >= 0 ? 0.34f : -0.34f), by, 0f),
                    model.yAxis().title(), 11f, titleColor, fonts);
        }

        // Z axis along front-left vertical edge.
        float zX = fx + (fx >= 0 ? padOut : -padOut);
        float zZ = bz + (bz >= 0 ? padOut : -padOut);
        for (AxisTick t : zTicks) {
            float wy = (float) (-hz + 2.0 * hz * space.zScale().toNormalized(t.value(), space.zRange()));
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(zX, wy, zZ),
                    t.label(), 9.5f, tickColor, fonts);
        }
        if (!model.zAxis().title().isEmpty()) {
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(fx + (fx >= 0 ? 0.34f : -0.34f), (by + fy) * 0.5f, bz),
                    model.zAxis().title(), 11f, titleColor, fonts);
        }
    }

    /// Projects one 3D point into 2D plot coordinates and draws centered crisp vector text if in front of the camera.
    private static void drawProjectedLabel(Canvas canvas, TextLayoutEngine engine, Mat4 vp, Rect plotRect,
                                           Vec3 world, String text, float fontSize, Color color,
                                           FontFallbackChain fonts) {
        Vec4 clip = vp.transformVec4(Vec4.of(world, 1f));
        if (clip.w() <= 1e-4f || clip.z() < 0f) return;
        float invW = 1f / clip.w();
        float sx = plotRect.x() + (clip.x() * invW * 0.5f + 0.5f) * plotRect.width();
        float sy = plotRect.y() + (0.5f - clip.y() * invW * 0.5f) * plotRect.height();
        if (sx < plotRect.x() - 24f || sx > plotRect.x() + plotRect.width() + 24f
                || sy < plotRect.y() - 16f || sy > plotRect.y() + plotRect.height() + 16f) {
            return;
        }
        TextLayoutResult layout = ChartRenderer.shapeText(engine, fonts, text, fontSize, color);
        canvas.drawGlyphRuns(layout.glyphRuns(),
                sx - layout.extent().width() * 0.5f,
                sy - layout.extent().height() * 0.5f,
                Brush.solid(color));
    }

    /// Paints the pure-vector floating top-right ModeBar for camera presets and optional PDF export.
    private void paintModeBar(Canvas canvas, Rect area, Rect plotRect, Theme theme, FontFallbackChain fonts,
                              List<ModeButtonHit> out) {
        var p = theme.palette();
        var defs = new ArrayList<ModeDef>();
        defs.add(new ModeDef("Iso", this::viewIsometric));
        defs.add(new ModeDef("Top", this::viewTop));
        defs.add(new ModeDef("Front", this::viewFront));
        defs.add(new ModeDef("Reset", this::resetCamera));
        if (pdfExporter != null) {
            Size exportSize = new Size(Math.max(1f, area.width()), Math.max(1f, area.height()));
            defs.add(new ModeDef("PDF", () -> {
                var exp = pdfExporter;
                if (exp != null) exp.accept(snapshotScene(exportSize));
            }));
        }

        float h = 22f, gap = 4f;
        var engine = ChartChrome.textEngine();
        float totalW = gap;
        var widths = new float[defs.size()];
        for (int i = 0; i < defs.size(); i++) {
            var tl = ChartRenderer.shapeText(engine, fonts, defs.get(i).label(), 10f, p.textPrimary());
            widths[i] = Math.max(30f, tl.extent().width() + 12f);
            totalW += widths[i] + gap;
        }
        float x = plotRect.x() + plotRect.width() - totalW - 6f;
        float y = plotRect.y() + 6f;
        var barRect = RoundedRect.of(x, y, totalW, h + 4f, 6f);
        canvas.fillRoundedRect(barRect, Brush.solid(ChartChrome.withAlpha(p.surface(), 0.85f)));
        canvas.strokeRoundedRect(barRect, 1f, Brush.solid(p.borderSubtle()));

        float cx = x + gap;
        for (int i = 0; i < defs.size(); i++) {
            var r = new Rect(cx, y + 2f, widths[i], h);
            var tl = ChartRenderer.shapeText(engine, fonts, defs.get(i).label(), 10f, p.textPrimary());
            canvas.drawGlyphRuns(tl.glyphRuns(),
                    r.x() + (r.width() - tl.extent().width()) * 0.5f,
                    r.y() + (r.height() - tl.extent().height()) * 0.5f,
                    Brush.solid(p.textPrimary()));
            out.add(new ModeButtonHit(r, defs.get(i).action()));
            cx += widths[i] + gap;
        }
    }

    /// Paints an elevated hover tooltip card clamped strictly inside the chart bounds.
    private void paintHoverHud(Canvas canvas, Rect area, Hover3DInfo info, Plot3DSpace space,
                               Theme theme, FontFallbackChain fonts, Locale locale) {
        var p = theme.palette();
        var engine = ChartChrome.textEngine();
        String head = info.pointLabel() != null ? info.traceName() + " · " + info.pointLabel() : info.traceName();
        String coords = String.format(locale, "X %s   Y %s   Z %s",
                LinearScale.formatCompact(info.x(), space.xRange().span(), locale),
                LinearScale.formatCompact(info.y(), space.yRange().span(), locale),
                LinearScale.formatCompact(info.z(), space.zRange().span(), locale));
        var hLayout = ChartRenderer.shapeText(engine, fonts, head, 11f, p.textPrimary());
        var cLayout = ChartRenderer.shapeText(engine, fonts, coords, 10.5f, p.textSecondary());
        float w = Math.max(hLayout.extent().width() + 18f, cLayout.extent().width()) + 16f;
        float h = hLayout.extent().height() + cLayout.extent().height() + 14f;
        float x = hoverX + 14f;
        float y = hoverY - h - 10f;
        if (x + w > area.width() - 6f) x = Math.max(6f, hoverX - w - 12f);
        if (y < 6f) y = Math.min(area.height() - h - 6f, hoverY + 14f);

        var card = RoundedRect.of(x, y, w, h, 8f);
        ChartChrome.paintTooltipBox(canvas, card, p);
        Color dot = info.color() != null ? info.color() : p.accent();
        canvas.fillCircle(x + 12f, y + 6f + hLayout.extent().height() * 0.5f, 4f, Brush.solid(dot));
        canvas.drawGlyphRuns(hLayout.glyphRuns(), x + 21f, y + 6f, Brush.solid(p.textPrimary()));
        canvas.drawGlyphRuns(cLayout.glyphRuns(), x + 8f, y + 8f + hLayout.extent().height(), Brush.solid(p.textSecondary()));
    }

    /// Draws one crisp single-line label.
    private static void drawText(Canvas canvas, String text, float x, float y, float size,
                                 Color color, FontFallbackChain fonts) {
        var layout = ChartRenderer.shapeText(ChartChrome.textEngine(), fonts, text, size, color);
        canvas.drawGlyphRuns(layout.glyphRuns(), x, y, Brush.solid(color));
    }

    /// Computed chart layout zones.
    @NotNullByDefault
    private record LayoutInfo(Rect plotRect, boolean hasLegend, boolean hasColorBar) {}

    /// Interactive legend chip hit rectangle.
    @NotNullByDefault
    private record LegendHit(String traceId, Rect bounds) {}

    /// Floating ModeBar button entry.
    @NotNullByDefault
    private record ModeButtonHit(Rect bounds, Runnable action) {}

    /// ModeBar button label and action pair.
    @NotNullByDefault
    private record ModeDef(String label, Runnable action) {}
}
