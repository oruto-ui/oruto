package org.glavo.oruto.example.benchmark.scenes;

import java.time.Duration;
import java.util.ArrayList;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextMarqueeConfig;
import org.glavo.oruto.core.widgets.TextMarqueeMode;
import org.glavo.oruto.core.widgets.TextMarqueeTrigger;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.jetbrains.annotations.NotNullByDefault;

/// Exercises 64 compositor-only MotionTransformTrack badges plus 16 circular marquee labels
/// with strictly zero steady-state UI commits.
@NotNullByDefault
public final class CompositorZeroCommitScene implements BenchmarkScene {
    private static final int BADGE_COUNT = 64;
    private static final int MARQUEE_COUNT = 16;

    /// Creates a compositor zero-commit benchmark scene.
    public CompositorZeroCommitScene() {}

    @Override public String id() { return "compositor_zero_commit"; }
    @Override public String title() { return "Compositor Zero-Commit Motion"; }
    @Override public String category() { return "Compositor"; }
    @Override public float weight() { return 1.5f; }
    @Override public String description() { return "64 MotionTransformTrack badges and 16 circular marquees with 0 steady commits"; }
    @Override public boolean expectZeroSteadyCommits() { return true; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        long start = 0L;
        float[] xs = new float[BADGE_COUNT];
        float[] ys = new float[BADGE_COUNT];
        Widget[] badges = new Widget[BADGE_COUNT];
        float stride = Math.max(640f, cx.width()) / 8f;
        for (int i = 0; i < BADGE_COUNT; i++) {
            xs[i] = (i % 8) * stride + 24f;
            ys[i] = (i / 8) * 52f + 16f;
            float amplitudeX = (i % 2 == 0 ? 18f : -18f);
            long dur = Duration.ofMillis(1200 + (i % 7) * 180L).toNanos();
            var color = Color.argb8(i % 3 == 0 ? 0xFF2563EB : (i % 3 == 1 ? 0xFF0D9488 : 0xFF7C3AED));
            var badge = BoxWidget.create().size(76f, 34f)
                    .style(s -> s.set(StyleKey.CORNER_RADII, CornerRadii.all(10f)).background(color));
            long slot = CompositionSlot.allocate().id();
            var tx = new ScalarMotion.Tween(-amplitudeX, amplitudeX, start, dur,
                    new CompositionCurve.Linear(), CompositionRepeat.PING_PONG, 0f);
            var rot = new ScalarMotion.Tween(-0.08f, 0.08f, start, dur,
                    new CompositionCurve.Linear(), CompositionRepeat.PING_PONG, 0f);
            badge.animateTransform(MotionTransformTrack.identity(slot, 38f, 17f)
                    .withTranslateX(tx)
                    .withRotation(rot));
            badges[i] = badge;
        }
        var marquees = new ArrayList<WidgetSpec>(MARQUEE_COUNT);
        var marqueeConfig = TextMarqueeConfig.of(
                TextMarqueeMode.CIRCULAR,
                TextMarqueeTrigger.ALWAYS,
                64f,
                Duration.ZERO,
                36f);
        for (int i = 0; i < MARQUEE_COUNT; i++) {
            var label = Text.of("Compositor track #" + (i + 1)
                            + " — continuous seamless circular marquee running with zero UI commit overhead")
                    .fontSize(13f)
                    .color(Color.argb8(0xFFE2E8F0))
                    .maxLines(1)
                    .marquee(marqueeConfig);
            marquees.add(Box.of(label).width(280f).padding(8f, 4f).background(Color.argb8(0xFF1E293B)));
        }
        var marqueePanel = Flex.column(marquees.toArray(WidgetSpec[]::new)).gap(4f);
        return Box.of(
                Stack.of(
                        new BadgeFieldSpec(WidgetModifiers.EMPTY, badges, xs, ys),
                        Box.of(marqueePanel).padding(16f, 440f)
                )
        ).background(Color.argb8(0xFF0B1120));
    }

    @Override
    public void step(int frameIndex, long simTimeNanos) {
        // Compositor-only: intentionally zero widget/signal mutations during steady state.
    }

    /// Spec wrapping a fixed-coordinate container holding the 64 compositor-animated badges.
    @NotNullByDefault
    private static final class BadgeFieldSpec extends AbstractWidgetSpec<BadgeFieldSpec> {
        private final Widget[] badges;
        private final float[] xs;
        private final float[] ys;

        BadgeFieldSpec(WidgetModifiers modifiers, Widget[] badges, float[] xs, float[] ys) {
            super(modifiers);
            this.badges = badges;
            this.xs = xs;
            this.ys = ys;
        }

        @Override
        protected BadgeFieldSpec withModifiers(WidgetModifiers next) {
            return new BadgeFieldSpec(next, badges, xs, ys);
        }

        @Override
        protected Widget createWidget() {
            return new ContainerWidget() {
                { children(badges); }

                @Override
                public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                    float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 1280f;
                    float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 720f;
                    var tight = BoxConstraints.tightFor(76f, 34f);
                    for (int i = 0; i < badges.length; i++) {
                        cx.layout(badges[i], tight);
                        cx.place(badges[i], xs[i], ys[i]);
                    }
                    return LayoutMetrics.of(w, h);
                }
            };
        }
    }
}
