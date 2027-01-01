package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Image;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.gallery.GraphicsPage.sliderField;

/// Optical glass effects and display color controls.
@NotNullByDefault
final class GraphicsGlassTab {
    /// Static helpers only.
    private GraphicsGlassTab() {}

    /// Composes the optical glass and display color demonstrations.
    static WidgetSpec build(GalleryState state, DemoImageStore imageStore) {
        return Flex.block(opticalGlassCard(state), wideGamutHDRCard(state, imageStore))
                .gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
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
}
