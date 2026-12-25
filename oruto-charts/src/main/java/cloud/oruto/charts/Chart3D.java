package cloud.oruto.charts;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.charts.scale.AxisTick;
import cloud.oruto.charts.scale.ColorScale;
import cloud.oruto.charts.scale.LinearScale;
import cloud.oruto.charts.trace.Trace3d;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.component.ContainerWidget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.EventPhase;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.RoutedEventContext;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.ImageSampling;
import cloud.oruto.scene.Shadow;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.tree.DisplayListNode;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.scene3d.Camera3d;
import cloud.oruto.scene3d.OrbitCameraController;
import cloud.oruto.scene3d.PickHit3d;
import cloud.oruto.scene3d.Scene3d;
import cloud.oruto.scene3d.Viewport3D;
import cloud.oruto.scene3d.math.Mat4;
import cloud.oruto.scene3d.math.Ray;
import cloud.oruto.scene3d.math.Vec3;
import cloud.oruto.scene3d.math.Vec4;
import cloud.oruto.spi.external.ExternalPixelFrame;
import cloud.oruto.spi.gpu.GpuTextureFormat;
import cloud.oruto.text.FontFallbackChain;
import cloud.oruto.text.TextLayoutEngine;
import cloud.oruto.text.TextLayoutResult;
import cloud.oruto.widgets.theme.Theme;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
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

/// Interactive hardware Z-buffered 3D scientific chart embedding {@link Viewport3D} with adaptive back-wall
/// grid planes, crisp 2D projected axis labels, continuous {@link ColorScale} bar, legend toggling/isolation,
/// floating camera ModeBar, hover ray-picking HUD, and {@code :oruto-print} PDF export support.
///
/// Stationary charts register zero frame tickers and update strictly on demand.
@NotNullByDefault
public final class Chart3D extends ContainerWidget implements OverlayPainter {
    /// Outer logical padding.
    private static final float PAD = 12f;
    /// Color bar strip width when a continuous scale is active.
    private static final float COLORBAR_RESERVE = 64f;
    /// Double-click interval for legend isolation.
    private static final long DOUBLE_CLICK_NANOS = 350_000_000L;
    /// Per-thread pure-Java text layout engine for crisp 2D projected labels.
    private static final ThreadLocal<TextLayoutEngine> ENGINE = ThreadLocal.withInitial(TextLayoutEngine::new);

    /// Reactive plot model source.
    private final ReadableSignal<Plot3dModel> modelSource;
    /// Interactive orbit camera controller shared with {@link #viewport}.
    private OrbitCameraController cameraController;
    /// Inner 3D viewport handling GPU/software Z-buffer rendering and camera gestures.
    private final Viewport3D viewport;
    /// Hidden trace IDs toggled via the legend.
    private final Signal<@Unmodifiable Set<String>> hiddenIds = Signal.of(Set.of());
    /// Currently hovered 3D trace/point readout.
    private final Signal<@Nullable Hover3dInfo> hovered = Signal.of(null);
    /// Pointer coordinates in local widget space for tooltip anchoring.
    private float hoverX, hoverY;
    /// Optional hover listener callback.
    private @Nullable Consumer<@Nullable Hover3dInfo> hoverListener;
    /// Optional PDF export callback receiving a self-contained {@link Scene}.
    private @Nullable Consumer<Scene> pdfExporter;

    /// Cached compiled trace meshes keyed by {@code (model, hiddenIds)}.
    private @Nullable Plot3dModel cachedModel;
    private @Unmodifiable Set<String> cachedHidden = Set.of();
    private @Nullable Plot3dMeshBuilder.CompiledPlot compiled;

    /// Interactive hit boxes captured during the latest overlay paint.
    private List<LegendHit> legendHits = List.of();
    private List<ModeButtonHit> modeButtons = List.of();
    private Rect lastPlotRect = new Rect(0f, 0f, 480f, 340f);
    private boolean pointerDown;
    private long lastLegendClickNanos = Long.MIN_VALUE / 2;
    private @Nullable String lastLegendClickId;
    private @Unmodifiable Set<String> hiddenBeforeClick = Set.of();

    /// Creates a 3D chart from a reactive model source.
    private Chart3D(ReadableSignal<Plot3dModel> source) {
        this.modelSource = Objects.requireNonNull(source, "source");
        this.cameraController = defaultCamera();
        this.viewport = Viewport3D.orbit(this.cameraController, this::buildScene);
        children(this.viewport);
        style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surface())));
        onPointer(EventPhase.CAPTURING, this::handleCapturingPointer);
        onPointer(EventPhase.AT_TARGET, this::handleHoverPointer);
    }

    /// Creates a default isometric camera controller framing all three axes cleanly.
    public static OrbitCameraController defaultCamera() {
        return new OrbitCameraController(Vec3.ZERO, 4.6f, 0.72f, 0.48f, 42f).distanceBounds(1.6f, 18f);
    }

    /// Creates a 3D chart displaying a static {@link Plot3dModel}.
    public static Chart3D of(Plot3dModel model) {
        return new Chart3D(Signal.of(Objects.requireNonNull(model, "model")));
    }

    /// Creates a 3D chart reactively bound to a {@link ReadableSignal} of {@link Plot3dModel}.
    public static Chart3D controlled(ReadableSignal<Plot3dModel> model) {
        return new Chart3D(Objects.requireNonNull(model, "model"));
    }

    /// Replaces the initial framing of the attached orbit controller.
    public Chart3D camera(OrbitCameraController controller) {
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
    public Chart3D preferHardwareGpu(boolean value) {
        viewport.preferHardwareGpu(value);
        return this;
    }

    /// Returns whether hardware GPU 3D rendering is preferred.
    public boolean preferHardwareGpu() {
        return viewport.preferHardwareGpu();
    }

    /// Registers a listener notified whenever hover ray picking changes.
    public Chart3D onHover(@Nullable Consumer<@Nullable Hover3dInfo> listener) {
        this.hoverListener = listener;
        return this;
    }

    /// Enables the PDF export button in the floating ModeBar.
    public Chart3D onExportPdf(@Nullable Consumer<Scene> exporter) {
        this.pdfExporter = exporter;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Exposes the attached {@link OrbitCameraController}.
    public OrbitCameraController cameraController() {
        return cameraController;
    }

    /// Exposes the embedded {@link Viewport3D}.
    public Viewport3D viewport() {
        return viewport;
    }

    /// Switches camera to classic three-quarter isometric view.
    public Chart3D viewIsometric() {
        cameraController.target(Vec3.ZERO).azimuthRad(0.72f).elevationRad(0.48f).distance(4.6f);
        viewport.invalidateScene();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Switches camera to top-down XY view.
    public Chart3D viewTop() {
        cameraController.target(Vec3.ZERO).azimuthRad(0f).elevationRad(1.54f).distance(4.6f);
        viewport.invalidateScene();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Switches camera to front XZ view.
    public Chart3D viewFront() {
        cameraController.target(Vec3.ZERO).azimuthRad(0f).elevationRad(0.02f).distance(4.6f);
        viewport.invalidateScene();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Resets the camera to its initial framing.
    public Chart3D resetCamera() {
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
        Plot3dModel model = modelSource.peek();
        @Unmodifiable Set<String> hidden = hiddenIds.peek();
        Plot3dMeshBuilder.CompiledPlot cp = ensureCompiled(model, hidden);
        Rect full = new Rect(0f, 0f, logicalSize.width(), logicalSize.height());
        LayoutInfo layout = computeLayout(full, model, cp, fonts, locale);
        Scene3d scene3d = buildScene(cameraController.camera());

        int w = Math.max(1, Math.round(layout.plotRect().width()));
        int h = Math.max(1, Math.round(layout.plotRect().height()));
        var ch = viewport.surfaceChannel();
        long rev = ch.submit3d(w, h,
                (dev, enc, col, dep) -> {
                    // Snapshot fallback relies on lazy software pixel generation for PDF output.
                },
                () -> {
                    int[] px = new cloud.oruto.scene3d.Software3dRasterizer().render(scene3d, w, h);
                    MemorySegment seg = Arena.ofAuto().allocate((long) w * h * 4L, 8);
                    for (int i = 0; i < px.length; i++) {
                        int c = px[i];
                        long off = (long) i * 4L;
                        seg.set(java.lang.foreign.ValueLayout.JAVA_BYTE, off, (byte) ((c >>> 24) & 0xff));
                        seg.set(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 1, (byte) ((c >>> 16) & 0xff));
                        seg.set(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 2, (byte) ((c >>> 8) & 0xff));
                        seg.set(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 3, (byte) (c & 0xff));
                    }
                    return new ExternalPixelFrame(ch.viewRevision(), w, h, w * 4,
                            GpuTextureFormat.RGBA8_UNORM, true, seg, List.of());
                });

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

    /// Measures and places the embedded {@link Viewport3D} strictly inside the computed plot area.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
        float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 420f;
        Size size = limits.constrain(new Size(w, h));
        Plot3dModel model = modelSource.peek();
        Plot3dMeshBuilder.CompiledPlot cp = ensureCompiled(model, hiddenIds.peek());
        var env = environment();
        LayoutInfo layout = computeLayout(new Rect(0f, 0f, size.width(), size.height()),
                model, cp, env.get(TextWidget.FONTS), env.get(Environment.LOCALE));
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
        Plot3dModel model = modelSource.peek();
        @Unmodifiable Set<String> hidden = hiddenIds.peek();
        Plot3dMeshBuilder.CompiledPlot cp = ensureCompiled(model, hidden);
        LayoutInfo layout = computeLayout(area, model, cp, fonts, locale);
        lastPlotRect = layout.plotRect();
        paintOverlayContent(canvas, area, model, cp, layout, theme, fonts, locale, hidden, hovered.peek(), true);
    }

    /// Builds or reuses the compiled trace geometry cache.
    private Plot3dMeshBuilder.CompiledPlot ensureCompiled(Plot3dModel model, @Unmodifiable Set<String> hidden) {
        if (compiled == null || cachedModel != model || !Objects.equals(cachedHidden, hidden)) {
            cachedModel = model;
            cachedHidden = hidden;
            compiled = Plot3dMeshBuilder.compile(model, hidden);
        }
        return compiled;
    }

    /// Builds the live {@link Scene3d} for the current camera position and active theme.
    private Scene3d buildScene(Camera3d camera) {
        Plot3dModel model = modelSource.get();
        Plot3dMeshBuilder.CompiledPlot cp = ensureCompiled(model, hiddenIds.get());
        var env = environment();
        var p = Theme.from(env).palette();
        var locale = env.get(Environment.LOCALE);
        Color wallBase = p.surfaceSubtle().toSrgb();
        Color wallFill = Color.srgb(wallBase.c0(), wallBase.c1(), wallBase.c2(), 0.42f);
        Color grid = p.borderSubtle();
        Color spine = p.borderStrong();
        return Plot3dMeshBuilder.assembleScene(model, cp, camera, p.surface(), wallFill, grid, spine, locale);
    }

    /// Intercepts ModeBar and legend clicks before they reach {@link #viewport}.
    private void handleCapturingPointer(RoutedEventContext<PointerEvent> cx) {
        var ev = cx.event();
        var hits = runtime().lastHitTestSnapshot();
        var entry = hits == null ? null : hits.entry(this, null);
        if (entry == null) return;
        float lx = ev.x() - entry.worldBounds().x();
        float ly = ev.y() - entry.worldBounds().y();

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
                    handleLegendClick(leg.traceId(), ev.timestampNanos());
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
        Plot3dModel model = modelSource.peek();
        Plot3dMeshBuilder.CompiledPlot cp = ensureCompiled(model, hiddenIds.peek());
        Camera3d cam = cameraController.camera();
        Ray ray = cam.screenToRay(px / w, py / h, w / h);
        Scene3d scene3d = buildScene(cam);
        @Nullable PickHit3d hit = scene3d.pick(ray);
        @Nullable Hover3dInfo info = hit == null ? null : Plot3dMeshBuilder.decodePick(cp, hit, model);
        setHover(info);
    }

    /// Updates hover signal and notifies optional listener.
    private void setHover(@Nullable Hover3dInfo next) {
        @Nullable Hover3dInfo prev = hovered.peek();
        if (Objects.equals(prev, next)) return;
        hovered.set(next);
        if (hoverListener != null) hoverListener.accept(next);
    }

    /// Single-click toggles trace visibility; double-click isolates or restores all traces.
    private void handleLegendClick(String traceId, long nanos) {
        Plot3dModel model = modelSource.peek();
        boolean isDouble = traceId.equals(lastLegendClickId)
                && nanos - lastLegendClickNanos >= 0L
                && nanos - lastLegendClickNanos <= DOUBLE_CLICK_NANOS;
        if (isDouble) {
            var allIds = new LinkedHashSet<String>();
            for (Trace3d t : model.traces()) {
                if (t.showInLegend()) allIds.add(t.id());
            }
            var isolated = new LinkedHashSet<>(allIds);
            isolated.remove(traceId);
            boolean alreadyIsolated = hiddenBeforeClick.equals(isolated);
            hiddenIds.set(alreadyIsolated ? Set.of() : Set.copyOf(isolated));
            lastLegendClickId = null;
        } else {
            hiddenBeforeClick = hiddenIds.peek();
            lastLegendClickId = traceId;
            lastLegendClickNanos = nanos;
            var next = new LinkedHashSet<>(hiddenBeforeClick);
            if (!next.add(traceId)) next.remove(traceId);
            hiddenIds.set(Set.copyOf(next));
        }
        viewport.invalidateScene();
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Computes reserved bands for title, legend, optional color bar, and inner 3D plot rectangle.
    private LayoutInfo computeLayout(Rect area, Plot3dModel model, Plot3dMeshBuilder.CompiledPlot cp,
                                     FontFallbackChain fonts, Locale locale) {
        float top = PAD;
        if (!model.title().isEmpty()) top += 22f;
        if (!model.subtitle().isEmpty()) top += 16f;
        if (!model.title().isEmpty() || !model.subtitle().isEmpty()) top += 4f;

        float bottom = PAD;
        float right = PAD;
        boolean hasLegend = model.legendPosition() != LegendPosition.NONE
                && model.traces().stream().anyMatch(Trace3d::showInLegend);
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
    private void paintOverlayContent(Canvas canvas, Rect area, Plot3dModel model, Plot3dMeshBuilder.CompiledPlot cp,
                                     LayoutInfo layout, Theme theme, FontFallbackChain fonts, Locale locale,
                                     @Unmodifiable Set<String> hidden, @Nullable Hover3dInfo hoverInfo,
                                     boolean interactive) {
        var p = theme.palette();
        float y = PAD;
        if (!model.title().isEmpty()) {
            drawText(canvas, model.title(), PAD, y, 14f, 650f, p.textPrimary(), fonts, locale);
            y += 20f;
        }
        if (!model.subtitle().isEmpty()) {
            drawText(canvas, model.subtitle(), PAD, y, 11.5f, 400f, p.textSecondary(), fonts, locale);
            y += 16f;
        }

        // Legend chips.
        var hits = new ArrayList<LegendHit>();
        if (layout.hasLegend()) {
            paintLegend(canvas, area, model, layout, y, theme, fonts, locale, hidden, hits);
        }
        if (interactive) this.legendHits = hits;

        // Projected 2D axis ticks and titles.
        if (model.showAxesLabels()) {
            paintProjectedAxes(canvas, layout.plotRect(), model, cp.space(), p.textSecondary(), p.textPrimary(), fonts, locale);
        }

        // Optional continuous color bar.
        if (cp.colorBar() != null) {
            float barX = layout.plotRect().x() + layout.plotRect().width() + 12f;
            paintColorBar(canvas, barX, layout.plotRect().y() + 16f, 12f,
                    Math.max(48f, layout.plotRect().height() - 32f), cp.colorBar(), theme, fonts, locale);
        }

        // Floating ModeBar (interactive view only).
        var buttons = new ArrayList<ModeButtonHit>();
        if (interactive && model.showModeBar()) {
            paintModeBar(canvas, layout.plotRect(), theme, fonts, locale, buttons);
        }
        if (interactive) this.modeButtons = buttons;

        // Hover HUD tooltip.
        if (interactive && hoverInfo != null) {
            paintHoverHud(canvas, area, hoverInfo, model, cp.space(), theme, fonts, locale);
        }
    }

    /// Draws wrapping horizontal or stacked vertical legend items.
    private static void paintLegend(Canvas canvas, Rect area, Plot3dModel model, LayoutInfo layout, float startY,
                                    Theme theme, FontFallbackChain fonts, Locale locale,
                                    @Unmodifiable Set<String> hidden, List<LegendHit> hits) {
        var p = theme.palette();
        var engine = ENGINE.get();
        boolean vertical = model.legendPosition() == LegendPosition.RIGHT;
        float x = vertical ? layout.plotRect().x() + layout.plotRect().width()
                + (layout.hasColorBar() ? COLORBAR_RESERVE + 8f : 12f) : PAD;
        float y = model.legendPosition() == LegendPosition.BOTTOM
                ? layout.plotRect().y() + layout.plotRect().height() + 6f : startY;

        List<Trace3d> traces = model.traces();
        for (int i = 0; i < traces.size(); i++) {
            Trace3d t = traces.get(i);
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
    private void paintProjectedAxes(Canvas canvas, Rect plotRect, Plot3dModel model, Plot3dSpace space,
                                    Color tickColor, Color titleColor, FontFallbackChain fonts, Locale locale) {
        Camera3d cam = cameraController.camera();
        float w = plotRect.width(), h = plotRect.height();
        if (w <= 1f || h <= 1f) return;
        Mat4 vp = cam.viewProjectionMatrix(w / h);
        Vec3 camPos = cam.position();
        float hx = space.halfX(), hy = space.halfY(), hz = space.halfZ();
        float[] bw = space.backWallCoords(camPos);
        float bx = bw[0], by = bw[1], bz = bw[2];
        float fx = -bx, fy = -by, fz = -bz;

        var engine = ENGINE.get();
        List<AxisTick> xTicks = model.xAxis().scale().generateTicks(space.xRange(), model.xAxis().tickCountHint(), locale, model.xAxis().tickFormatter());
        List<AxisTick> yTicks = model.yAxis().scale().generateTicks(space.yRange(), model.yAxis().tickCountHint(), locale, model.yAxis().tickFormatter());
        List<AxisTick> zTicks = model.zAxis().scale().generateTicks(space.zRange(), model.zAxis().tickCountHint(), locale, model.zAxis().tickFormatter());

        float padOut = 0.14f;
        // X axis along front floor/ceiling edge.
        for (AxisTick t : xTicks) {
            float wx = (float) (-hx + 2.0 * hx * space.xScale().toNormalized(t.value(), space.xRange()));
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(wx, by, fz + (fz >= 0 ? padOut : -padOut)),
                    t.label(), 9.5f, 400f, tickColor, fonts, locale);
        }
        if (!model.xAxis().title().isEmpty()) {
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(0f, by, fz + (fz >= 0 ? 0.34f : -0.34f)),
                    model.xAxis().title(), 11f, 600f, titleColor, fonts, locale);
        }

        // Y axis along side floor/ceiling edge.
        for (AxisTick t : yTicks) {
            float wz = (float) (hy - 2.0 * hy * space.yScale().toNormalized(t.value(), space.yRange()));
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(fx + (fx >= 0 ? padOut : -padOut), by, wz),
                    t.label(), 9.5f, 400f, tickColor, fonts, locale);
        }
        if (!model.yAxis().title().isEmpty()) {
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(fx + (fx >= 0 ? 0.34f : -0.34f), by, 0f),
                    model.yAxis().title(), 11f, 600f, titleColor, fonts, locale);
        }

        // Z axis along front-left vertical edge.
        float zX = fx + (fx >= 0 ? padOut : -padOut);
        float zZ = bz + (bz >= 0 ? padOut : -padOut);
        for (AxisTick t : zTicks) {
            float wy = (float) (-hz + 2.0 * hz * space.zScale().toNormalized(t.value(), space.zRange()));
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(zX, wy, zZ),
                    t.label(), 9.5f, 400f, tickColor, fonts, locale);
        }
        if (!model.zAxis().title().isEmpty()) {
            drawProjectedLabel(canvas, engine, vp, plotRect, new Vec3(fx + (fx >= 0 ? 0.34f : -0.34f), (by + fy) * 0.5f, bz),
                    model.zAxis().title(), 11f, 600f, titleColor, fonts, locale);
        }
    }

    /// Projects one 3D point into 2D plot coordinates and draws centered crisp vector text if in front of the camera.
    private static void drawProjectedLabel(Canvas canvas, TextLayoutEngine engine, Mat4 vp, Rect plotRect,
                                           Vec3 world, String text, float fontSize, float weight, Color color,
                                           FontFallbackChain fonts, Locale locale) {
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

    /// Paints a continuous vertical {@link ColorScale} bar with nice numeric ticks.
    private static void paintColorBar(Canvas canvas, float x, float y, float barW, float barH,
                                      Plot3dMeshBuilder.ColorBarSpec spec, Theme theme,
                                      FontFallbackChain fonts, Locale locale) {
        var p = theme.palette();
        int steps = Math.max(16, Math.round(barH / 2f));
        float sliceH = barH / steps;
        for (int i = 0; i < steps; i++) {
            double t = 1.0 - (i + 0.5) / steps;
            canvas.fillRect(new Rect(x, y + i * sliceH, barW, sliceH + 0.6f), Brush.solid(spec.scale().sample(t)));
        }
        canvas.strokeRoundedRect(RoundedRect.of(x, y, barW, barH, 0f), 1f, Brush.solid(p.borderSubtle()));

        var engine = ENGINE.get();
        if (!spec.title().isEmpty()) {
            var titleLayout = ChartRenderer.shapeText(engine, fonts, spec.title(), 10f, p.textSecondary());
            canvas.drawGlyphRuns(titleLayout.glyphRuns(), x, y - 14f, Brush.solid(p.textSecondary()));
        }
        int tickCount = 5;
        for (int i = 0; i < tickCount; i++) {
            double frac = (double) i / (tickCount - 1);
            double val = spec.min() + (spec.max() - spec.min()) * frac;
            float ty = y + (float) ((1.0 - frac) * barH);
            String label = LinearScale.formatCompact(val, spec.max() - spec.min(), locale);
            var tl = ChartRenderer.shapeText(engine, fonts, label, 9.5f, p.textSecondary());
            canvas.drawGlyphRuns(tl.glyphRuns(), x + barW + 4f, ty - tl.extent().height() * 0.5f,
                    Brush.solid(p.textSecondary()));
        }
    }

    /// Paints the pure-vector floating top-right ModeBar for camera presets and optional PDF export.
    private void paintModeBar(Canvas canvas, Rect plotRect, Theme theme, FontFallbackChain fonts, Locale locale,
                              List<ModeButtonHit> out) {
        var p = theme.palette();
        var defs = new ArrayList<ModeDef>();
        defs.add(new ModeDef("Iso", this::viewIsometric));
        defs.add(new ModeDef("Top", this::viewTop));
        defs.add(new ModeDef("Front", this::viewFront));
        defs.add(new ModeDef("Reset", this::resetCamera));
        if (pdfExporter != null) {
            defs.add(new ModeDef("PDF", () -> {
                var exp = pdfExporter;
                if (exp != null) exp.accept(snapshotScene(new Size(680f, 460f)));
            }));
        }

        float h = 22f, gap = 4f;
        var engine = ENGINE.get();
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
        canvas.fillRoundedRect(barRect, Brush.solid(Color.srgb(p.surface().toSrgb().c0(), p.surface().toSrgb().c1(), p.surface().toSrgb().c2(), 0.85f)));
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
    private void paintHoverHud(Canvas canvas, Rect area, Hover3dInfo info, Plot3dModel model, Plot3dSpace space,
                               Theme theme, FontFallbackChain fonts, Locale locale) {
        var p = theme.palette();
        var engine = ENGINE.get();
        String head = info.pointLabel() != null ? info.traceName() + " · " + info.pointLabel() : info.traceName();
        String coords = String.format(Locale.ROOT, "X %s   Y %s   Z %s",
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
        canvas.drawShadow(card, Shadow.outer(0f, 6f, 16f, Color.argb8(0x30000000)));
        canvas.fillRoundedRect(card, Brush.solid(p.surface()));
        canvas.strokeRoundedRect(card, 1f, Brush.solid(p.borderSubtle()));
        Color dot = info.color() != null ? info.color() : p.accent();
        canvas.fillCircle(x + 12f, y + 6f + hLayout.extent().height() * 0.5f, 4f, Brush.solid(dot));
        canvas.drawGlyphRuns(hLayout.glyphRuns(), x + 21f, y + 6f, Brush.solid(p.textPrimary()));
        canvas.drawGlyphRuns(cLayout.glyphRuns(), x + 8f, y + 8f + hLayout.extent().height(), Brush.solid(p.textSecondary()));
    }

    /// Draws one crisp single-line label.
    private static void drawText(Canvas canvas, String text, float x, float y, float size, float weight,
                                 Color color, FontFallbackChain fonts, Locale locale) {
        var layout = ChartRenderer.shapeText(ENGINE.get(), fonts, text, size, color);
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
