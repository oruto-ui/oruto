package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Affine;
import cloud.oruto.base.geometry.CornerRadii;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.BooleanSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.FrameTicker;
import cloud.oruto.core.animation.Easing;
import cloud.oruto.core.animation.SpringSpec;
import cloud.oruto.core.component.ContainerWidget;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.component.Switch;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.EventPhase;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.RoutedEventContext;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.style.SpringTransition;
import cloud.oruto.core.style.StyleBuilder;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.style.StyleSheet;
import cloud.oruto.core.style.TweenTransition;
import cloud.oruto.core.widgets.Alignment;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.ImageFit;
import cloud.oruto.core.widgets.ImageWidget;
import cloud.oruto.core.widgets.MeshWidget;
import cloud.oruto.core.widgets.Stack;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.image.ImageFormat;
import cloud.oruto.scene.BlendMode;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.scene.ColorStop;
import cloud.oruto.scene.Gradient;
import cloud.oruto.scene.GradientInterpolation;
import cloud.oruto.scene.GradientSpread;
import cloud.oruto.scene.ImageSampling;
import cloud.oruto.scene.LayerSpec;
import cloud.oruto.scene.OpticalGlassSpec;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Shadow;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.TriangleMesh;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.text.WritingMode;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.ComboBox;
import cloud.oruto.widgets.ToggleSwitch;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;

/// Graphics, optical glass, interactive Bezier vectors, stress benchmark, springs, and image codecs page.
@NotNullByDefault
final class GraphicsPage {
    /// Utility container only.
    private GraphicsPage() {}

    /// Builds the Graphics & Motion exhibition page.
    static Widget build(GalleryState state, DemoImageStore imageStore, Supplier<String> backendLabel) {
        var m = state.messages();
        var header = GalleryComponents.pageHeader(m.grTitle(), null, null);

        var meshCard = opticalGlassCard(state);
        var midRow = Flex.create(FlexDirection.INLINE).gap(16f).crossAxisAlignment(CrossAxisAlignment.START).children(
                FlexItem.grow(1).applyTo(vectorLabCard(state)),
                FlexItem.grow(1).applyTo(benchmarkCard(state)));
        var botRow = Flex.create(FlexDirection.INLINE).gap(16f).crossAxisAlignment(CrossAxisAlignment.START).children(
                FlexItem.grow(1).applyTo(motionCard(state)),
                FlexItem.grow(1).applyTo(imageCodecCard(state, imageStore)));

        return Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, meshCard, midRow, botRow);
    }

    /// Card featuring a fluid triangle mesh and a pointer-draggable OpticalGlassSpec lens.
    private static Widget opticalGlassCard(GalleryState state) {
        var m = state.messages();
        var mesh = new FluidMeshCanvas(state);

        var lensBody = Box.create().size(252f, 104f).style(s -> s
                .cursor(CursorShape.GRAB)
                .set(StyleKey.CORNER_RADII, CornerRadii.all(52f))
                .set(StyleKey.SHADOW, Shadow.outer(0f, 14f, 30f, -2f, Color.argb8(0x52060d1f)))
                .bind(StyleKey.OPTICAL_GLASS, () -> Optional.of(OpticalGlassSpec.liquid(
                        state.glassBlur.get(), state.glassRefraction.get(), state.glassDispersion.get(),
                        0.90f, Color.argb8(0x14ffffff)))));

        var stage = Box.create().height(264f).clipContent(true).style(s -> s.rounded(14f)).child(
                new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                        new GlassStage(mesh, TextWidget.of(m.grFluidBg()).maxLines(1)
                                .style(s -> s.fontSize(44f).fontWeight(800).foreground(Color.argb8(0xf4ffffff))),
                                lensBody)));

        var animate = ToggleSwitch.controlled(m.grAnimate(), state.meshAnimated, enabled -> {
            state.meshAnimated.set(enabled);
            mesh.markDirty(DirtyDomain.PAINT);
            state.statusMessage.set(enabled ? m.grRunning() : m.grPaused());
        });

        var presets = Flex.create(FlexDirection.INLINE).gap(6f).children(
                glassPreset(m.grLiquid(), () -> setGlass(state, 3.0f, 24.0f, 3.5f)),
                glassPreset(m.grFrost(), () -> setGlass(state, 16.0f, 10.0f, 1.2f)),
                glassPreset(m.grPrism(), () -> setGlass(state, 1.0f, 34.0f, 7.5f)),
                glassPreset(m.grClear(), () -> setGlass(state, 0.0f, 20.0f, 1.5f)));

        var sliders = Flex.create(FlexDirection.INLINE).gap(16f).children(
                FlexItem.grow(1).applyTo(GalleryComponents.sliderRow(m.grBlur(), state.glassBlur, 0f, 32f, 0.5f,
                        v -> String.format(m.locale(), "%.1f px", v))),
                FlexItem.grow(1).applyTo(GalleryComponents.sliderRow(m.grRefraction(), state.glassRefraction, 0f, 40f, 0.5f,
                        v -> String.format(m.locale(), "%.1f", v))),
                FlexItem.grow(1).applyTo(GalleryComponents.sliderRow(m.grDispersion(), state.glassDispersion, 0f, 10f, 0.5f,
                        v -> String.format(m.locale(), "%.1f", v))));

        var headerControls = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(animate, presets);

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.grMeshTitle(), null, headerControls),
                        stage,
                        sliders));
    }

    /// Updates all optical glass sliders together.
    private static void setGlass(GalleryState state, float blur, float refraction, float dispersion) {
        state.glassBlur.set(blur);
        state.glassRefraction.set(refraction);
        state.glassDispersion.set(dispersion);
    }

    /// Creates a compact optical glass preset button.
    private static ActionButton glassPreset(String label, Runnable action) {
        return ActionButton.of(label, action)
                .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE);
    }

    /// Card hosting OKLab vs sRGB comparison, blend-mode orbs, and draggable cubic Bezier control handles.
    private static Widget vectorLabCard(GalleryState state) {
        var m = state.messages();
        var dashed = Signal.ofBoolean(false);
        var blend = Signal.of(BlendMode.SRC_OVER);
        var canvas = new InteractiveVectorCanvas(dashed, blend);

        var controls = Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ToggleSwitch.controlled(m.grDashed(), dashed, dashed::set),
                FlexItem.grow(1).applyTo(ComboBox.controlled(
                        List.of(BlendMode.SRC_OVER, BlendMode.MULTIPLY, BlendMode.SCREEN, BlendMode.OVERLAY),
                        BlendMode::name, blend, blend::set)),
                ActionButton.of(m.grResetCurve(), canvas::resetCurve)
                        .size(ControlSize.S).controlStyle(ControlStyle.QUIET));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.grVectorTitle(), null, null),
                        new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                                canvas),
                        controls));
    }

    /// Card hosting the real-time SDF primitive stress benchmark.
    private static Widget benchmarkCard(GalleryState state) {
        var m = state.messages();
        var fpsText = Signal.of(m.grBenchStats(0, 0f));
        var canvas = new StressBenchmarkCanvas(state, fpsText);

        var runBtn = ActionButton.of(m.grBenchRun(), () -> {
            boolean next = !state.benchRunning.peek();
            state.benchRunning.set(next);
            canvas.markDirty(DirtyDomain.PAINT);
        }).bindLabel(() -> state.benchRunning.get() ? state.messages().grBenchPause() : state.messages().grBenchRun())
                .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);

        var counts = Flex.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                benchChip(state, 100),
                benchChip(state, 500),
                benchChip(state, 1500),
                benchChip(state, 3000));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.grBenchTitle(), null,
                                GalleryComponents.badge(fpsText::get, GalleryComponents.Tone.POSITIVE)),
                        new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                                Box.create().clipContent(true).style(s -> s.rounded(10f)).child(canvas)),
                        Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                .children(runBtn, counts)));
    }

    /// Creates a primitive-count selector chip for the stress benchmark.
    private static Widget benchChip(GalleryState state, int count) {
        return new GalleryComponents.FilterChip(
                Signal.computed(() -> state.benchCount.get() == count),
                String.valueOf(count),
                () -> state.benchCount.set(count));
    }

    /// Card demonstrating interruptible SpringSpec and TweenTransition style animations.
    private static Widget motionCard(GalleryState state) {
        var m = state.messages();
        var caption = TextWidget.bind(() -> switch (state.motionPreset.get()) {
            case 1 -> m.grMotSmoothDesc();
            case 2 -> m.grMotSnappyDesc();
            case 3 -> m.grMotFadeDesc();
            default -> m.grMotBouncyDesc();
        }).maxLines(1);

        var stage = Box.create().height(92f).child(Stack.create().alignment(Alignment.CENTER).children(caption));
        stage.style(s -> s
                .transition(StyleKey.BACKGROUND, new SpringTransition(SpringSpec.BOUNCY))
                .transition(StyleKey.CORNER_RADII, new SpringTransition(SpringSpec.BOUNCY))
                .transition(StyleKey.OPACITY, new TweenTransition(220_000_000L, Easing.LINEAR))
                .bind(StyleKey.BACKGROUND, () -> {
                    var p = Theme.from(stage.environment()).palette();
                    return Brush.solid(switch (state.motionPreset.get()) {
                        case 1 -> p.positive();
                        case 2 -> p.informative();
                        case 3 -> p.surfaceSubtle();
                        default -> p.accent();
                    });
                })
                .bind(StyleKey.CORNER_RADII, () -> switch (state.motionPreset.get()) {
                    case 1 -> CornerRadii.all(14f);
                    case 2 -> CornerRadii.all(6f);
                    case 3 -> CornerRadii.all(22f);
                    default -> CornerRadii.all(46f);
                })
                .bind(StyleKey.OPACITY, () -> state.motionPreset.get() == 3 ? 0.65f : 1f));

        caption.style(s -> s.fontSize(14f)
                .transition(StyleKey.FONT_WEIGHT, new TweenTransition(180_000_000L, Easing.LINEAR))
                .bind(StyleKey.FONT_WEIGHT, () -> state.motionPreset.get() == 2 ? 750f : 550f)
                .bind(StyleKey.FOREGROUND, () -> {
                    var p = Theme.from(caption.environment()).palette();
                    return state.motionPreset.get() == 3 ? p.textPrimary() : p.onAccent();
                }));

        var buttons = Flex.create(FlexDirection.INLINE).gap(8f).children(
                ActionButton.of(m.grMotBouncy(), () -> state.motionPreset.set(0))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.grMotSmooth(), () -> state.motionPreset.set(1))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.grMotSnappy(), () -> state.motionPreset.set(2))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.grMotFade(), () -> state.motionPreset.set(3))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.grMotionTitle(), null, null),
                        stage, buttons));
    }

    /// Card showcasing built-in pure-Java PNG and QOI codecs decoded lazily into ImageWidget.
    private static Widget imageCodecCard(GalleryState state, DemoImageStore imageStore) {
        var m = state.messages();
        imageStore.ensureCodecDemoImages();
        var metaBadge = GalleryComponents.badge(() -> {
            var asset = state.imageFormat.get().equals(ImageFormat.QOI)
                    ? imageStore.qoiAsset() : imageStore.pngAsset();
            return m.grImgMeta(asset.format().id().toUpperCase(java.util.Locale.ROOT),
                    asset.encodedBytes(), asset.decodeMicros());
        }, GalleryComponents.Tone.INFORMATIVE);

        var preview = Switch.of(
                Signal.computed(() -> state.imageFormat.get().id() + ":"
                        + state.imageFit.get().name() + ":" + state.imageSampling.get().name()),
                ignored -> {
                    var asset = state.imageFormat.peek().equals(ImageFormat.QOI)
                            ? imageStore.qoiAsset() : imageStore.pngAsset();
                    var image = ImageWidget.of(asset.id(),
                                    new Size(DemoImageStore.ARTWORK_WIDTH, DemoImageStore.ARTWORK_HEIGHT))
                            .fit(state.imageFit.peek())
                            .sampling(state.imageSampling.peek());
                    return Box.create().height(118f).clipContent(true).child(image);
                });

        var frame = GalleryComponents.subtlePanel(preview);

        var formats = Flex.create(FlexDirection.INLINE).gap(6f).children(
                new GalleryComponents.FilterChip(Signal.computed(() -> state.imageFormat.get().equals(ImageFormat.PNG)),
                        "PNG", () -> state.imageFormat.set(ImageFormat.PNG)),
                new GalleryComponents.FilterChip(Signal.computed(() -> state.imageFormat.get().equals(ImageFormat.QOI)),
                        "QOI", () -> state.imageFormat.set(ImageFormat.QOI)));

        var fitSelect = ComboBox.controlled(List.of(ImageFit.values()), ImageFit::name, state.imageFit, state.imageFit::set);
        var nearest = ToggleSwitch.controlled(m.grImgNearest(),
                Signal.computedBoolean(() -> state.imageSampling.get() == ImageSampling.NEAREST),
                on -> state.imageSampling.set(on ? ImageSampling.NEAREST : ImageSampling.LINEAR));

        var controls = Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(formats, fitSelect, nearest);

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.grImageTitle(), null, metaBadge),
                        new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                                frame),
                        controls));
    }

    /// Builds a pinned 9x5 lattice mesh displaced smoothly by animation phase.
    private static TriangleMesh fluidMesh(double phase) {
        int cols = 9;
        int rows = 5;
        float[] xy = new float[cols * rows * 2];
        int[] rgba = new int[cols * rows];
        int[] indices = new int[(cols - 1) * (rows - 1) * 6];
        int next = 0;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                int p = y * cols + x;
                double angle = x * 1.2 + y * 1.7;
                xy[p * 2] = x * 80f + (x == 0 || x == cols - 1 ? 0f : (float) Math.sin(phase + angle) * 26f);
                xy[p * 2 + 1] = y * 60f + (y == 0 || y == rows - 1 ? 0f : (float) Math.cos(phase - angle) * 18f);
                rgba[p] = switch ((x + 2 * y) % 6) {
                    case 0 -> 0xff0c1e4a;
                    case 1 -> 0xffff3b5c;
                    case 2 -> 0xffffb800;
                    case 3 -> 0xff00c2e0;
                    case 4 -> 0xff6344f5;
                    default -> 0xff10b981;
                };
                if (x == 0 || y == 0) continue;
                indices[next++] = p - cols - 1;
                indices[next++] = p - cols;
                indices[next++] = p;
                indices[next++] = p - cols - 1;
                indices[next++] = p;
                indices[next++] = p - 1;
            }
        }
        return TriangleMesh.of(xy, null, rgba, indices, null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 1f);
    }

    /// Stage stacking a fluid mesh, watermark caption, and pointer-draggable optical glass lens.
    @NotNullByDefault
    private static final class GlassStage extends ContainerWidget {
        /// Background mesh widget.
        private final Widget mesh;
        /// Centered background typography refracted through the lens.
        private final Widget watermark;
        /// Draggable glass pill overlay.
        private final Widget lens;
        /// Normalized horizontal lens center inside [0, 1].
        private float fracX = 0.5f;
        /// Normalized vertical lens center inside [0, 1].
        private float fracY = 0.5f;
        /// Captured drag pointer ID, or -1 when idle.
        private int dragPointer = -1;
        /// Cached stage width and height from latest layout.
        private float stageW = 640f, stageH = 264f;

        /// Configures the draggable lens stage.
        GlassStage(Widget mesh, Widget watermark, Widget lens) {
            this.mesh = mesh;
            this.watermark = watermark;
            this.lens = lens;
            children(mesh, watermark, lens);
            onPointer(EventPhase.CAPTURING, this::handlePointer);
            onPointer(EventPhase.AT_TARGET, this::handlePointer);
        }

        /// Allows dragging the glass lens smoothly anywhere inside the stage bounds.
        private void handlePointer(RoutedEventContext<PointerEvent> cx) {
            var ev = cx.event();
            var hits = runtime().lastHitTestSnapshot();
            var entry = hits == null ? null : hits.entry(this, null);
            if (entry == null) return;
            var b = entry.worldBounds();
            var dispatcher = runtime().inputDispatcher();
            if (ev.action() == PointerAction.DOWN && ev.button() <= 1 && dragPointer < 0) {
                dragPointer = ev.pointerId();
                dispatcher.setPointerCapture(dragPointer, this, null);
                updatePosition(ev.x() - b.x(), ev.y() - b.y(), b.width(), b.height());
                cx.preventDefault();
                cx.stopPropagation();
            } else if (ev.pointerId() == dragPointer) {
                if (ev.action() == PointerAction.MOVE) {
                    updatePosition(ev.x() - b.x(), ev.y() - b.y(), b.width(), b.height());
                } else if (ev.action() == PointerAction.UP || ev.action() == PointerAction.CANCEL) {
                    dispatcher.releasePointerCapture(dragPointer);
                    dragPointer = -1;
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Clamps the lens center and schedules layout repositioning.
        private void updatePosition(float lx, float ly, float w, float h) {
            fracX = Math.clamp(lx / Math.max(1f, w), 0f, 1f);
            fracY = Math.clamp(ly / Math.max(1f, h), 0f, 1f);
            stageW = w;
            stageH = h;
            markDirty(DirtyDomain.LAYOUT);
        }

        /// Lays out mesh, centered watermark, and clamped draggable glass lens.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : stageW;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : stageH;
            stageW = w;
            stageH = h;
            cx.layout(mesh, BoxConstraints.tightFor(w, h), false);
            cx.place(mesh, 0f, 0f);
            var wm = cx.layout(watermark, BoxConstraints.loose(new Size(w, h)), false);
            cx.place(watermark, (w - wm.width()) / 2f, (h - wm.height()) / 2f);
            var lm = cx.layout(lens, BoxConstraints.loose(new Size(w, h)), false);
            float lx = Math.clamp(fracX * w - lm.width() / 2f, 8f, Math.max(8f, w - lm.width() - 8f));
            float ly = Math.clamp(fracY * h - lm.height() / 2f, 8f, Math.max(8f, h - lm.height() - 8f));
            cx.place(lens, lx, ly);
            return LayoutMetrics.of(w, h);
        }
    }

    /// Responsive fluid mesh canvas scaled cleanly across its container bounds.
    @NotNullByDefault
    private static final class FluidMeshCanvas extends MeshWidget implements FrameTicker {
        /// Shared graphics lab state.
        private final GalleryState state;
        /// Latest displaced mesh snapshot.
        private TriangleMesh current = fluidMesh(0d);

        /// Creates the mesh canvas.
        FluidMeshCanvas(GalleryState state) {
            super(fluidMesh(0d));
            this.state = state;
        }

        /// Registers the ticker when mounted.
        @Override
        protected void onMount() {
            runtime().addTicker(mountScope(), this);
            watchPaint(state.meshAnimated::get);
        }

        /// Runs only when mesh animation is active.
        @Override
        public boolean isActive() {
            return state.meshAnimated.peek();
        }

        /// Displaces vertices smoothly over time.
        @Override
        public void tick(long nanos) {
            if (!state.meshAnimated.peek()) return;
            current = fluidMesh(nanos * 1.4e-9);
            runtime().scheduleAfterCommit(() -> markDirty(DirtyDomain.PAINT));
        }

        /// Fills allocated stage bounds.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 264f;
            var size = limits.constrain(new Size(w, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Scales the 640x240 logical mesh and crisp optical reference layers across the stage bounds.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            if (area.width() <= 0f || area.height() <= 0f) return;
            canvas.withTransform(Affine.scale(area.width() / 640f, area.height() / 240f), scaled -> {
                scaled.drawTriangleMesh(current);
                paintOpticalBackdrop(scaled);
            });
        }

        /// Paints reference grid lines, contrasting sample cards, and rings to highlight Snell refraction.
        private static void paintOpticalBackdrop(Canvas canvas) {
            var gridBrush = Brush.solid(Color.argb8(0x28ffffff));
            for (float x = 28f; x < 640f; x += 28f) {
                canvas.fillRect(new Rect(x, 0f, 1f, 240f), gridBrush);
            }
            for (float y = 28f; y < 240f; y += 28f) {
                canvas.fillRect(new Rect(0f, y, 640f, 1f), gridBrush);
            }

            // Geometric rings that bend cleanly and reveal chromatic dispersion through the glass bevel.
            var ringBrush = Brush.solid(Color.argb8(0x42ffffff));
            canvas.strokeCircle(166f, 120f, 62f, 1.2f, ringBrush);
            canvas.strokeCircle(474f, 120f, 62f, 1.2f, ringBrush);

            // Symmetric horizontal contrast band behind the center watermark with no hard edge.
            canvas.fillRect(new Rect(0f, 64f, 640f, 112f),
                    Gradient.linear(new Point(0f, 64f), new Point(0f, 176f), List.of(
                            new ColorStop(0f, Color.argb8(0x00060d1f)),
                            new ColorStop(0.5f, Color.argb8(0x3a060d1f)),
                            new ColorStop(1f, Color.argb8(0x00060d1f))),
                            GradientSpread.CLAMP, GradientInterpolation.SRGB));

            // Left dark sample card with high-contrast accent bars.
            var darkCard = RoundedRect.of(18f, 26f, 146f, 188f, 18f);
            canvas.fillRoundedRect(darkCard, Brush.solid(Color.argb8(0xb8091224)));
            canvas.strokeRoundedRect(darkCard, 1f, Brush.solid(Color.argb8(0x36ffffff)));
            canvas.fillRoundedRect(RoundedRect.of(34f, 46f, 76f, 10f, 5f), Brush.solid(Color.argb8(0xe8ffffff)));
            canvas.fillRoundedRect(RoundedRect.of(34f, 68f, 114f, 7f, 3.5f), Brush.solid(Color.argb8(0x70e2e8f0)));
            canvas.fillRoundedRect(RoundedRect.of(34f, 94f, 114f, 14f, 7f), Brush.solid(Color.argb8(0xff38bdf8)));
            canvas.fillRoundedRect(RoundedRect.of(34f, 120f, 92f, 14f, 7f), Brush.solid(Color.argb8(0xfffb7185)));
            canvas.fillRoundedRect(RoundedRect.of(34f, 146f, 104f, 14f, 7f), Brush.solid(Color.argb8(0xfffbbf24)));
            canvas.fillRoundedRect(RoundedRect.of(34f, 176f, 62f, 18f, 9f), Brush.solid(Color.argb8(0x30ffffff)));

            // Right light sample card with dark bars and vivid swatches to showcase Fresnel depth contrast.
            var lightCard = RoundedRect.of(476f, 26f, 146f, 188f, 18f);
            canvas.fillRoundedRect(lightCard, Brush.solid(Color.argb8(0xe8ffffff)));
            canvas.strokeRoundedRect(lightCard, 1f, Brush.solid(Color.argb8(0x220f172a)));
            canvas.fillRoundedRect(RoundedRect.of(492f, 46f, 82f, 10f, 5f), Brush.solid(Color.argb8(0xff1e293b)));
            canvas.fillRoundedRect(RoundedRect.of(492f, 68f, 114f, 7f, 3.5f), Brush.solid(Color.argb8(0xff64748b)));
            canvas.fillRoundedRect(RoundedRect.of(492f, 84f, 96f, 7f, 3.5f), Brush.solid(Color.argb8(0x9964748b)));
            canvas.fillCircle(508f, 130f, 16f, Brush.solid(Color.argb8(0xff2563eb)));
            canvas.fillCircle(549f, 130f, 16f, Brush.solid(Color.argb8(0xffec4899)));
            canvas.fillCircle(590f, 130f, 16f, Brush.solid(Color.argb8(0xff10b981)));
            canvas.fillRoundedRect(RoundedRect.of(492f, 168f, 114f, 10f, 5f), Brush.solid(Color.argb8(0xff1e293b)));
            canvas.fillRoundedRect(RoundedRect.of(492f, 186f, 84f, 8f, 4f), Brush.solid(Color.argb8(0xff64748b)));
        }
    }

    /// Interactive vector canvas with OKLab/sRGB comparison, blend-mode orbs, and 4 draggable Bezier handles.
    @NotNullByDefault
    private static final class InteractiveVectorCanvas extends Widget implements OverlayPainter {
        /// Default grab cursor feedback.
        private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB).build();
        /// Reactive dashed-stroke toggle.
        private final BooleanSignal dashed;
        /// Reactive compositing blend mode.
        private final Signal<BlendMode> blendMode;
        /// Normalized (x, y) pairs for p0, cp1, cp2, p3 inside the lower graph box.
        private final float[] pts = new float[8];
        /// Index of actively dragged handle (0..3), or -1 when idle.
        private int activeHandle = -1;
        /// Captured pointer identifier.
        private int dragPointer = -1;

        /// Creates the interactive vector canvas with default curve handles.
        InteractiveVectorCanvas(BooleanSignal dashed, Signal<BlendMode> blendMode) {
            this.dashed = dashed;
            this.blendMode = blendMode;
            focusable(false);
            resetCurve();
            onPointer(EventPhase.AT_TARGET, this::handlePointer);
        }

        /// Supplies grab cursor feedback.
        @Override
        protected StyleSheet defaultStyle() {
            return DEFAULT_STYLE;
        }

        /// Restores the four Bezier control points to a balanced S-curve.
        void resetCurve() {
            pts[0] = 0.08f; pts[1] = 0.72f;
            pts[2] = 0.30f; pts[3] = 0.14f;
            pts[4] = 0.66f; pts[5] = 0.88f;
            pts[6] = 0.92f; pts[7] = 0.28f;
            if (isMounted()) markDirty(DirtyDomain.PAINT);
        }

        /// Subscribes to theme, dash, and blend mode updates.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                Theme.from(environment());
                dashed.get();
                blendMode.get();
            });
        }

        /// Hit-tests and drags the closest Bezier control handle.
        private void handlePointer(RoutedEventContext<PointerEvent> cx) {
            var ev = cx.event();
            var hits = runtime().lastHitTestSnapshot();
            var entry = hits == null ? null : hits.entry(this, null);
            if (entry == null) return;
            var b = entry.worldBounds();
            float top = 54f;
            float gh = Math.max(40f, b.height() - top);
            float lx = ev.x() - b.x();
            float ly = ev.y() - b.y();
            var dispatcher = runtime().inputDispatcher();
            if (ev.action() == PointerAction.DOWN && ev.button() <= 1 && dragPointer < 0) {
                int best = -1;
                float bestDist = 18f;
                for (int i = 0; i < 4; i++) {
                    float px = pts[i * 2] * b.width();
                    float py = top + pts[i * 2 + 1] * gh;
                    float dist = (float) Math.hypot(lx - px, ly - py);
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = i;
                    }
                }
                if (best >= 0) {
                    activeHandle = best;
                    dragPointer = ev.pointerId();
                    dispatcher.setPointerCapture(dragPointer, this, null);
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            } else if (ev.pointerId() == dragPointer && activeHandle >= 0) {
                if (ev.action() == PointerAction.MOVE) {
                    pts[activeHandle * 2] = Math.clamp(lx / Math.max(1f, b.width()), 0.03f, 0.97f);
                    pts[activeHandle * 2 + 1] = Math.clamp((ly - top) / gh, 0.06f, 0.94f);
                    markDirty(DirtyDomain.PAINT);
                } else if (ev.action() == PointerAction.UP || ev.action() == PointerAction.CANCEL) {
                    dispatcher.releasePointerCapture(dragPointer);
                    dragPointer = -1;
                    activeHandle = -1;
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Reserves full card width at a crisp interactive height.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 360f;
            var size = limits.constrain(new Size(w, 180f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws gradient comparison bars, blend-mode orbs, tangent guides, and draggable Bezier curve.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            float w = area.width();
            float h = area.height();
            if (w < 60f || h < 80f) return;
            var p = Theme.from(environment()).palette();

            // OKLab vs sRGB comparison strips.
            canvas.fillRoundedRect(RoundedRect.of(0f, 0f, w, 20f, 6f),
                    Gradient.linearOklab(0f, 0f, w, 0f, Color.argb8(0xff2357e8), Color.argb8(0xfff0c419)));
            canvas.fillRoundedRect(RoundedRect.of(0f, 25f, w, 20f, 6f),
                    Gradient.linear(0f, 0f, w, 0f, Color.argb8(0xff2357e8), Color.argb8(0xfff0c419)));

            float top = 54f;
            float gh = h - top;
            var frame = RoundedRect.of(0f, top, w, gh, 10f);
            canvas.fillRoundedRect(frame, Brush.solid(p.surfaceSubtle()));
            canvas.strokeRoundedRect(frame, 1f, Brush.solid(p.borderSubtle()));

            // Overlapping translucent orbs showcasing LayerSpec BlendMode.
            var mode = blendMode.peek();
            canvas.withClip(frame, clip -> {
                clip.withLayer(LayerSpec.of(0.82f, mode), l -> {
                    l.fillCircle(w * 0.24f, top + gh * 0.48f, gh * 0.30f, Brush.solid(Color.argb8(0xaa3b82f6)));
                    l.fillCircle(w * 0.36f, top + gh * 0.48f, gh * 0.30f, Brush.solid(Color.argb8(0xaaec4899)));
                });

                var grid = Path.builder();
                for (int i = 1; i <= 3; i++) {
                    float gy = top + gh * i / 4f;
                    grid.moveTo(10f, gy);
                    grid.lineTo(w - 10f, gy);
                }
                clip.strokePath(grid.build(), Stroke.width(1f).dashed(4f, 4f), Brush.solid(p.border()));

                float x0 = pts[0] * w, y0 = top + pts[1] * gh;
                float x1 = pts[2] * w, y1 = top + pts[3] * gh;
                float x2 = pts[4] * w, y2 = top + pts[5] * gh;
                float x3 = pts[6] * w, y3 = top + pts[7] * gh;

                var handles = Path.builder();
                handles.moveTo(x0, y0); handles.lineTo(x1, y1);
                handles.moveTo(x3, y3); handles.lineTo(x2, y2);
                clip.strokePath(handles.build(), Stroke.width(1f).dashed(3f, 3f), Brush.solid(p.textSecondary()));

                var curve = Path.builder();
                curve.moveTo(x0, y0);
                curve.cubicTo(x1, y1, x2, y2, x3, y3);
                var stroke = dashed.peek()
                        ? Stroke.width(2.5f).capRound().dashed(8f, 6f)
                        : Stroke.width(2.5f).capRound();
                clip.strokePath(curve.build(), stroke, Brush.solid(p.accent()));

                clip.fillCircle(x0, y0, 5.5f, Brush.solid(p.positive()));
                clip.fillCircle(x3, y3, 5.5f, Brush.solid(p.informative()));
                clip.fillCircle(x1, y1, 5f, Brush.solid(p.surface()));
                clip.strokeCircle(x1, y1, 5f, 2f, Brush.solid(p.notice()));
                clip.fillCircle(x2, y2, 5f, Brush.solid(p.surface()));
                clip.strokeCircle(x2, y2, 5f, 2f, Brush.solid(p.notice()));
            });
        }
    }

    /// Preallocated zero-GC SDF stress benchmark canvas comparing CPU vs GPU backends live.
    @NotNullByDefault
    private static final class StressBenchmarkCanvas extends Widget implements OverlayPainter, FrameTicker {
        /// Maximum supported primitive count.
        private static final int MAX_PRIMS = 3000;
        /// Precomputed static brushes cycled across primitives.
        private static final Brush[] PALETTE = {
                Brush.solid(Color.argb8(0xb03b82f6)),
                Brush.solid(Color.argb8(0xb010b981)),
                Brush.solid(Color.argb8(0xb08b5cf6)),
                Brush.solid(Color.argb8(0xb0f59e0b)),
                Brush.solid(Color.argb8(0xb0ec4899)),
                Brush.solid(Color.argb8(0xb006b6d4))
        };
        /// Shared benchmark state.
        private final GalleryState state;
        /// Formatted FPS and frame-time signal updated roughly every 250 ms.
        private final Signal<String> statsOutput;
        /// Preallocated primitive normalized positions and velocities.
        private final float[] px = new float[MAX_PRIMS];
        private final float[] py = new float[MAX_PRIMS];
        private final float[] vx = new float[MAX_PRIMS];
        private final float[] vy = new float[MAX_PRIMS];
        /// Animation phase timestamp tracking.
        private long lastNanos;
        /// Accumulated frame count in the active FPS sampling window.
        private int frames;
        /// Elapsed sampling window nanoseconds.
        private long windowNanos;

        /// Initializes deterministic primitive positions and velocities once.
        StressBenchmarkCanvas(GalleryState state, Signal<String> statsOutput) {
            this.state = state;
            this.statsOutput = statsOutput;
            focusable(false);
            long seed = 42L;
            for (int i = 0; i < MAX_PRIMS; i++) {
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                px[i] = ((seed >>> 40) & 0xffff) / 65535f;
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                py[i] = ((seed >>> 40) & 0xffff) / 65535f;
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                vx[i] = ((((seed >>> 40) & 0xffff) / 65535f) - 0.5f) * 0.45f;
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                vy[i] = ((((seed >>> 40) & 0xffff) / 65535f) - 0.5f) * 0.45f;
            }
        }

        /// Registers the benchmark ticker while mounted.
        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
            watchPaint(() -> {
                Theme.from(environment());
                state.benchCount.get();
                if (!state.benchRunning.get()) lastNanos = 0L;
            });
        }

        /// Active only while the benchmark toggle is on.
        @Override
        public boolean isActive() {
            return state.benchRunning.peek();
        }

        /// Steps primitive kinematics and samples rolling FPS without steady-state allocation.
        @Override
        public void tick(long nanos) {
            if (!state.benchRunning.peek()) return;
            if (lastNanos == 0L) {
                lastNanos = nanos;
                return;
            }
            long delta = nanos - lastNanos;
            lastNanos = nanos;
            float dt = (float) Math.clamp(delta * 1e-9, 0d, 0.05d);
            int count = Math.min(MAX_PRIMS, state.benchCount.peek());
            for (int i = 0; i < count; i++) {
                float nx = px[i] + vx[i] * dt;
                float ny = py[i] + vy[i] * dt;
                if (nx < 0.02f || nx > 0.98f) vx[i] = -vx[i];
                if (ny < 0.04f || ny > 0.96f) vy[i] = -vy[i];
                px[i] = Math.clamp(nx, 0.02f, 0.98f);
                py[i] = Math.clamp(ny, 0.04f, 0.96f);
            }
            frames++;
            windowNanos += delta;
            if (windowNanos >= 250_000_000L && frames > 0) {
                int fps = (int) Math.round(frames * 1e9 / windowNanos);
                float ms = (float) (windowNanos * 1e-6 / frames);
                frames = 0;
                windowNanos = 0L;
                runtime().scheduleAfterCommit(() -> {
                    if (isMounted()) {
                        statsOutput.set(state.messages().grBenchStats(fps, ms));
                    }
                });
            }
            runtime().scheduleAfterCommit(() -> {
                if (isMounted() && state.benchRunning.peek()) markDirty(DirtyDomain.PAINT);
            });
        }

        /// Reserves full card width at 180px height matching the vector canvas.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 360f;
            var size = limits.constrain(new Size(w, 180f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Renders N SDF rounded rects and circles directly into the scene canvas.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            float w = area.width();
            float h = area.height();
            if (w <= 0f || h <= 0f) return;
            var p = Theme.from(environment()).palette();
            canvas.fillRect(new Rect(0f, 0f, w, h), Brush.solid(p.surfaceSubtle()));
            int count = Math.min(MAX_PRIMS, state.benchCount.peek());
            for (int i = 0; i < count; i++) {
                float x = px[i] * w;
                float y = py[i] * h;
                var brush = PALETTE[i % PALETTE.length];
                if ((i & 1) == 0) {
                    canvas.fillRoundedRect(RoundedRect.of(x - 4f, y - 4f, 8f, 8f, 2.5f), brush);
                } else {
                    canvas.fillCircle(x, y, 3.8f, brush);
                }
            }
        }
    }
}
