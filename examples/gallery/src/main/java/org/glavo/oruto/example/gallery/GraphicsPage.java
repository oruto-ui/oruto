package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.ReadableStage;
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
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Image;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.MeshWidget;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.particles.ParticleAtlas;
import org.glavo.oruto.particles.ParticleEmitter;
import org.glavo.oruto.particles.ParticleLayer;
import org.glavo.oruto.particles.ParticleLayerWidget;
import org.glavo.oruto.particles.ParticlePresets;
import org.glavo.oruto.particles.ParticleSystemController;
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
import org.glavo.oruto.scene3d.Camera3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.Node3D;
import org.glavo.oruto.scene3d.OrbitCameraController;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Texture3D;
import org.glavo.oruto.scene3d.Viewport3DWidget;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.print.PDFDocument;
import org.glavo.oruto.print.PDFExportOptions;
import org.glavo.oruto.print.PDFMetadata;
import org.glavo.oruto.print.PDFResources;
import org.glavo.oruto.svg.SVGAspectFit;
import org.glavo.oruto.svg.SVGDocument;
import org.glavo.oruto.svg.SVGException;
import org.glavo.oruto.svg.SVGRenderOptions;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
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

    static WidgetSpec sliderField(GalleryState state, String label, Signal<Float> value, float min, float max, float step,
                                  java.util.function.Function<Float, String> format) {
        var slider = Slider.controlled(min, max, step,
                Signal.computedDouble(() -> value.get().doubleValue()),
                next -> value.set((float) next))
                .showValueBubble(true)
                .formatValue(v -> format.apply((float) v));
        return FormField.of(label, slider)
                .trailing(GalleryComponents.boundText(state.theme, () -> format.apply(value.get()), 12, 600, true));
    }

    /// Adds the desktop image codec demo.
    static WidgetSpec build(GalleryState state, WindowHostSession session, DemoImageStore imageStore) {
        return build(state, session, imageStore, GraphicsPage::blockUIThread, PDFExportOptions.DEFAULT,
                () -> imageCodecCard(state, imageStore, Signal.of(imageStore.pngAsset()), null));
    }

    /// Stalls only the JVM event loop during an explicit stress test.
    private static void blockUIThread() {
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
    static WidgetSpec browser(GalleryState state, WindowHostSession session, Runnable blockUiThread, DemoImageStore images,
                              ReadableSignal<DemoImageStore.@Nullable CodecAsset> png, @Nullable ImageActions actions) {
        return build(state, session, images, blockUiThread, new PDFExportOptions(false, true, false),
                () -> imageCodecCard(state, images, png, actions));
    }

    /// Shares the four-tab Graphics & 3D workspace across desktop and browser renderers.
    private static WidgetSpec build(GalleryState state, WindowHostSession session, DemoImageStore imageStore,
                                    Runnable blockUiThread, PDFExportOptions pdfOptions,
                                    java.util.function.Supplier<WidgetSpec> codecCard) {
        var m = state.messages();
        var tabs = Tabs.controlled(List.of(
                TabItem.of(GalleryState.GRAPHICS_TAB_MOTION, m.grTabMotion(), () -> wrapTab(state,
                        Flex.block(
                                () -> new CompositionShowcase(state, session, blockUiThread),
                                () -> new DeclarativeMotionShowcase(state).view(),
                                motionCard(state),
                                particleLabCard(state, imageStore))
                                .gap(14f)
                                .crossAxisAlignment(CrossAxisAlignment.STRETCH))),
                TabItem.of(GalleryState.GRAPHICS_TAB_STUDIO, m.grTabStudio(),
                        () -> wrapTab(state, GraphicsStudioTabs.studioTab(state, pdfOptions))),
                TabItem.of(GalleryState.GRAPHICS_TAB_GLASS, m.grTabGlass(), () -> wrapTab(state,
                        Flex.block(opticalGlassCard(state), wideGamutHDRCard(state, imageStore))
                                .gap(14f)
                                .crossAxisAlignment(CrossAxisAlignment.STRETCH))),
                TabItem.of(GalleryState.GRAPHICS_TAB_CODECS, m.grTabCodecs(),
                        () -> wrapTab(state, GraphicsStudioTabs.codecsTab(state, codecCard.get())))),
                state.graphicsTab, state.graphicsTab::set)
                .barTestTag("gallery.graphics.tabs");

        return Box.of(Flex.block(
                GalleryComponents.pageHeader(state.theme, m.grTitle(), null, null),
                Flex.grow(1f, tabs))
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH))
                .padding(22f, 16f);
    }

    /// Wraps one graphics tab body in a centered ContentStage inside a scrolling viewport.
    private static WidgetSpec wrapTab(GalleryState state, WidgetSpec body) {
        var stage = ReadableStage.of(1160f, body).compact(false);
        var scroll = state.vertical() ? ScrollView.horizontal(stage) : ScrollView.vertical(stage);
        return scroll.testTag("gallery.workspaceScroll");
    }

    /// Interactive showcase for Display P3 wide gamut, HDR luminance ramps, UltraHDR gain map, and output policy.
    private static WidgetSpec wideGamutHDRCard(GalleryState state, DemoImageStore imageStore) {
        var m = state.messages();
        var displaySpace = Signal.of(DisplayColorSpace.SRGB);
        var displayHeadroom = Signal.ofFloat(1.0f);

        var readout = Flex.inline(
                GalleryComponents.badge(() -> displaySpace.get().name(), GalleryComponents.Tone.INFORMATIVE),
                GalleryComponents.badge(() -> state.messages().grHdrHeadroom(displayHeadroom.get()),
                        GalleryComponents.Tone.POSITIVE),
                GalleryComponents.badge(() -> state.swapchainColorMode.get().name(), GalleryComponents.Tone.ACCENT))
                .gap(6f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        WidgetSpec telemetryHost = () -> new DisplayColorObserver(displaySpace, displayHeadroom, readout.materialize());

        var policyChips = Flex.inline(
                GalleryComponents.fieldLabel(state.theme, m.grHdrPolicy()),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> state.colorPolicy.get() == ColorManagementPolicy.MANAGED),
                        m.grHdrPolicyManaged(), () -> state.colorPolicy.set(ColorManagementPolicy.MANAGED)),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> state.colorPolicy.get() == ColorManagementPolicy.EXACT_BYPASS),
                        m.grHdrPolicyBypass(), () -> state.colorPolicy.set(ColorManagementPolicy.EXACT_BYPASS)))
                .gap(6f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var toneChips = Flex.inline(
                GalleryComponents.fieldLabel(state.theme, m.grHdrTone()),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> state.toneMapping.get() == ToneMappingMode.BT2408),
                        "BT.2408", () -> state.toneMapping.set(ToneMappingMode.BT2408)),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> state.toneMapping.get() == ToneMappingMode.ACES_FILMIC),
                        "ACES", () -> state.toneMapping.set(ToneMappingMode.ACES_FILMIC)),
                new GalleryComponents.FilterChip(
                        Signal.computed(() -> state.toneMapping.get() == ToneMappingMode.CLIP),
                        "CLIP", () -> state.toneMapping.set(ToneMappingMode.CLIP)))
                .gap(6f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var controls = Flex.inline(policyChips, toneChips).gap(16f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        var gamutPairs = Flex.inline(
                gamutSwatchPair(state, m.grHdrSrgb(), m.grHdrP3(),
                        Color.srgb(1f, 0f, 0f), Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f)),
                gamutSwatchPair(state, m.grHdrSrgb(), m.grHdrP3(),
                        Color.srgb(0f, 1f, 0f), Color.of(ColorSpace.DISPLAY_P3, 0f, 1f, 0f, 1f)),
                gamutSwatchPair(state, m.grHdrSrgb(), m.grHdrP3(),
                        Color.srgb(0f, 1f, 1f), Color.of(ColorSpace.DISPLAY_P3, 0f, 1f, 1f, 1f)),
                gamutSwatchPair(state, m.grHdrSrgb(), m.grHdrP3(),
                        Color.srgb(1f, 0f, 1f), Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 1f, 1f)))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        var gamutSection = Flex.block(GalleryComponents.fieldLabel(state.theme, m.grHdrGamutLabel()), gamutPairs)
                .gap(6f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        var rampStops = Flex.inline(
                hdrRampSwatch(state, 1.0f), hdrRampSwatch(state, 1.5f), hdrRampSwatch(state, 2.0f),
                hdrRampSwatch(state, 3.0f), hdrRampSwatch(state, 4.0f))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        var rampSection = Flex.block(GalleryComponents.fieldLabel(state.theme, m.grHdrRampLabel()), rampStops)
                .gap(6f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        var gainMapPreview = Box.of(
                Image.of(imageStore.gainMapAsset(),
                        new Size(DemoImageStore.ARTWORK_WIDTH, DemoImageStore.ARTWORK_HEIGHT))
                        .fit(ImageFit.CONTAIN))
                .height(112f).clipContent(true).cornerRadius(8f);
        var gainMapSection = Flex.block(
                GalleryComponents.fieldLabel(state.theme, m.grHdrGainmapLabel()),
                GalleryComponents.subtlePanel(state.theme, gainMapPreview))
                .gap(6f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        var bodyRow = AdaptivePair.of(740f,
                Flex.block(gamutSection, rampSection).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH),
                gainMapSection).gap(16f).weights(2f, 1f);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.grHdrTitle(), null, telemetryHost),
                        controls,
                        EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB, bodyRow))
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Creates a side-by-side sRGB versus Display P3 swatch pair.
    private static WidgetSpec gamutSwatchPair(GalleryState state, String srgbLabel, String p3Label,
                                              Color srgbColor, Color p3Color) {
        var left = Box.create().height(34f).cornerRadius(6f).background(srgbColor);
        var right = Box.create().height(34f).cornerRadius(6f).background(p3Color);
        var pair = Flex.inline(
                Flex.grow(1f, Flex.block(left, GalleryComponents.text(state.theme, srgbLabel, 10f, 500, true))
                        .gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)),
                Flex.grow(1f, Flex.block(right, GalleryComponents.text(state.theme, p3Label, 10f, 600, false))
                        .gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)))
                .gap(4f);
        return Flex.grow(1f, pair);
    }

    /// Creates one extended-linear HDR luminance swatch (`1.0x`–`4.0x` diffuse white).
    private static WidgetSpec hdrRampSwatch(GalleryState state, float multiplier) {
        var hdrWhite = Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, multiplier, multiplier, multiplier, 1.0f);
        var swatch = Box.create().height(34f).cornerRadius(6f).borderWidth(BorderWidth.dp(1f))
                .background(hdrWhite)
                .borderColor(Signal.computed(() -> state.theme.get().palette().borderSubtle()));
        String label = multiplier == (int) multiplier ? ((int) multiplier) + ".0x" : multiplier + "x";
        return Flex.grow(1f, Flex.block(swatch, GalleryComponents.text(state.theme, label, 10.5f, 600, true))
                .gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH));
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

    /// Card featuring an interactive fluid triangle mesh and pointer-draggable optical glass lens.
    private static WidgetSpec opticalGlassCard(GalleryState state) {
        var m = state.messages();
        var mesh = new FluidMeshCanvas(state);

        var grabHandle = Box.create().size(32f, 3f).cornerRadius(999f).background(Color.argb8(0x48ffffff));

        var lensBody = Box.of(
                Stack.of(Box.of(grabHandle).paddingBlock(8f)).alignment(Alignment.BOTTOM_CENTER))
                .size(236f, 88f)
                .cornerRadius(44f)
                .shadow(Shadow.outer(0f, 16f, 36f, -4f, Color.argb8(0x88000000)))
                .opticalGlass(Signal.computed(() -> OpticalGlassSpec.liquid(
                        state.glassBlur.get(), state.glassRefraction.get(), state.glassDispersion.get(),
                        0.94f, Color.argb8(0x06e6f0ff))))
                .styleConfigurer(s -> s.cursor(CursorShape.GRAB));

        WidgetSpec glassStage = () -> new GlassStage(mesh,
                Text.of(m.grFluidBg()).maxLines(1).fontSize(42f).fontWeight(700)
                        .color(Color.argb8(0xebffffff)).materialize(),
                lensBody.materialize());
        var stage = Box.of(EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB, glassStage))
                .height(284f).clipContent(true).cornerRadius(14f);

        var animate = ToggleSwitch.controlled(m.grAnimate(), state.meshAnimated, enabled -> {
            state.meshAnimated.set(enabled);
            mesh.markDirty(DirtyDomain.PAINT);
            state.statusMessage.set(enabled ? m.grRunning() : m.grPaused());
        });

        var presets = Flex.inline(
                glassPreset(m.grLiquid(), () -> setGlass(state, 1.2f, 28.0f, 4.0f)),
                glassPreset(m.grFrost(), () -> setGlass(state, 14.0f, 12.0f, 1.0f)),
                glassPreset(m.grPrism(), () -> setGlass(state, 0.5f, 36.0f, 8.0f)),
                glassPreset(m.grClear(), () -> setGlass(state, 0.0f, 22.0f, 1.2f)))
                .gap(6f);

        var sliders = Flex.inline(
                Flex.grow(1f, sliderField(state, m.grBlur(), state.glassBlur, 0f, 32f, 0.5f,
                        v -> String.format(m.locale(), "%.1f px", v))),
                Flex.grow(1f, sliderField(state, m.grRefraction(), state.glassRefraction, 0f, 40f, 0.5f,
                        v -> String.format(m.locale(), "%.1f", v))),
                Flex.grow(1f, sliderField(state, m.grDispersion(), state.glassDispersion, 0f, 10f, 0.5f,
                        v -> String.format(m.locale(), "%.1f", v))))
                .gap(16f);

        var headerControls = Flex.inline(animate, presets).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.grMeshTitle(), null, headerControls),
                        stage,
                        sliders)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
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

    /// Card hosting OKLab vs sRGB comparison, blend-mode orbs, and spring motion presets.
    private static WidgetSpec motionCard(GalleryState state) {
        var m = state.messages();
        WidgetSpec caption = () -> {
            var widget = Text.of(Signal.computed(() -> switch (state.motionPreset.get()) {
                case 1 -> m.grMotSmoothDesc();
                case 2 -> m.grMotSnappyDesc();
                case 3 -> m.grMotFadeDesc();
                default -> m.grMotBouncyDesc();
            })).maxLines(1).materialize();
            widget.style(s -> s.fontSize(14f)
                    .transition(StyleKey.FONT_WEIGHT, new TweenTransition(180_000_000L, Easing.LINEAR))
                    .bind(StyleKey.FONT_WEIGHT, () -> state.motionPreset.get() == 2 ? 750f : 550f)
                    .bind(StyleKey.FOREGROUND, () -> {
                        var p = state.theme.get().palette();
                        return state.motionPreset.get() == 3 ? p.textPrimary() : p.onAccent();
                    }));
            return widget;
        };

        var stage = Box.of(Stack.of(caption).alignment(Alignment.CENTER))
                .height(92f)
                .styleConfigurer(s -> s
                        .transition(StyleKey.BACKGROUND, new SpringTransition(SpringSpec.BOUNCY))
                        .transition(StyleKey.CORNER_RADII, new SpringTransition(SpringSpec.BOUNCY))
                        .transition(StyleKey.OPACITY, new TweenTransition(220_000_000L, Easing.LINEAR))
                        .bind(StyleKey.BACKGROUND, () -> {
                            var p = state.theme.get().palette();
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

        var buttons = Flex.inline(
                ActionButton.of(m.grMotBouncy(), () -> state.motionPreset.set(0))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.grMotSmooth(), () -> state.motionPreset.set(1))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.grMotSnappy(), () -> state.motionPreset.set(2))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.grMotFade(), () -> state.motionPreset.set(3))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY))
                .gap(8f);

        return GalleryComponents.surfaceCard(
                Flex.block(GalleryComponents.sectionHeader(state.theme, m.grMotionTitle(), null, null), stage, buttons)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Idle-by-default interactive SoA particle lab backed by the procedural 2x2 sprite atlas.
    private static WidgetSpec particleLabCard(GalleryState state, DemoImageStore imageStore) {
        var controller = new ParticleSystemController(2048);
        var atlas = ParticleAtlas.ProceduralSprites.defaultAtlasSpec(imageStore.particleAtlasAsset());
        var snowEmitter = ParticlePresets.snowEmitter(18f);
        var sparksMode = Signal.ofBoolean(false);
        var snowEnabled = Signal.ofBoolean(false);
        var layerRef = new java.util.concurrent.atomic.AtomicReference<@Nullable ParticleLayerWidget>();

        var hintText = GalleryComponents.boundText(state.theme,
                () -> controller.activeCountSignal().get() == 0 && !snowEnabled.get()
                        ? "Click anywhere on the canvas to burst particles"
                        : "",
                12.5f, 500, true);
        var stageFill = Box.of(Stack.of(hintText).alignment(Alignment.CENTER))
                .height(280f)
                .background(new org.glavo.oruto.scene.RadialGradient(
                        new Point(320f, 100f), 420f,
                        List.of(new ColorStop(0f, Color.argb8(0xFF_18223D)),
                                new ColorStop(1f, Color.argb8(0xFF_0B1020))),
                        GradientSpread.CLAMP, GradientInterpolation.OKLAB))
                .cornerRadius(14f)
                .borderWidth(BorderWidth.dp(1f))
                .borderColor(Signal.computed(() -> state.theme.get().palette().borderSubtle()))
                .clipContent(true)
                .testTag("gallery.particles.canvas")
                .onPointer(EventPhase.AT_TARGET, ctx -> {
                    if (ctx.event().action() != PointerAction.DOWN) return;
                    @Nullable var layer = layerRef.get();
                    if (sparksMode.peek()) {
                        if (layer != null) layer.blendMode(BlendMode.PLUS);
                        ParticlePresets.sparksBurst(controller, ctx.localX(), ctx.localY(), 56);
                    } else {
                        if (layer != null) layer.blendMode(BlendMode.SRC_OVER);
                        ParticlePresets.confettiBurst(controller, ctx.localX(), ctx.localY(), 64);
                    }
                });

        WidgetSpec layeredCanvas = () -> {
            var widget = ParticleLayer.wrap(controller, stageFill)
                    .atlas(atlas)
                    .blendMode(sparksMode.peek() ? BlendMode.PLUS : BlendMode.SRC_OVER)
                    .clipToBounds(true)
                    .materialize();
            if (widget instanceof ParticleLayerWidget plw) {
                layerRef.set(plw);
            }
            return widget;
        };

        var countBadge = GalleryComponents.badge(
                () -> controller.activeCountSignal().get() + " active",
                GalleryComponents.Tone.INFORMATIVE);
        var header = Flex.inline(
                Flex.grow(1f, GalleryComponents.sectionHeader(state.theme,
                        "Particle System", "SoA engine, single-batch TriangleMesh, zero idle cost", null)),
                countBadge)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var confettiButton = ActionButton.of("Confetti", () -> {
            sparksMode.set(false);
            @Nullable var layer = layerRef.get();
            if (layer != null) layer.blendMode(BlendMode.SRC_OVER);
            ParticlePresets.confettiBurst(controller, 320f, 175f, 72);
        }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY);

        var sparksButton = ActionButton.of("Sparks (Additive)", () -> {
            sparksMode.set(true);
            @Nullable var layer = layerRef.get();
            if (layer != null) layer.blendMode(BlendMode.PLUS);
            ParticlePresets.sparksBurst(controller, 320f, 145f, 64);
        }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY);

        var snowToggle = ToggleSwitch.controlled("Snow", snowEnabled, enabled -> {
            snowEnabled.set(enabled);
            if (enabled) {
                @Nullable var layer = layerRef.get();
                if (layer != null && !sparksMode.peek()) {
                    layer.blendMode(BlendMode.SRC_OVER);
                }
                controller.addEmitter(snowEmitter);
            } else {
                controller.removeEmitter(snowEmitter);
            }
        });

        var clearButton = ActionButton.of("Clear", () -> {
            snowEnabled.set(false);
            controller.removeEmitter(snowEmitter);
            controller.clear();
        }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY);

        var toolbar = Flex.inline(confettiButton, sparksButton, snowToggle, clearButton)
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(header, layeredCanvas, toolbar)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Shows QOI while an asynchronous PNG sample is pending.
    private static WidgetSpec imageCodecCard(GalleryState state, DemoImageStore imageStore,
                                             ReadableSignal<DemoImageStore.@Nullable CodecAsset> png,
                                             @Nullable ImageActions actions) {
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
                    var image = Image.of(asset.id(), new Size(asset.width(), asset.height()))
                            .fit(state.imageFit.peek())
                            .sampling(state.imageSampling.peek());
                    return Box.of(image).height(118f).clipContent(true);
                });

        var frame = GalleryComponents.subtlePanel(state.theme, preview);

        java.util.function.Consumer<ImageFormat> showSample = format -> {
            state.imageFormat.set(format);
            if (actions != null) actions.reset();
        };
        var samples = Flex.inline(
                new GalleryComponents.FilterChip(Signal.computed(() -> selected.get().id().equals(DemoImageStore.PNG_ARTWORK_ID)),
                        "PNG", () -> showSample.accept(ImageFormat.PNG)),
                new GalleryComponents.FilterChip(Signal.computed(() -> selected.get().id().equals(DemoImageStore.QOI_ARTWORK_ID)),
                        "QOI", () -> showSample.accept(ImageFormat.QOI)))
                .gap(6f);

        WidgetSpec formats = actions == null ? samples : Flex.inline(
                samples,
                ActionButton.of(m.edOpen(), actions::open).size(ControlSize.S).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.pdfExportDlg(), () -> actions.export(selected.peek()))
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY))
                .gap(8f);

        var fitSelect = ComboBox.controlled(List.of(ImageFit.values()), ImageFit::name, state.imageFit, state.imageFit::set);
        var nearest = ToggleSwitch.controlled(m.grImgNearest(),
                Signal.computedBoolean(() -> state.imageSampling.get() == ImageSampling.NEAREST),
                on -> state.imageSampling.set(on ? ImageSampling.NEAREST : ImageSampling.LINEAR));

        var controls = Flex.inline(fitSelect, nearest).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.grImageTitle(), null, metaBadge),
                        EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB, frame),
                        formats, controls)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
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
                rgba[p] = toMeshRGBA(cosmosColor(u, v, phase));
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
    private static int toMeshRGBA(int argb) {
        return (argb & 0xff00ff00) | ((argb & 0xff) << 16) | ((argb >>> 16) & 0xff);
    }

    /// Evaluates an obsidian space void with only a whisper of midnight indigo behind the nucleus.
    private static int cosmosColor(float u, float v, double phase) {
        float drift = (float) Math.sin(phase * 0.4) * 0.02f;
        float dist = (float) Math.hypot((u - (0.50f + drift)) * 1.15f, (v - 0.52f) * 1.55f);
        float inner = Math.max(0f, 1f - dist / 0.72f);
        inner = inner * inner * (3f - 2f * inner);
        return lerpARGB(0xff020308, 0xff050916, inner);
    }

    /// Linearly blends two opaque packed ARGB colors channel by channel.
    private static int lerpARGB(int a, int b, float t) {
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

}
