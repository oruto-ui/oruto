package org.glavo.oruto.example.benchmark.scenes;

import java.util.Random;
import org.glavo.oruto.base.color.Color;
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
import org.glavo.oruto.scene.Shadow;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Renders 240 animated opaque rounded SDF cards with crisp borders and elevation shadows.
@NotNullByDefault
public final class SDFCardsOpaqueScene implements BenchmarkScene {
    /// Total number of animated opaque cards.
    private static final int CARD_COUNT = 240;

    /// Base positions, dimensions, velocities, radii, and palette colors.
    private final float[] baseX = new float[CARD_COUNT];
    private final float[] baseY = new float[CARD_COUNT];
    private final float[] widths = new float[CARD_COUNT];
    private final float[] heights = new float[CARD_COUNT];
    private final float[] radii = new float[CARD_COUNT];
    private final float[] phase = new float[CARD_COUNT];
    private final Color[] fills = new Color[CARD_COUNT];
    private final Color[] borders = new Color[CARD_COUNT];
    private final Shadow cardShadow = Shadow.outer(0f, 3f, 8f, Color.argb8(0x380F172A));
    private int currentFrame;
    private @Nullable CardWallWidget widget;

    @Override public String id() { return "sdf_cards_opaque"; }
    @Override public String title() { return "Opaque SDF Cards (240)"; }
    @Override public String category() { return "2D"; }
    @Override public float weight() { return 1.5f; }
    @Override public String description() { return "240 animated opaque rounded SDF cards with borders and shadows"; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        var rng = new Random(cx.seed());
        float w = Math.max(120f, cx.width());
        float h = Math.max(120f, cx.height());
        int[] palette = {
                0xFF1E293B, 0xFF0F172A, 0xFF1D4ED8, 0xFF0F766E,
                0xFF334155, 0xFF3730A3, 0xFF0369A1, 0xFF475569
        };
        for (int i = 0; i < CARD_COUNT; i++) {
            widths[i] = 90f + rng.nextFloat() * 110f;
            heights[i] = 56f + rng.nextFloat() * 72f;
            baseX[i] = rng.nextFloat() * Math.max(1f, w - widths[i]);
            baseY[i] = rng.nextFloat() * Math.max(1f, h - heights[i]);
            radii[i] = 8f + rng.nextFloat() * 14f;
            phase[i] = rng.nextFloat() * (float) (Math.PI * 2.0);
            fills[i] = Color.argb8(palette[i % palette.length]);
            borders[i] = Color.argb8(0xFF94A3B8);
        }
        currentFrame = 0;
        var created = new CardWallWidget();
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

    @Override
    public void reset() {
        widget = null;
    }

    /// Minimal spec wrapper returning the scene-owned widget instance.
    @NotNullByDefault
    private static final class Spec extends AbstractWidgetSpec<Spec> {
        private final CardWallWidget node;

        Spec(WidgetModifiers modifiers, CardWallWidget node) {
            super(modifiers);
            this.node = node;
        }

        @Override protected Spec withModifiers(WidgetModifiers next) { return new Spec(next, node); }
        @Override protected Widget createWidget() { return node; }
    }

    /// Leaf widget painting all 240 opaque cards without per-frame widget allocation.
    @NotNullByDefault
    private final class CardWallWidget extends Widget implements OverlayPainter {
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 1280f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 720f;
            return LayoutMetrics.of(w, h);
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect localBounds) {
            canvas.fillRect(localBounds, Brush.solid(Color.argb8(0xFF0B1120)));
            float t = currentFrame * 0.045f;
            float maxW = Math.max(1f, localBounds.width());
            float maxH = Math.max(1f, localBounds.height());
            for (int i = 0; i < CARD_COUNT; i++) {
                float cw = widths[i];
                float ch = heights[i];
                float dx = (float) Math.sin(t + phase[i]) * 26f;
                float dy = (float) Math.cos(t * 0.8f + phase[i]) * 18f;
                float x = Math.clamp(baseX[i] + dx, 0f, Math.max(0f, maxW - cw));
                float y = Math.clamp(baseY[i] + dy, 0f, Math.max(0f, maxH - ch));
                var rrect = RoundedRect.of(x, y, cw, ch, radii[i]);
                canvas.drawShadow(rrect, cardShadow);
                canvas.fillRoundedRect(rrect, Brush.solid(fills[i]));
                canvas.strokeRoundedRect(rrect, 1.5f, Brush.solid(borders[i]));
            }
        }
    }
}
