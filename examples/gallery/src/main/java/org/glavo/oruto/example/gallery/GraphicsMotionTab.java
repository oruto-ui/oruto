package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.particles.ParticleAtlas;
import org.glavo.oruto.particles.ParticleLayer;
import org.glavo.oruto.particles.ParticleLayerWidget;
import org.glavo.oruto.particles.ParticlePresets;
import org.glavo.oruto.particles.ParticleSystemController;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Motion, composition and particle previews.
@NotNullByDefault
final class GraphicsMotionTab {
    /// Static helpers only.
    private GraphicsMotionTab() {}

    /// Composes the animation and particle demonstrations.
    static WidgetSpec build(GalleryState state, WindowHostSession session, Runnable blockUiThread,
                            DemoImageStore imageStore) {
        return Flex.block(
                () -> new CompositionShowcase(state, session, blockUiThread),
                () -> new DeclarativeMotionShowcase(state).view(),
                motionCard(state),
                particleLabCard(state, imageStore))
                .gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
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
}
