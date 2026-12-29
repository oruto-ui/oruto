package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.core.widgets.MeshWidget;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.RadialGradient;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import org.glavo.oruto.scene3d.Camera3d;
import org.glavo.oruto.scene3d.LightRig3d;
import org.glavo.oruto.scene3d.Material3d;
import org.glavo.oruto.scene3d.Node3d;
import org.glavo.oruto.scene3d.OrbitCameraController;
import org.glavo.oruto.scene3d.Scene3d;
import org.glavo.oruto.scene3d.Texture3d;
import org.glavo.oruto.scene3d.Viewport3D;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3d;
import org.glavo.oruto.scene3d.mesh.Primitives3d;
import org.glavo.oruto.spi.gpu.GpuCullMode;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ColorPicker;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.SvgIcons;
import org.glavo.oruto.widgets.TextArea;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.print.PdfDocument;
import org.glavo.oruto.print.PdfExportOptions;
import org.glavo.oruto.print.PdfMetadata;
import org.glavo.oruto.print.PdfResources;
import org.glavo.oruto.svg.SvgAspectFit;
import org.glavo.oruto.svg.SvgDocument;
import org.glavo.oruto.svg.SvgException;
import org.glavo.oruto.svg.SvgRenderOptions;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.glavo.oruto.widgets.theme.Theme;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Graphics, optical glass, interactive Bezier vectors, stress benchmark, springs, and image codecs page.
@NotNullByDefault
final class GraphicsPage {
    /// Logical height of the vector canvas.
    private static final float VECTOR_HEIGHT = 180f;

    /// Utility container only.
    private GraphicsPage() {}

    private static Widget sliderField(String label, Signal<Float> value, float min, float max, float step,
                                      java.util.function.Function<Float, String> format) {
        var slider = Slider.controlled(min, max, step, Signal.computed(() -> value.get().doubleValue()),
                next -> value.set(next.floatValue())).showValueBubble(true).formatValue(v -> format.apply((float) v));
        return FormField.of(label, slider)
                .trailing(GalleryComponents.boundText(() -> format.apply(value.get()), 12, 600, true));
    }

    /// Adds the desktop image codec demo.
    static Widget build(GalleryState state, WindowHostSession session, DemoImageStore imageStore) {
        return build(state, session, imageStore, GraphicsPage::blockUiThread, PdfExportOptions.DEFAULT,
                imageCodecCard(state, imageStore, Signal.of(imageStore.pngAsset()), null));
    }

    /// Stalls only the JVM event loop during an explicit stress test.
    private static void blockUiThread() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /// File operations offered by the browser image preview.
    @NotNullByDefault
    interface ImageActions {
        /// Starts an asynchronous local image selection.
        void open();

        /// Cancels pending imports and releases any local image.
        void reset();

        /// Downloads the current snapshot at its intrinsic resolution.
        void export(DemoImageStore.CodecAsset asset);
    }

    /// Uses browser PNG decoding and exports without native zlib.
    static Widget browser(GalleryState state, WindowHostSession session, Runnable blockUiThread, DemoImageStore images,
                          ReadableSignal<DemoImageStore.@Nullable CodecAsset> png, @Nullable ImageActions actions) {
        return build(state, session, images, blockUiThread, new PdfExportOptions(false, true, false),
                imageCodecCard(state, images, png, actions));
    }

    /// Shares card layout across renderers.
    private static Widget build(GalleryState state, WindowHostSession session, DemoImageStore imageStore,
                                Runnable blockUiThread, PdfExportOptions pdfOptions, Widget codecCard) {
        var midRow = Flex.create(FlexDirection.INLINE).gap(16f).crossAxisAlignment(CrossAxisAlignment.START).children(
                FlexItem.grow(1).applyTo(vectorLabCard(state)),
                FlexItem.grow(1).applyTo(benchmarkCard(state)));
        var motion = motionCard(state);
        var bottom = Flex.create(FlexDirection.INLINE).gap(16f).crossAxisAlignment(CrossAxisAlignment.START).children(
                FlexItem.grow(1).applyTo(motion), FlexItem.grow(1).applyTo(codecCard));
        return Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(GalleryComponents.pageHeader(state.messages().grTitle(), null, null),
                        new CompositionShowcase(state, session, blockUiThread), new DeclarativeMotionShowcase(state).view(),
                        opticalGlassCard(state), wideGamutHdrCard(state, imageStore), viewport3dCard(state),
                        svgStudioCard(state, pdfOptions), midRow, bottom);
    }

    /// Interactive showcase for Display P3 wide gamut, HDR luminance ramps, UltraHDR gain map, and output policy.
    private static Widget wideGamutHdrCard(GalleryState state, DemoImageStore imageStore) {
        var m = state.messages();
        var displaySpace = Signal.of(DisplayColorSpace.SRGB);
        var displayHeadroom = Signal.ofFloat(1.0f);

        var readout = Flex.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.badge(() -> displaySpace.get().name(), GalleryComponents.Tone.INFORMATIVE),
                GalleryComponents.badge(() -> state.messages().grHdrHeadroom(displayHeadroom.get()),
                        GalleryComponents.Tone.POSITIVE),
                GalleryComponents.badge(() -> state.swapchainColorMode.get().name(), GalleryComponents.Tone.ACCENT));
        var telemetryHost = new DisplayColorObserver(displaySpace, displayHeadroom, readout);

        var policyChips = Flex.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.fieldLabel(m.grHdrPolicy()),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> state.colorPolicy.get() == ColorManagementPolicy.MANAGED),
                        m.grHdrPolicyManaged(), () -> state.colorPolicy.set(ColorManagementPolicy.MANAGED)),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> state.colorPolicy.get() == ColorManagementPolicy.EXACT_BYPASS),
                        m.grHdrPolicyBypass(), () -> state.colorPolicy.set(ColorManagementPolicy.EXACT_BYPASS)));

        var toneChips = Flex.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.fieldLabel(m.grHdrTone()),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> state.toneMapping.get() == ToneMappingMode.BT2408),
                        "BT.2408", () -> state.toneMapping.set(ToneMappingMode.BT2408)),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> state.toneMapping.get() == ToneMappingMode.ACES_FILMIC),
                        "ACES", () -> state.toneMapping.set(ToneMappingMode.ACES_FILMIC)),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> state.toneMapping.get() == ToneMappingMode.CLIP),
                        "CLIP", () -> state.toneMapping.set(ToneMappingMode.CLIP)));

        var controls = Flex.create(FlexDirection.INLINE).gap(16f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(policyChips, toneChips);

        var gamutPairs = Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                gamutSwatchPair(m.grHdrSrgb(), m.grHdrP3(),
                        Color.srgb(1f, 0f, 0f), Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f)),
                gamutSwatchPair(m.grHdrSrgb(), m.grHdrP3(),
                        Color.srgb(0f, 1f, 0f), Color.of(ColorSpace.DISPLAY_P3, 0f, 1f, 0f, 1f)),
                gamutSwatchPair(m.grHdrSrgb(), m.grHdrP3(),
                        Color.srgb(0f, 1f, 1f), Color.of(ColorSpace.DISPLAY_P3, 0f, 1f, 1f, 1f)),
                gamutSwatchPair(m.grHdrSrgb(), m.grHdrP3(),
                        Color.srgb(1f, 0f, 1f), Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 1f, 1f)));

        var gamutSection = Flex.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.fieldLabel(m.grHdrGamutLabel()),
                gamutPairs);

        var rampStops = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                hdrRampSwatch(1.0f), hdrRampSwatch(1.5f), hdrRampSwatch(2.0f), hdrRampSwatch(3.0f), hdrRampSwatch(4.0f));
        var rampSection = Flex.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.fieldLabel(m.grHdrRampLabel()),
                rampStops);

        var gainMapPreview = Box.create().height(112f).clipContent(true).style(s -> s.rounded(8f)).child(
                ImageWidget.of(imageStore.gainMapAsset(),
                                new Size(DemoImageStore.ARTWORK_WIDTH, DemoImageStore.ARTWORK_HEIGHT))
                        .fit(ImageFit.CONTAIN));
        var gainMapSection = Flex.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.fieldLabel(m.grHdrGainmapLabel()),
                GalleryComponents.subtlePanel(gainMapPreview));

        var bodyRow = Flex.create(FlexDirection.INLINE).gap(16f).crossAxisAlignment(CrossAxisAlignment.START).children(
                FlexItem.grow(2).applyTo(Flex.create(FlexDirection.BLOCK).gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(gamutSection, rampSection)),
                FlexItem.grow(1).applyTo(gainMapSection));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.grHdrTitle(), null, telemetryHost),
                        controls,
                        new EnvironmentProvider(
                                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                                bodyRow)));
    }

    /// Creates a side-by-side sRGB versus Display P3 swatch pair.
    private static Widget gamutSwatchPair(String srgbLabel, String p3Label, Color srgbColor, Color p3Color) {
        var left = Box.create().height(34f).style(s -> s.rounded(6f).bg(srgbColor));
        var right = Box.create().height(34f).style(s -> s.rounded(6f).bg(p3Color));
        var pair = Flex.create(FlexDirection.INLINE).gap(4f).children(
                FlexItem.grow(1).applyTo(Flex.create(FlexDirection.BLOCK).gap(2f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                                left, GalleryComponents.text(srgbLabel, 10f, 500, true))),
                FlexItem.grow(1).applyTo(Flex.create(FlexDirection.BLOCK).gap(2f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                                right, GalleryComponents.text(p3Label, 10f, 600, false))));
        return FlexItem.grow(1).applyTo(pair);
    }

    /// Creates one extended-linear HDR luminance swatch (`1.0x`–`4.0x` diffuse white).
    private static Widget hdrRampSwatch(float multiplier) {
        var hdrWhite = Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, multiplier, multiplier, multiplier, 1.0f);
        var swatch = Box.create().height(34f);
        swatch.style(s -> s
                .rounded(6f)
                .borderWidth(1f)
                .bg(hdrWhite)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(swatch.environment()).palette().borderSubtle()));
        String label = multiplier == (int) multiplier ? ((int) multiplier) + ".0x" : multiplier + "x";
        return FlexItem.grow(1).applyTo(Flex.create(FlexDirection.BLOCK).gap(2f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        swatch, GalleryComponents.text(label, 10.5f, 600, true)));
    }

    /// Tracks active display color space and HDR headroom reactively from the host environment.
    @NotNullByDefault
    private static final class DisplayColorObserver extends ContainerWidget {
        /// Reactive target receiving the active display color space.
        private final Signal<DisplayColorSpace> space;
        /// Reactive target receiving the active display HDR headroom multiplier.
        private final org.glavo.oruto.base.reactive.FloatSignal headroom;
        /// Wrapped telemetry badge row.
        private final Widget content;

        /// Creates an environment observer wrapping {@code content}.
        DisplayColorObserver(Signal<DisplayColorSpace> space,
                             org.glavo.oruto.base.reactive.FloatSignal headroom, Widget content) {
            this.space = space;
            this.headroom = headroom;
            this.content = content;
            children(content);
        }

        /// Mirrors display color environment keys into local signals whenever they change.
        @Override
        protected void onMount() {
            super.onMount();
            mountScope().effect(() -> {
                var env = environment();
                var nextSpace = env.get(Environment.DISPLAY_COLOR_SPACE);
                float nextHeadroom = env.get(Environment.HDR_HEADROOM);
                if (nextSpace == space.peek() && Float.compare(nextHeadroom, headroom.peek()) == 0) return;
                runtime().scheduleAfterCommit(() -> {
                    if (isMounted()) {
                        space.set(nextSpace);
                        headroom.set(nextHeadroom);
                    }
                });
            });
        }

        /// Measures and places {@link #content} unchanged.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var measured = cx.layout(content, limits, false);
            cx.place(content, 0f, 0f);
            return measured;
        }
    }

    /// Card featuring an interactive hardware/software Z-buffered 3D viewport with intersecting geometry and picking.
    private static Widget viewport3dCard(GalleryState state) {
        var m = state.messages();
        var controller = new OrbitCameraController(new Vec3(0f, 0.2f, 0f), 5.8f, 0.62f, 0.36f, 45f);
        var lit = Signal.ofBoolean(true);
        var autoRotate = Signal.ofBoolean(false);
        var useGpu3d = Signal.ofBoolean(true);
        var spinAngle = Signal.ofFloat(0f);
        var pickedId = Signal.of("");
        var pickedText = Signal.of(m.gr3dPickNone());

        Mesh3d cubeMesh = Primitives3d.box(1.55f, 1.55f, 1.55f);
        Texture3d checker = Primitives3d.checkerTexture(64, 8, Color.argb8(0xffe2e8f0), Color.argb8(0xff334155));
        Mesh3d torusMesh = Primitives3d.torus(1.18f, 0.34f, 40, 20);
        Mesh3d sphereMesh = Primitives3d.uvSphere(0.62f, 28, 18);
        Mesh3d gridMesh = Primitives3d.gridLines(3.6f, 12, Color.argb8(0xff475569), Color.argb8(0xff1e293b));
        Mesh3d axesMesh = Primitives3d.axesLines(2.2f);

        java.util.function.Function<Camera3d, Scene3d> buildScene = cam -> {
            boolean isLit = lit.get();
            float spin = spinAngle.get();
            String selected = pickedId.get();
            Mat4 groupRot = Mat4.rotationY(spin);

            Color cubeColor = "Cube".equals(selected) ? Color.argb8(0xfffde047) : Color.WHITE;
            Color torusColor = "Torus".equals(selected) ? Color.argb8(0xfffbbf24) : Color.argb8(0xff38bdf8);
            Color sphereColor = "Sphere".equals(selected)
                    ? Color.argb8(0xccfb7185) : Color.argb8(0x9934d399);

            var cubeMat = Material3d.builder().lit(isLit).baseColor(cubeColor)
                    .albedoTexture(checker).specularStrength(0.28f).shininess(24f).build();
            var torusMat = Material3d.builder().lit(isLit).baseColor(torusColor)
                    .specularStrength(0.55f).shininess(48f).build();
            var sphereMat = Material3d.builder().lit(isLit).baseColor(sphereColor)
                    .specularStrength(0.65f).shininess(64f).transparent(true).build();
            var lineMat = Material3d.builder().lit(false).cullMode(GpuCullMode.NONE).build();

            return new Scene3d(
                    cam,
                    LightRig3d.STUDIO_DEFAULT,
                    Color.argb8(0xff0b1220),
                    List.of(
                            Node3d.helper("Grid", gridMesh, lineMat, Mat4.translation(0f, -0.95f, 0f)),
                            Node3d.helper("Axes", axesMesh, lineMat, Mat4.translation(0f, -0.94f, 0f)),
                            Node3d.of("Cube", cubeMesh, cubeMat, groupRot.multiply(Mat4.translation(0f, 0.1f, 0f))),
                            Node3d.of("Torus", torusMesh, torusMat,
                                    groupRot.multiply(Mat4.translation(0f, 0.1f, 0f))
                                            .multiply(Mat4.rotationZ(0.45f))
                                            .multiply(Mat4.rotationX(0.92f))),
                            Node3d.of("Sphere", sphereMesh, sphereMat,
                                    groupRot.multiply(Mat4.translation(1.55f, 0.95f, 0.65f)))));
        };

        var viewport = Viewport3D.orbit(controller, buildScene);
        viewport.preferHardwareGpu(useGpu3d.peek());
        viewport.onPick(hit -> {
            if (hit == null) {
                pickedId.set("");
                pickedText.set(state.messages().gr3dPickNone());
            } else {
                pickedId.set(hit.node().id());
                var pt = hit.worldPoint();
                pickedText.set(state.messages().gr3dPickHit(hit.node().id(), pt.x(), pt.y(), pt.z()));
            }
        });

        var spinner = new AutoRotate3dHost(autoRotate, spinAngle, viewport);

        var resetBtn = ActionButton.of(m.gr3dReset(), viewport::resetView)
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY);
        var litToggle = ToggleSwitch.controlled(m.gr3dLit(), lit, lit::set);
        var rotateToggle = ToggleSwitch.controlled(m.gr3dAutorotate(), autoRotate, on -> {
            autoRotate.set(on);
            spinner.markDirty(DirtyDomain.PAINT);
        });
        var gpuToggle = ToggleSwitch.controlled(m.gr3dHw(), useGpu3d, on -> {
            useGpu3d.set(on);
            viewport.preferHardwareGpu(on);
        });

        var modeBadge = GalleryComponents.badge(
                () -> useGpu3d.get() ? state.messages().gr3dHw() : state.messages().gr3dSw(),
                GalleryComponents.Tone.INFORMATIVE);
        var headerControls = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(modeBadge, gpuToggle, litToggle, rotateToggle, resetBtn);

        var pickCaption = GalleryComponents.boundText(pickedText::get, 12, 500, true);
        var frame = new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                Box.create().height(300f).clipContent(true).style(s -> s.rounded(12f)).child(spinner));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.gr3dTitle(), null, headerControls),
                        frame,
                        pickCaption));
    }

    /// Zero-idle-wakeup wrapper advancing the 3D scene rotation only while auto-rotate is enabled.
    @NotNullByDefault
    private static final class AutoRotate3dHost extends ContainerWidget implements FrameTicker {
        /// Toggle enabling continuous spin.
        private final BooleanSignal active;
        /// Rotation angle in radians.
        private final org.glavo.oruto.base.reactive.FloatSignal angle;
        /// Wrapped 3D viewport invalidated when {@link #angle} updates.
        private final Viewport3D viewport;
        /// Previous frame timestamp for delta clamping.
        private long lastNanos = -1L;

        /// Wraps {@code viewport} with optional ticker-driven rotation.
        AutoRotate3dHost(BooleanSignal active, org.glavo.oruto.base.reactive.FloatSignal angle, Viewport3D viewport) {
            this.active = active;
            this.angle = angle;
            this.viewport = viewport;
            children(viewport);
        }

        /// Registers the ticker for the mount lifetime (dormant while {@link #active} is false).
        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
            watchPaint(() -> {
                if (!active.get()) lastNanos = -1L;
            });
        }

        /// Only wakes the frame loop when auto-rotate is explicitly toggled on.
        @Override
        public boolean isActive() {
            return active.peek();
        }

        /// Advances Y-axis spin smoothly.
        @Override
        public void tick(long nanos) {
            if (!active.peek()) {
                lastNanos = -1L;
                return;
            }
            float step = 0f;
            if (lastNanos >= 0L) {
                long dt = nanos - lastNanos;
                if (dt > 0L && dt < 250_000_000L) {
                    step = (float) (dt * 0.65e-9);
                }
            }
            lastNanos = nanos;
            float delta = step;
            runtime().scheduleAfterCommit(() -> {
                if (isMounted() && active.peek()) {
                    if (delta != 0f) angle.set(angle.peek() + delta);
                    viewport.invalidateScene();
                }
            });
        }

        /// Passes full container size straight through to the inner {@link Viewport3D}.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 480f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 300f;
            var size = limits.constrain(new Size(w, h));
            cx.layout(viewport, BoxConstraints.tightFor(size.width(), size.height()), false);
            cx.place(viewport, 0f, 0f);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Card featuring a fluid triangle mesh and a pointer-draggable OpticalGlassSpec lens.
    private static Widget opticalGlassCard(GalleryState state) {
        var m = state.messages();
        var mesh = new FluidMeshCanvas(state);

        var grabHandle = Box.create().size(32f, 3f).style(s -> s
                .set(StyleKey.CORNER_RADII, CornerRadii.all(999f))
                .bg(Color.argb8(0x48ffffff)));

        var lensBody = Box.create().size(236f, 88f).style(s -> s
                .cursor(CursorShape.GRAB)
                .set(StyleKey.CORNER_RADII, CornerRadii.all(44f))
                .set(StyleKey.SHADOW, Shadow.outer(0f, 16f, 36f, -4f, Color.argb8(0x88000000)))
                .bind(StyleKey.OPTICAL_GLASS, () -> Optional.of(OpticalGlassSpec.liquid(
                        state.glassBlur.get(), state.glassRefraction.get(), state.glassDispersion.get(),
                        0.94f, Color.argb8(0x06e6f0ff)))))
                .child(Stack.create().alignment(Alignment.BOTTOM_CENTER).children(
                        Box.create().style(s -> s.paddingBlock(8f)).child(grabHandle)));

        var stage = Box.create().height(284f).clipContent(true).style(s -> s.rounded(14f)).child(
                new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                        new GlassStage(mesh, TextWidget.of(m.grFluidBg()).maxLines(1)
                                .style(s -> s.fontSize(42f).fontWeight(700).foreground(Color.argb8(0xebffffff))),
                                lensBody)));

        var animate = ToggleSwitch.controlled(m.grAnimate(), state.meshAnimated, enabled -> {
            state.meshAnimated.set(enabled);
            mesh.markDirty(DirtyDomain.PAINT);
            state.statusMessage.set(enabled ? m.grRunning() : m.grPaused());
        });

        var presets = Flex.create(FlexDirection.INLINE).gap(6f).children(
                glassPreset(m.grLiquid(), () -> setGlass(state, 1.2f, 28.0f, 4.0f)),
                glassPreset(m.grFrost(), () -> setGlass(state, 14.0f, 12.0f, 1.0f)),
                glassPreset(m.grPrism(), () -> setGlass(state, 0.5f, 36.0f, 8.0f)),
                glassPreset(m.grClear(), () -> setGlass(state, 0.0f, 22.0f, 1.2f)));

        var sliders = Flex.create(FlexDirection.INLINE).gap(16f).children(
                FlexItem.grow(1).applyTo(sliderField(m.grBlur(), state.glassBlur, 0f, 32f, 0.5f,
                        v -> String.format(m.locale(), "%.1f px", v))),
                FlexItem.grow(1).applyTo(sliderField(m.grRefraction(), state.glassRefraction, 0f, 40f, 0.5f,
                        v -> String.format(m.locale(), "%.1f", v))),
                FlexItem.grow(1).applyTo(sliderField(m.grDispersion(), state.glassDispersion, 0f, 10f, 0.5f,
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

    /// Shows QOI while an asynchronous PNG sample is pending.
    private static Widget imageCodecCard(GalleryState state, DemoImageStore imageStore,
                                         ReadableSignal<DemoImageStore.@Nullable CodecAsset> png, @Nullable ImageActions actions) {
        var m = state.messages();
        var qoi = imageStore.qoiAsset();
        var selected = Signal.computed(() -> {
            @Nullable var local = imageStore.imported.get();
            if (local != null) return local;
            @Nullable var sample = png.get();
            return sample != null && state.imageFormat.get().equals(ImageFormat.PNG) ? sample : qoi;
        });
        var metaBadge = GalleryComponents.badge(() -> {
            var asset = selected.get();
            return m.grImgMeta(asset.format().id().toUpperCase(java.util.Locale.ROOT),
                    asset.encodedBytes(), asset.decodeMicros());
        }, GalleryComponents.Tone.INFORMATIVE);

        var preview = Switch.of(
                Signal.computed(() -> selected.get().id() + ":"
                        + state.imageFit.get().name() + ":" + state.imageSampling.get().name()),
                ignored -> {
                    var asset = selected.peek();
                    var image = ImageWidget.of(asset.id(), new Size(asset.width(), asset.height()))
                            .fit(state.imageFit.peek())
                            .sampling(state.imageSampling.peek());
                    return Box.create().height(118f).clipContent(true).child(image);
                });

        var frame = GalleryComponents.subtlePanel(preview);

        java.util.function.Consumer<ImageFormat> showSample = format -> {
            state.imageFormat.set(format);
            if (actions != null) actions.reset();
        };
        var samples = Flex.create(FlexDirection.INLINE).gap(6f).children(
                new GalleryComponents.FilterChip(Signal.computed(() -> selected.get().id().equals(DemoImageStore.PNG_ARTWORK_ID)),
                        "PNG", () -> showSample.accept(ImageFormat.PNG)),
                new GalleryComponents.FilterChip(Signal.computed(() -> selected.get().id().equals(DemoImageStore.QOI_ARTWORK_ID)),
                        "QOI", () -> showSample.accept(ImageFormat.QOI)));

        var formats = actions == null ? samples : Flex.create(FlexDirection.INLINE).gap(8f).children(
                samples, ActionButton.of(m.edOpen(), actions::open).size(ControlSize.S).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.pdfExportDlg(), () -> actions.export(selected.peek()))
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY));

        var fitSelect = ComboBox.controlled(List.of(ImageFit.values()), ImageFit::name, state.imageFit, state.imageFit::set);
        var nearest = ToggleSwitch.controlled(m.grImgNearest(),
                Signal.computedBoolean(() -> state.imageSampling.get() == ImageSampling.NEAREST),
                on -> state.imageSampling.set(on ? ImageSampling.NEAREST : ImageSampling.LINEAR));

        var controls = Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(fitSelect, nearest);

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.grImageTitle(), null, metaBadge),
                        new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                                frame),
                        formats, controls));
    }

    /// Builds a deep-space cosmic nebula mesh displaced gently by animation phase.
    private static TriangleMesh fluidMesh(double phase) {
        int cols = 9;
        int rows = 5;
        float[] xy = new float[cols * rows * 2];
        int[] rgba = new int[cols * rows];
        int[] indices = new int[(cols - 1) * (rows - 1) * 6];
        int next = 0;
        for (int y = 0; y < rows; y++) {
            float v = y / (float) (rows - 1);
            for (int x = 0; x < cols; x++) {
                float u = x / (float) (cols - 1);
                int p = y * cols + x;
                double angle = x * 0.9 + y * 1.4;
                xy[p * 2] = x * 80f + (x == 0 || x == cols - 1 ? 0f : (float) Math.sin(phase + angle) * 24f);
                xy[p * 2 + 1] = y * 60f + (y == 0 || y == rows - 1 ? 0f : (float) Math.cos(phase - angle) * 16f);
                rgba[p] = toMeshRgba(cosmosColor(u, v, phase));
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

    /// Converts 0xAARRGGBB into TriangleMesh's low-byte-red 0xAABBGGRR format.
    private static int toMeshRgba(int argb) {
        return (argb & 0xff00ff00) | ((argb & 0xff) << 16) | ((argb >>> 16) & 0xff);
    }

    /// Evaluates an obsidian space void with only a whisper of midnight indigo behind the nucleus.
    private static int cosmosColor(float u, float v, double phase) {
        float drift = (float) Math.sin(phase * 0.4) * 0.02f;
        float dist = (float) Math.hypot((u - (0.50f + drift)) * 1.15f, (v - 0.52f) * 1.55f);
        float inner = Math.max(0f, 1f - dist / 0.72f);
        inner = inner * inner * (3f - 2f * inner);
        return lerpArgb(0xff020308, 0xff050916, inner);
    }

    /// Linearly blends two opaque packed ARGB colors channel by channel.
    private static int lerpArgb(int a, int b, float t) {
        float k = Math.clamp(t, 0f, 1f);
        int r = Math.round(((a >>> 16) & 255) + (((b >>> 16) & 255) - ((a >>> 16) & 255)) * k);
        int g = Math.round(((a >>> 8) & 255) + (((b >>> 8) & 255) - ((a >>> 8) & 255)) * k);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * k);
        return 0xff000000 | (r << 16) | (g << 8) | bl;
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
        private float stageW = 640f, stageH = 284f;

        /// Configures the draggable lens stage.
        GlassStage(Widget mesh, Widget watermark, Widget lens) {
            this.mesh = mesh;
            this.watermark = watermark;
            this.lens = lens;
            children(mesh, watermark, lens);
            onPointer(EventPhase.CAPTURING, this::handlePointer);
            onPointer(EventPhase.AT_TARGET, this::handlePointer);
        }

        /// Clears active lens drag state on unmount.
        @Override
        protected void onUnmount() {
            dragPointer = -1;
            super.onUnmount();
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

    /// Responsive deep-space canvas featuring a rotating 3D-tilted spiral galaxy (Astra promo style).
    @NotNullByDefault
    private static final class FluidMeshCanvas extends MeshWidget implements FrameTicker {
        /// Number of distant static void stars.
        private static final int FIELD_STAR_COUNT = 90;
        /// Normalized horizontal void star coordinates.
        private static final float @Unmodifiable [] FIELD_U = new float[FIELD_STAR_COUNT];
        /// Normalized vertical void star coordinates.
        private static final float @Unmodifiable [] FIELD_V = new float[FIELD_STAR_COUNT];
        /// Void star radii in logical pixels.
        private static final float @Unmodifiable [] FIELD_R = new float[FIELD_STAR_COUNT];
        /// Void star baseline opacity.
        private static final float @Unmodifiable [] FIELD_ALPHA = new float[FIELD_STAR_COUNT];
        /// Void star packed RGB tints.
        private static final int @Unmodifiable [] FIELD_RGB = new int[FIELD_STAR_COUNT];
        /// Void star scintillation phase offsets.
        private static final float @Unmodifiable [] FIELD_PHASE = new float[FIELD_STAR_COUNT];

        /// Number of stars orbiting inside the three-population spiral galaxy.
        private static final int GALAXY_STAR_COUNT = 660;
        /// Normalized galactic radii in [0.01, 1.0].
        private static final float @Unmodifiable [] GAL_R = new float[GALAXY_STAR_COUNT];
        /// Intrinsic polar angles in radians along the logarithmic spiral arms.
        private static final float @Unmodifiable [] GAL_ANGLE = new float[GALAXY_STAR_COUNT];
        /// Intrinsic star core radii in logical pixels.
        private static final float @Unmodifiable [] GAL_SIZE = new float[GALAXY_STAR_COUNT];
        /// Intrinsic baseline star opacity.
        private static final float @Unmodifiable [] GAL_ALPHA = new float[GALAXY_STAR_COUNT];
        /// Spectral RGB star colors by galactic radius.
        private static final int @Unmodifiable [] GAL_RGB = new int[GALAXY_STAR_COUNT];
        /// Scintillation phase offsets for galactic stars.
        private static final float @Unmodifiable [] GAL_PHASE = new float[GALAXY_STAR_COUNT];

        /// Number of soft rotating nebula mist wisps embedded along the primary spiral arms.
        private static final int NEBULA_COUNT = 14;
        /// Normalized radial positions of nebula wisps.
        private static final float @Unmodifiable [] NEB_R = new float[NEBULA_COUNT];
        /// Intrinsic polar angles of nebula wisps.
        private static final float @Unmodifiable [] NEB_ANGLE = new float[NEBULA_COUNT];
        /// Wisp radii relative to the galactic major radius.
        private static final float @Unmodifiable [] NEB_SIZE = new float[NEBULA_COUNT];
        /// Packed RGB colors (without alpha) for nebula wisps.
        private static final int @Unmodifiable [] NEB_RGB = new int[NEBULA_COUNT];
        /// Low peak opacity bytes (22..32) for seamless Gaussian mist layering.
        private static final int @Unmodifiable [] NEB_ALPHA = new int[NEBULA_COUNT];

        /// Number of subtle rotating 4-point diffraction star glints on the arms.
        private static final int HERO_COUNT = 6;
        /// Normalized radii of hero arm stars.
        private static final float @Unmodifiable [] HERO_R = new float[HERO_COUNT];
        /// Intrinsic polar angles of hero arm stars.
        private static final float @Unmodifiable [] HERO_ANGLE = new float[HERO_COUNT];
        /// Spike lengths in logical pixels.
        private static final float @Unmodifiable [] HERO_SPIKE = new float[HERO_COUNT];
        /// Packed RGB tints of hero stars.
        private static final int @Unmodifiable [] HERO_RGB = new int[HERO_COUNT];

        /// Diagonal tilt angle of the galactic plane in radians.
        private static final float PLANE_TILT = -0.18f;
        /// Cosine of galactic plane inclination.
        private static final float COS_TILT = (float) Math.cos(PLANE_TILT);
        /// Sine of galactic plane inclination.
        private static final float SIN_TILT = (float) Math.sin(PLANE_TILT);
        /// Elliptical vertical foreshortening factor for 3D oblique perspective.
        private static final float DISK_TILT_Y = 0.36f;

        /// Core spectral tints.
        private static final int @Unmodifiable [] CORE_TINTS = {0xffffff, 0xfff6e8, 0xe0f2fe};
        /// Mid spiral-arm O/B star tints.
        private static final int @Unmodifiable [] ARM_TINTS = {0xffffff, 0xdbeafe, 0x7dd3fc, 0x93c5fd};
        /// Outer dusty arm tints.
        private static final int @Unmodifiable [] OUTER_TINTS = {0xa5b4fc, 0xc4b5fd, 0xcfe8ff};
        /// Distant field star tints.
        private static final int @Unmodifiable [] FIELD_TINTS = {0xffffff, 0xcfe8ff, 0x93c5fd, 0xfff5e4, 0xd8b4fe};
        /// Subtle deep-space spiral mist RGB palette (never opaque white).
        private static final int @Unmodifiable [] NEBULA_RGB_PALETTE = {
                0x1d4ed8, 0x2563eb, 0x0284c7, 0x6366f1, 0x7c3aed
        };

        static {
            long seed = 0x51a7_a574_a0c0_2026L;
            // Distant static field stars across the near-black void.
            for (int i = 0; i < FIELD_STAR_COUNT; i++) {
                seed = nextRand(seed);
                FIELD_U[i] = randFloat(seed);
                seed = nextRand(seed);
                FIELD_V[i] = randFloat(seed);
                seed = nextRand(seed);
                float sp = randFloat(seed);
                FIELD_R[i] = 0.45f + sp * sp * 0.65f;
                seed = nextRand(seed);
                FIELD_ALPHA[i] = 0.18f + randFloat(seed) * 0.54f;
                seed = nextRand(seed);
                FIELD_RGB[i] = FIELD_TINTS[(int) (randFloat(seed) * FIELD_TINTS.length)];
                seed = nextRand(seed);
                FIELD_PHASE[i] = randFloat(seed) * 6.283185f;
            }
            // Population 1: dense sparkling galactic nucleus (100 stars).
            for (int i = 0; i < 100; i++) {
                seed = nextRand(seed);
                float u = randFloat(seed);
                float r = 0.01f + u * u * 0.24f;
                seed = nextRand(seed);
                GAL_R[i] = r;
                GAL_ANGLE[i] = randFloat(seed) * 6.283185f;
                seed = nextRand(seed);
                float sp = randFloat(seed);
                GAL_SIZE[i] = 0.50f + sp * sp * 0.85f;
                seed = nextRand(seed);
                GAL_ALPHA[i] = 0.42f + randFloat(seed) * 0.54f;
                seed = nextRand(seed);
                GAL_RGB[i] = CORE_TINTS[(int) (randFloat(seed) * CORE_TINTS.length)];
                seed = nextRand(seed);
                GAL_PHASE[i] = randFloat(seed) * 6.283185f;
            }
            // Population 2: fine spiral dust-lane micro-stars (340 stars).
            for (int i = 100; i < 440; i++) {
                seed = nextRand(seed);
                float u = randFloat(seed);
                float r = 0.08f + (float) Math.pow(u, 1.15) * 0.92f;
                boolean spur = (i % 4 == 3);
                float armBase = spur
                        ? ((i / 4) % 2 == 0 ? 1.5707964f : 4.712389f)
                        : ((i % 2) * 3.1415927f);
                seed = nextRand(seed);
                float g1 = randFloat(seed);
                seed = nextRand(seed);
                float g2 = randFloat(seed);
                seed = nextRand(seed);
                float g3 = randFloat(seed);
                float scatter = (g1 + g2 + g3 - 1.5f) * (0.07f + 0.28f * r) * (spur ? 1.25f : 1.0f);
                GAL_R[i] = r;
                GAL_ANGLE[i] = armBase + r * 4.6f + scatter;
                seed = nextRand(seed);
                GAL_SIZE[i] = 0.45f + randFloat(seed) * 0.50f;
                seed = nextRand(seed);
                GAL_ALPHA[i] = 0.18f + randFloat(seed) * 0.38f;
                seed = nextRand(seed);
                int[] palette = r < 0.26f ? CORE_TINTS : (r < 0.72f ? ARM_TINTS : OUTER_TINTS);
                GAL_RGB[i] = palette[(int) (randFloat(seed) * palette.length)];
                seed = nextRand(seed);
                GAL_PHASE[i] = randFloat(seed) * 6.283185f;
            }
            // Population 3: bright O/B ridge stars tightly tracing both main spiral arms (220 stars).
            for (int i = 440; i < GALAXY_STAR_COUNT; i++) {
                seed = nextRand(seed);
                float u = randFloat(seed);
                float r = 0.08f + (float) Math.pow(u, 1.10) * 0.90f;
                float armBase = (i % 2) * 3.1415927f;
                seed = nextRand(seed);
                float g1 = randFloat(seed);
                seed = nextRand(seed);
                float g2 = randFloat(seed);
                float scatter = (g1 + g2 - 1.0f) * (0.04f + 0.16f * r);
                GAL_R[i] = r;
                GAL_ANGLE[i] = armBase + r * 4.6f + scatter;
                seed = nextRand(seed);
                float sp = randFloat(seed);
                GAL_SIZE[i] = 0.75f + sp * sp * 0.90f;
                seed = nextRand(seed);
                GAL_ALPHA[i] = 0.48f + randFloat(seed) * 0.50f;
                seed = nextRand(seed);
                int[] palette = r < 0.22f ? CORE_TINTS : (r < 0.70f ? ARM_TINTS : OUTER_TINTS);
                GAL_RGB[i] = palette[(int) (randFloat(seed) * palette.length)];
                seed = nextRand(seed);
                GAL_PHASE[i] = randFloat(seed) * 6.283185f;
            }
            // Soft deep-toned Gaussian mist wisps along both primary spiral arms.
            for (int i = 0; i < NEBULA_COUNT; i++) {
                float frac = i / (float) (NEBULA_COUNT - 1);
                float r = 0.18f + frac * 0.62f;
                float armBase = (i % 2) * 3.1415927f;
                seed = nextRand(seed);
                float jitter = (randFloat(seed) - 0.5f) * 0.14f;
                NEB_R[i] = r;
                NEB_ANGLE[i] = armBase + r * 4.6f + jitter;
                NEB_SIZE[i] = 0.16f + 0.08f * (1.0f - frac * 0.4f);
                NEB_RGB[i] = NEBULA_RGB_PALETTE[i % NEBULA_RGB_PALETTE.length];
                seed = nextRand(seed);
                NEB_ALPHA[i] = 0x16 + Math.round(randFloat(seed) * 0x0a);
            }
            // Six subtle rotating diffraction glints embedded on the primary spiral arms.
            float[] heroRadii = {0.26f, 0.42f, 0.55f, 0.64f, 0.78f, 0.85f};
            float[] heroSpikes = {10f, 8.5f, 9f, 8f, 7f, 6.5f};
            int[] heroColors = {0xffffff, 0xcfe8ff, 0xe0f2fe, 0xfff6e8, 0x93c5fd, 0xc4b5fd};
            for (int i = 0; i < HERO_COUNT; i++) {
                float r = heroRadii[i];
                HERO_R[i] = r;
                HERO_ANGLE[i] = (i % 2) * 3.1415927f + r * 4.6f + (i == 2 ? 0.12f : -0.08f);
                HERO_SPIKE[i] = heroSpikes[i];
                HERO_RGB[i] = heroColors[i];
            }
        }

        /// Advances the deterministic 64-bit LCG state.
        private static long nextRand(long s) {
            return s * 6364136223846793005L + 1442695040888963407L;
        }

        /// Maps upper bits of a 64-bit LCG state to [0, 1).
        private static float randFloat(long s) {
            return ((s >>> 40) & 0xffffff) / (float) (1 << 24);
        }

        /// Shared graphics lab state.
        private final GalleryState state;
        /// Latest displaced void mesh snapshot.
        private TriangleMesh current = fluidMesh(0d);
        /// Continuous rotation angle in radians, preserved cleanly across pause/resume.
        private double currentPhase;
        /// Previous frame timestamp for seamless delta accumulation, or -1 before first tick.
        private long lastTickNanos = -1L;

        /// Creates the galaxy canvas.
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

        /// Runs only when animation is active.
        @Override
        public boolean isActive() {
            return state.meshAnimated.peek();
        }

        /// Advances galactic rotation smoothly via clamped frame deltas (~14s per revolution).
        @Override
        public void tick(long nanos) {
            if (!state.meshAnimated.peek()) {
                lastTickNanos = -1L;
                return;
            }
            if (lastTickNanos >= 0L) {
                long dt = nanos - lastTickNanos;
                if (dt > 0L && dt < 250_000_000L) {
                    currentPhase += dt * 0.45e-9;
                }
            }
            lastTickNanos = nanos;
            current = fluidMesh(currentPhase);
            runtime().scheduleAfterCommit(() -> markDirty(DirtyDomain.PAINT));
        }

        /// Fills allocated stage bounds.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 284f;
            var size = limits.constrain(new Size(w, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the deep-space mesh and paints the 3D-tilted rotating spiral galaxy in 1:1 logical pixels.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            if (area.width() <= 0f || area.height() <= 0f) return;
            canvas.withTransform(Affine.scale(area.width() / 640f, area.height() / 240f),
                    scaled -> scaled.drawTriangleMesh(current));
            paintGalaxyBackdrop(canvas, area.width(), area.height(), currentPhase);
        }

        /// Builds a 6-stop perceptual Gaussian radial gradient that fades cleanly to zero with no ring edge.
        private static RadialGradient gaussianRadial(float cx, float cy, float radius, int rgb, int peakAlpha) {
            int a0 = Math.clamp(peakAlpha, 0, 255);
            int a1 = Math.round(a0 * 0.62f);
            int a2 = Math.round(a0 * 0.28f);
            int a3 = Math.round(a0 * 0.09f);
            int a4 = Math.round(a0 * 0.018f);
            return Gradient.radial(new Point(cx, cy), radius, List.of(
                    new ColorStop(0.00f, Color.argb8((a0 << 24) | rgb)),
                    new ColorStop(0.20f, Color.argb8((a1 << 24) | rgb)),
                    new ColorStop(0.40f, Color.argb8((a2 << 24) | rgb)),
                    new ColorStop(0.60f, Color.argb8((a3 << 24) | rgb)),
                    new ColorStop(0.80f, Color.argb8((a4 << 24) | rgb)),
                    new ColorStop(1.00f, Color.argb8(rgb))),
                    GradientSpread.CLAMP, GradientInterpolation.SRGB);
        }

        /// Paints outer void stars, Gaussian spiral mist wisps, radiant nucleus, 660 stars, and subtle glints.
        private static void paintGalaxyBackdrop(Canvas canvas, float w, float h, double phase) {
            float cx = w * 0.50f;
            float cy = h * 0.52f;
            float majorR = Math.min(w * 0.44f, h * 1.25f);

            // 1. Distant static outer-space field stars with gentle scintillation.
            for (int i = 0; i < FIELD_STAR_COUNT; i++) {
                float sx = FIELD_U[i] * w;
                float sy = FIELD_V[i] * h;
                float twinkle = 0.84f + 0.16f * (float) Math.sin(phase * 2.2 + FIELD_PHASE[i]);
                int aByte = Math.round(Math.clamp(FIELD_ALPHA[i] * twinkle, 0f, 1f) * 255f);
                canvas.fillCircle(sx, sy, FIELD_R[i], Brush.solid(Color.argb8((aByte << 24) | FIELD_RGB[i])));
            }

            // 2. Subtle axis-aligned elliptical galactic disk halo (avoids rotated radial gradient distortion).
            canvas.withTransform(
                    Affine.translate(cx, cy).multiply(Affine.scale(1f, 0.44f)),
                    disk -> disk.fillCircle(0f, 0f, majorR * 1.02f,
                            gaussianRadial(0f, 0f, majorR * 1.02f, 0x1d4ed8, 0x26)));

            // 3. Soft rotating spiral-arm mist wisps flattened with axis-aligned Gaussian falloff.
            for (int i = 0; i < NEBULA_COUNT; i++) {
                double ang = NEB_ANGLE[i] - phase;
                float lx = (float) Math.cos(ang) * NEB_R[i] * majorR;
                float ly = (float) Math.sin(ang) * NEB_R[i] * majorR * DISK_TILT_Y;
                float sx = cx + lx * COS_TILT - ly * SIN_TILT;
                float sy = cy + lx * SIN_TILT + ly * COS_TILT;
                float cloudR = NEB_SIZE[i] * majorR;
                int rgb = NEB_RGB[i];
                int peakAlpha = NEB_ALPHA[i];
                canvas.withTransform(
                        Affine.translate(sx, sy).multiply(Affine.scale(1f, 0.55f)),
                        wisp -> wisp.fillCircle(0f, 0f, cloudR, gaussianRadial(0f, 0f, cloudR, rgb, peakAlpha)));
            }

            // 4. Seamless multi-layered Gaussian galactic nucleus (axis-aligned flattening).
            canvas.withTransform(
                    Affine.translate(cx, cy).multiply(Affine.scale(1f, 0.46f)),
                    bulge -> {
                        bulge.fillCircle(0f, 0f, majorR * 0.40f,
                                gaussianRadial(0f, 0f, majorR * 0.40f, 0x3b82f6, 0x34));
                        bulge.fillCircle(0f, 0f, majorR * 0.22f,
                                gaussianRadial(0f, 0f, majorR * 0.22f, 0xbae6fd, 0x48));
                    });
            canvas.fillCircle(cx, cy, 34f, gaussianRadial(cx, cy, 34f, 0xffffff, 0x62));

            // 5. Three-population rotating spiral stars with 3D front/back depth modulation.
            for (int i = 0; i < GALAXY_STAR_COUNT; i++) {
                double ang = GAL_ANGLE[i] - phase;
                float sinA = (float) Math.sin(ang);
                float lx = (float) Math.cos(ang) * GAL_R[i] * majorR;
                float ly = sinA * GAL_R[i] * majorR * DISK_TILT_Y;
                float sx = cx + lx * COS_TILT - ly * SIN_TILT;
                float sy = cy + lx * SIN_TILT + ly * COS_TILT;
                float depth = 0.84f + 0.28f * (0.5f + 0.5f * sinA);
                float twinkle = 0.86f + 0.14f * (float) Math.sin(phase * 2.4 + GAL_PHASE[i]);
                float alpha = Math.clamp(GAL_ALPHA[i] * depth * twinkle, 0f, 1f);
                float r = GAL_SIZE[i];
                int rgb = GAL_RGB[i];
                if (r >= 1.38f) {
                    int haloA = Math.round(alpha * 56f);
                    canvas.fillCircle(sx, sy, r * 4.2f, gaussianRadial(sx, sy, r * 4.2f, rgb, haloA));
                }
                int aByte = Math.round(alpha * 255f);
                canvas.fillCircle(sx, sy, r, Brush.solid(Color.argb8((aByte << 24) | rgb)));
            }

            // 6. Six rotating 4-point diffraction star glints along the primary arms.
            for (int i = 0; i < HERO_COUNT; i++) {
                double ang = HERO_ANGLE[i] - phase;
                float lx = (float) Math.cos(ang) * HERO_R[i] * majorR;
                float ly = (float) Math.sin(ang) * HERO_R[i] * majorR * DISK_TILT_Y;
                float sx = cx + lx * COS_TILT - ly * SIN_TILT;
                float sy = cy + lx * SIN_TILT + ly * COS_TILT;
                paintHeroStar(canvas, sx, sy, HERO_SPIKE[i], HERO_RGB[i]);
            }
        }

        /// Paints a crisp star core with delicate cross diffraction spikes and Gaussian halo.
        private static void paintHeroStar(Canvas canvas, float cx, float cy, float spikeLen, int rgb) {
            canvas.fillCircle(cx, cy, spikeLen * 1.1f, gaussianRadial(cx, cy, spikeLen * 1.1f, rgb, 0x38));
            var spikes = Path.builder();
            spikes.moveTo(cx - spikeLen, cy);
            spikes.lineTo(cx + spikeLen, cy);
            spikes.moveTo(cx, cy - spikeLen);
            spikes.lineTo(cx, cy + spikeLen);
            canvas.strokePath(spikes.build(), Stroke.width(0.85f).capRound(),
                    Brush.solid(Color.argb8(0x88000000 | rgb)));
            canvas.fillCircle(cx, cy, 1.9f, Brush.solid(Color.argb8(0xffffffff)));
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

        /// Clears active handle drag state on unmount.
        @Override
        protected void onUnmount() {
            dragPointer = -1;
            activeHandle = -1;
            super.onUnmount();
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
            var size = limits.constrain(new Size(w, VECTOR_HEIGHT));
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

    /// Curated pure-SVG emblem demonstrating CSS `<style>`, linear/radial gradients, `<clipPath>`, and `<use>`.
    private static final String SVG_PRESET_EMBLEM = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 160 160">
              <style>
                .ring { fill: none; stroke: url(#edgeGrad); stroke-width: 6; }
                .petal { fill: url(#coreGrad); opacity: 0.88; }
              </style>
              <defs>
                <linearGradient id="edgeGrad" x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0%" stop-color="#38bdf8"/>
                  <stop offset="50%" stop-color="#6366f1"/>
                  <stop offset="100%" stop-color="#ec4899"/>
                </linearGradient>
                <radialGradient id="coreGrad" cx="0.5" cy="0.35" r="0.65">
                  <stop offset="0%" stop-color="#fde047"/>
                  <stop offset="100%" stop-color="#f97316"/>
                </radialGradient>
                <clipPath id="badgeClip">
                  <circle cx="80" cy="80" r="64"/>
                </clipPath>
                <path id="blade" d="M80 28C96 50 96 68 80 80C64 68 64 50 80 28Z"/>
              </defs>
              <circle cx="80" cy="80" r="66" fill="#0f172a"/>
              <g clip-path="url(#badgeClip)">
                <use href="#blade" class="petal"/>
                <use href="#blade" class="petal" transform="rotate(60 80 80)"/>
                <use href="#blade" class="petal" transform="rotate(120 80 80)"/>
                <use href="#blade" class="petal" transform="rotate(180 80 80)"/>
                <use href="#blade" class="petal" transform="rotate(240 80 80)"/>
                <use href="#blade" class="petal" transform="rotate(300 80 80)"/>
              </g>
              <circle cx="80" cy="80" r="66" class="ring"/>
              <circle cx="80" cy="80" r="14" fill="#f8fafc"/>
            </svg>
            """;

    /// Curated pure-SVG geometric arcs demonstrating exact W3C F.6.5/F.6.6 elliptical arcs and dash arrays.
    private static final String SVG_PRESET_ARCS = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 160 160">
              <rect x="0" y="0" width="160" height="160" rx="16" fill="#111827"/>
              <g transform="translate(80 80)">
                <path d="M-52 0a52 52 0 01104 0a52 52 0 01-104 0Z" fill="none" stroke="#334155" stroke-width="2" stroke-dasharray="6 4"/>
                <path d="M-44 0A44 44 0 0 1 44 0" fill="none" stroke="#38bdf8" stroke-width="6" stroke-linecap="round"/>
                <path d="M0 -44A44 44 0 0 1 44 0" fill="none" stroke="#a855f7" stroke-width="4" stroke-linecap="round" transform="rotate(45)"/>
                <path d="M-28 0a28 18 25 0156 0a28 18 25 01-56 0Z" fill="none" stroke="#34d399" stroke-width="3"/>
                <path d="M-28 0a28 18 -25 0156 0a28 18 -25 01-56 0Z" fill="none" stroke="#fbbf24" stroke-width="3"/>
                <circle cx="0" cy="0" r="7" fill="#f8fafc"/>
              </g>
            </svg>
            """;

    /// Lucide-style SVGO-minified `currentColor` icon specimens.
    private static final String SVG_ICON_SPARK = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <path d="M12 2l2.4 7.2L22 12l-7.6 2.8L12 22l-2.4-7.2L2 12l7.6-2.8Z"/>
            </svg>
            """;

    private static final String SVG_ICON_LAYERS = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <path d="M12 2L2 7l10 5 10-5-10-5zM2 17l10 5 10-5M2 12l10 5 10-5"/>
            </svg>
            """;

    private static final String SVG_ICON_COMPASS = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <circle cx="12" cy="12" r="9"/>
              <path d="M16 8l-2 6-6 2 2-6z"/>
            </svg>
            """;

    private static final String SVG_ICON_PEN = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <path d="M12 19l7-7 3 3-7 7-3-3zM18 13l-1.5-7.5L2 2l3.5 14.5L13 18l5-5z"/>
            </svg>
            """;

    /// Builds the interactive Pure-Java SVG Vector Studio card.
    private static Widget svgStudioCard(GalleryState state, PdfExportOptions pdfOptions) {
        var m = state.messages();
        var preset = Signal.of("emblem");
        var zoom = Signal.of(1.0f);
        var tint = Signal.of(Color.argb8(0xff38bdf8));
        var source = Signal.of(SVG_PRESET_EMBLEM);
        var docSignal = Signal.of(SvgDocument.parse(SVG_PRESET_EMBLEM));
        var statusText = Signal.of(m.grSvgParseOk(Integer.toString(docSignal.peek().nodeCount())));

        var sparkDoc = SvgDocument.parse(SVG_ICON_SPARK);
        var layersDoc = SvgDocument.parse(SVG_ICON_LAYERS);
        var compassDoc = SvgDocument.parse(SVG_ICON_COMPASS);
        var penDoc = SvgDocument.parse(SVG_ICON_PEN);

        java.util.function.Consumer<String> applySource = xml -> {
            source.set(xml);
            try {
                var parsed = SvgDocument.parse(xml);
                docSignal.set(parsed);
                statusText.set(m.grSvgParseOk(Integer.toString(parsed.nodeCount())));
            } catch (SvgException ex) {
                statusText.set(m.grSvgParseError(ex.getMessage() == null ? "error" : ex.getMessage()));
            }
        };

        var presetSelector = SegmentedControl.controlled(List.of(
                SegmentOption.of("emblem", m.grSvgPresetEmblem()),
                SegmentOption.of("arcs", m.grSvgPresetArcs()),
                SegmentOption.of("icons", m.grSvgPresetIcons())),
                preset,
                next -> {
                    preset.set(next);
                    switch (next) {
                        case "arcs" -> applySource.accept(SVG_PRESET_ARCS);
                        case "icons" -> applySource.accept(SVG_ICON_SPARK);
                        default -> applySource.accept(SVG_PRESET_EMBLEM);
                    }
                });

        var zoomSlider = sliderField(m.grSvgZoom(), zoom, 0.5f, 8.0f, 0.25f,
                v -> String.format("%.2fx", v));
        var tintPicker = FormField.of(m.grSvgTint(), ColorPicker.controlled(tint, tint::set));

        var preview = new SvgStudioPreview(docSignal, zoom, tint);

        var iconRow = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                IconButton.custom(SvgIcons.painter(sparkDoc), "Spark", () -> applySource.accept(SVG_ICON_SPARK)),
                IconButton.custom(SvgIcons.painter(layersDoc), "Layers", () -> applySource.accept(SVG_ICON_LAYERS)),
                IconButton.custom(SvgIcons.painter(compassDoc), "Compass", () -> applySource.accept(SVG_ICON_COMPASS)),
                IconButton.custom(SvgIcons.painter(penDoc), "Pen", () -> applySource.accept(SVG_ICON_PEN)));

        var editor = TextArea.controlled(source, applySource::accept).rows(8);

        var exportButton = ActionButton.of(m.grSvgExportPdf(), () -> {
            var doc = docSignal.peek();
            var scene = doc.toScene(doc.intrinsicSize(), Color.WHITE,
                    SvgRenderOptions.DEFAULT.withCurrentColor(tint.peek()).withFit(SvgAspectFit.CONTAIN));
            byte[] pdfBytes = PdfDocument.create(PdfMetadata.EMPTY, pdfOptions).addPage(scene)
                    .toByteArray(PdfResources.EMPTY);
            statusText.set(m.grSvgExportDone(Integer.toString(pdfBytes.length)));
        }).variant(ControlVariant.ACCENT).size(ControlSize.S);

        var controls = Flex.create(FlexDirection.INLINE).gap(14f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                presetSelector,
                iconRow,
                exportButton);

        var bodyRow = Flex.create(FlexDirection.INLINE).gap(16f).crossAxisAlignment(CrossAxisAlignment.START).children(
                FlexItem.grow(1).applyTo(Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(preview, zoomSlider, tintPicker)),
                FlexItem.grow(1).applyTo(Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(
                                FormField.of(m.grSvgSource(), editor),
                                GalleryComponents.boundText(statusText::get, 11, 500, false))));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(GalleryComponents.text(m.grSvgTitle(), 15f, 600, false), controls, bodyRow));
    }

    /// Zoomable vector preview surface for the SVG Vector Studio card.
    @NotNullByDefault
    private static final class SvgStudioPreview extends Widget implements OverlayPainter {
        /// Active parsed SVG document.
        private final Signal<SvgDocument> docSignal;
        /// Live zoom factor (`0.5` .. `8.0`).
        private final Signal<Float> zoom;
        /// Live `currentColor` tint swatch.
        private final Signal<Color> tint;

        /// Creates a preview bound to reactive SVG document, zoom, and tint signals.
        SvgStudioPreview(Signal<SvgDocument> docSignal, Signal<Float> zoom, Signal<Color> tint) {
            this.docSignal = docSignal;
            this.zoom = zoom;
            this.tint = tint;
        }

        /// Subscribes to preview inputs and active theme palette.
        @Override
        protected void onMount() {
            watchPaint(() -> {
                docSignal.get();
                zoom.get();
                tint.get();
                Theme.from(environment());
            });
        }

        /// Reserves a balanced vector viewport inside the card.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 280f;
            var size = limits.constrain(new Size(w, 220f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Renders the vector SVG clipped to the preview area at the selected zoom level.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            var palette = Theme.from(environment()).palette();
            canvas.fillRect(area, Brush.solid(palette.surfaceSubtle()));
            var doc = docSignal.peek();
            float z = zoom.peek();
            float drawW = 160f * z;
            float drawH = 160f * z;
            var dest = new Rect(area.centerX() - drawW * 0.5f, area.centerY() - drawH * 0.5f, drawW, drawH);
            var opts = SvgRenderOptions.DEFAULT
                    .withCurrentColor(doc.usesCurrentColor() ? tint.peek() : palette.textPrimary())
                    .withFit(SvgAspectFit.CONTAIN);
            canvas.withClip(area, clipped -> doc.paint(clipped, dest, opts));
        }
    }
}
