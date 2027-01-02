package org.glavo.oruto.example.benchmark.scenes;

import java.util.List;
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
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Full-screen scrolling colorful card wall beneath large-radius frosted OpticalGlass panels
/// for repeatable A/B comparison of scalar vs downsampled blur vs Vector API SIMD (`-Doruto.cpu.simd=false`).
@NotNullByDefault
public final class HeavyOpticalGlassScrollScene implements BenchmarkScene {
    /// Active scroll/glass overlay widget instance.
    private @Nullable HeavyGlassWidget overlayWidget;
    /// Current deterministic frame counter.
    private int currentFrame;
    /// Cached logical viewport width.
    private float viewW = 1280f;
    /// Cached logical viewport height.
    private float viewH = 720f;

    @Override public String id() { return "heavy_optical_glass_scroll"; }
    @Override public String title() { return "Heavy Optical Glass Scroll"; }
    @Override public String category() { return "Glass"; }
    @Override public float weight() { return 1.0f; }
    @Override public String description() {
        return "Full-screen scrolling backdrop under large-radius (24/48px) frosted OpticalGlass panels for blur & SIMD A/B benchmarking";
    }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        viewW = Math.max(320f, cx.width());
        viewH = Math.max(240f, cx.height());
        currentFrame = 0;
        var widget = new HeavyGlassWidget();
        overlayWidget = widget;
        return Stack.of(new HeavyGlassSpec(WidgetModifiers.EMPTY, widget));
    }

    @Override
    public void step(int frameIndex, long simTimeNanos) {
        currentFrame = frameIndex;
        @Nullable var target = overlayWidget;
        if (target != null && target.isMounted()) {
            target.markDirty(DirtyDomain.PAINT);
        }
    }

    @Override
    public void reset() {
        overlayWidget = null;
    }

    /// Spec wrapper forwarding the stateful glass overlay widget.
    @NotNullByDefault
    private static final class HeavyGlassSpec extends AbstractWidgetSpec<HeavyGlassSpec> {
        /// Stateful widget instance bound to this spec.
        private final HeavyGlassWidget node;

        /// Creates a spec wrapping {@code node}.
        HeavyGlassSpec(WidgetModifiers modifiers, HeavyGlassWidget node) {
            super(modifiers);
            this.node = node;
        }

        @Override protected HeavyGlassSpec withModifiers(WidgetModifiers next) { return new HeavyGlassSpec(next, node); }
        @Override protected Widget createWidget() { return node; }
    }

    /// Paints a full-screen scrolling card grid beneath three large frosted panels.
    @NotNullByDefault
    private final class HeavyGlassWidget extends Widget implements OverlayPainter {
        /// Frosted panel spec with 24px blur radius.
        private final OpticalGlassSpec blur24 = OpticalGlassSpec.frosted(24f, Color.argb8(0x28FFFFFF));
        /// Frosted panel spec with 48px blur radius.
        private final OpticalGlassSpec blur48 = OpticalGlassSpec.frosted(48f, Color.argb8(0x2438BDF8));

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : viewW;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : viewH;
            return LayoutMetrics.of(w, h);
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect localBounds) {
            float w = localBounds.width();
            float h = localBounds.height();
            float scrollY = (currentFrame * 14f) % 120f;
            var bg = new LinearGradient(
                    new Point(0f, 0f),
                    new Point(w, h),
                    List.of(
                            new ColorStop(0f, Color.argb8(0xFF0F172A)),
                            new ColorStop(0.5f, Color.argb8(0xFF1D4ED8)),
                            new ColorStop(1f, Color.argb8(0xFF831843))),
                    GradientSpread.CLAMP,
                    GradientInterpolation.SRGB);
            canvas.fillRect(localBounds, bg);

            int[] palette = {0xFF38BDF8, 0xFFF43F5E, 0xFFFBBF24, 0xFF34D399, 0xFFA78BFA, 0xFFFB923C};
            int cols = 8;
            float cellW = w / cols;
            float cellH = 110f;
            for (int r = -1; r < (int) Math.ceil(h / cellH) + 1; r++) {
                for (int c = 0; c < cols; c++) {
                    var card = RoundedRect.of(c * cellW + 8f, r * cellH + scrollY + 8f,
                            Math.max(8f, cellW - 16f), cellH - 16f, 14f);
                    canvas.fillRoundedRect(card, Brush.solid(Color.argb8(palette[(Math.abs(r) * cols + c) % palette.length])));
                }
            }

            float panelW = w * 0.28f;
            float panelH = h * 0.72f;
            float y = h * 0.14f;
            var p0 = RoundedRect.of(w * 0.04f, y, panelW, panelH, 24f);
            var p1 = RoundedRect.of(w * 0.36f, y, panelW, panelH, 24f);
            var p2 = RoundedRect.of(w * 0.68f, y, panelW, panelH, 24f);
            canvas.drawOpticalGlass(p0, blur24);
            canvas.drawOpticalGlass(p1, blur48);
            canvas.drawOpticalGlass(p2, blur24);
        }
    }
}
