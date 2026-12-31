package org.glavo.oruto.example.benchmark.scenes;

import java.util.List;
import java.util.Random;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.Shadow;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Renders 160 overlapping translucent rounded cards with linear gradients and soft shadows.
@NotNullByDefault
public final class SDFCardsTranslucentScene implements BenchmarkScene {
    /// Total overlapping translucent cards.
    private static final int CARD_COUNT = 160;

    private final float[] baseX = new float[CARD_COUNT];
    private final float[] baseY = new float[CARD_COUNT];
    private final float[] widths = new float[CARD_COUNT];
    private final float[] heights = new float[CARD_COUNT];
    private final float[] radii = new float[CARD_COUNT];
    private final float[] phase = new float[CARD_COUNT];
    private final Color[] startColors = new Color[CARD_COUNT];
    private final Color[] endColors = new Color[CARD_COUNT];
    private final Shadow softShadow = Shadow.outer(0f, 8f, 20f, Color.argb8(0x40020617));
    private int currentFrame;
    private @Nullable TranslucentWallWidget widget;

    @Override public String id() { return "sdf_cards_translucent"; }
    @Override public String title() { return "Translucent Gradient Cards (160)"; }
    @Override public String category() { return "2D"; }
    @Override public float weight() { return 1.5f; }
    @Override public String description() { return "160 overlapping translucent rounded cards with linear gradients and soft shadows"; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        var rng = new Random(cx.seed() ^ 0xA11CEL);
        float w = Math.max(160f, cx.width());
        float h = Math.max(160f, cx.height());
        int[] starts = {0x9938BDF8, 0x99A855F7, 0x99F43F5E, 0x9934D399, 0x99FBBF24};
        int[] ends = {0x661D4ED8, 0x666D28D9, 0x66BE123C, 0x66047857, 0x66B45309};
        for (int i = 0; i < CARD_COUNT; i++) {
            widths[i] = 150f + rng.nextFloat() * 170f;
            heights[i] = 96f + rng.nextFloat() * 120f;
            baseX[i] = rng.nextFloat() * Math.max(1f, w - widths[i]);
            baseY[i] = rng.nextFloat() * Math.max(1f, h - heights[i]);
            radii[i] = 14f + rng.nextFloat() * 18f;
            phase[i] = rng.nextFloat() * (float) (Math.PI * 2.0);
            startColors[i] = Color.argb8(starts[i % starts.length]);
            endColors[i] = Color.argb8(ends[(i * 3) % ends.length]);
        }
        currentFrame = 0;
        var created = new TranslucentWallWidget();
        widget = created;
        return new Spec(WidgetModifiers.EMPTY, created);
    }

    @Override
    public void step(int frameIndex, long simTimeNanos) {
        currentFrame = frameIndex;
        @Nullable var target = widget;
        if (target != null && target.isMounted()) {
            target.markDirty(DirtyDomain.PAINT);
        }
    }

    @Override public void reset() { widget = null; }

    @NotNullByDefault
    private static final class Spec extends AbstractWidgetSpec<Spec> {
        private final TranslucentWallWidget node;

        Spec(WidgetModifiers modifiers, TranslucentWallWidget node) {
            super(modifiers);
            this.node = node;
        }

        @Override protected Spec withModifiers(WidgetModifiers next) { return new Spec(next, node); }
        @Override protected Widget createWidget() { return node; }
    }

    @NotNullByDefault
    private final class TranslucentWallWidget extends Widget implements OverlayPainter {
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 1280f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 720f;
            return LayoutMetrics.of(w, h);
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect localBounds) {
            canvas.fillRect(localBounds, Brush.solid(Color.argb8(0xFF0F172A)));
            float t = currentFrame * 0.035f;
            float maxW = Math.max(1f, localBounds.width());
            float maxH = Math.max(1f, localBounds.height());
            for (int i = 0; i < CARD_COUNT; i++) {
                float cw = widths[i];
                float ch = heights[i];
                float x = Math.clamp(baseX[i] + (float) Math.sin(t + phase[i]) * 36f, 0f, Math.max(0f, maxW - cw));
                float y = Math.clamp(baseY[i] + (float) Math.cos(t * 0.9f + phase[i]) * 24f, 0f, Math.max(0f, maxH - ch));
                var rrect = RoundedRect.of(x, y, cw, ch, radii[i]);
                canvas.drawShadow(rrect, softShadow);
                var brush = new LinearGradient(
                        new Point(x, y),
                        new Point(x + cw, y + ch),
                        List.of(new ColorStop(0f, startColors[i]), new ColorStop(1f, endColors[i])),
                        GradientSpread.CLAMP,
                        GradientInterpolation.SRGB);
                canvas.fillRoundedRect(rrect, brush);
                canvas.strokeRoundedRect(rrect, 1f, Brush.solid(Color.argb8(0x55FFFFFF)));
            }
        }
    }
}
