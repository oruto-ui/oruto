package org.glavo.oruto.example.benchmark.scenes;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.theme.fluent2.component.Fluent2Surface;
import org.glavo.oruto.theme.fluent2.component.Fluent2SurfaceKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Six orbiting frosted optical-glass lenses composited over a colorful high-contrast card backdrop.
@NotNullByDefault
public final class OpticalGlassLayersScene implements BenchmarkScene {
    private static final int LENS_COUNT = 6;

    private int currentFrame;
    private float viewW = 1280f;
    private float viewH = 720f;
    private @Nullable GlassOverlayWidget overlayWidget;

    @Override public String id() { return "optical_glass_layers"; }
    @Override public String title() { return "Optical Glass Lenses (6)"; }
    @Override public String category() { return "Glass"; }
    @Override public float weight() { return 1.0f; }
    @Override public String description() { return "6 orbiting OpticalGlass / Fluent2 Acrylic lenses over a gradient card backdrop"; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        viewW = Math.max(320f, cx.width());
        viewH = Math.max(240f, cx.height());
        currentFrame = 0;
        var backdrop = new BackdropSpec(WidgetModifiers.EMPTY);
        var overlay = new GlassOverlayWidget();
        overlayWidget = overlay;
        var fluentBadge = Box.of(
                Fluent2Surface.of(
                        Fluent2SurfaceKind.ACRYLIC_DEFAULT,
                        Box.of(Text.of("Fluent 2 Acrylic").fontSize(13f).color(Color.WHITE)).padding(14f, 8f)
                ).cornerRadius(12f)
        ).padding(20f, 20f);
        return Stack.of(
                backdrop,
                new GlassOverlaySpec(WidgetModifiers.EMPTY, overlay),
                fluentBadge
        );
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

    @NotNullByDefault
    private static final class BackdropSpec extends AbstractWidgetSpec<BackdropSpec> {
        BackdropSpec(WidgetModifiers modifiers) { super(modifiers); }
        @Override protected BackdropSpec withModifiers(WidgetModifiers next) { return new BackdropSpec(next); }
        @Override protected Widget createWidget() { return new BackdropWidget(); }
    }

    @NotNullByDefault
    private static final class BackdropWidget extends Widget implements OverlayPainter {
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 1280f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 720f;
            return LayoutMetrics.of(w, h);
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect localBounds) {
            var bg = new LinearGradient(
                    new Point(0f, 0f),
                    new Point(localBounds.width(), localBounds.height()),
                    List.of(
                            new ColorStop(0f, Color.argb8(0xFF0F172A)),
                            new ColorStop(0.5f, Color.argb8(0xFF1E3A8A)),
                            new ColorStop(1f, Color.argb8(0xFF701A75))),
                    GradientSpread.CLAMP,
                    GradientInterpolation.SRGB);
            canvas.fillRect(localBounds, bg);

            int[] colors = {0xFF38BDF8, 0xFFF43F5E, 0xFFFBBF24, 0xFF34D399, 0xFFA78BFA, 0xFFFB923C};
            int cols = 6;
            int rows = 4;
            float cellW = localBounds.width() / cols;
            float cellH = localBounds.height() / rows;
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    var tile = RoundedRect.of(c * cellW + 10f, r * cellH + 10f,
                            Math.max(8f, cellW - 20f), Math.max(8f, cellH - 20f), 16f);
                    canvas.fillRoundedRect(tile, Brush.solid(Color.argb8(colors[(r * cols + c) % colors.length])));
                }
            }
        }
    }

    @NotNullByDefault
    private static final class GlassOverlaySpec extends AbstractWidgetSpec<GlassOverlaySpec> {
        private final GlassOverlayWidget node;
        GlassOverlaySpec(WidgetModifiers modifiers, GlassOverlayWidget node) {
            super(modifiers);
            this.node = node;
        }
        @Override protected GlassOverlaySpec withModifiers(WidgetModifiers next) { return new GlassOverlaySpec(next, node); }
        @Override protected Widget createWidget() { return node; }
    }

    @NotNullByDefault
    private final class GlassOverlayWidget extends Widget implements OverlayPainter {
        private final OpticalGlassSpec[] specs = new OpticalGlassSpec[LENS_COUNT];

        GlassOverlayWidget() {
            int[] tints = {0x28FFFFFF, 0x2638BDF8, 0x26F472B6, 0x2634D399, 0x26FDE047, 0x26C084FC};
            for (int i = 0; i < LENS_COUNT; i++) {
                specs[i] = OpticalGlassSpec.liquid(12f + (i % 3) * 4f, 6f, 1.5f, 0.35f, Color.argb8(tints[i]));
            }
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : viewW;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : viewH;
            return LayoutMetrics.of(w, h);
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect localBounds) {
            float t = currentFrame * 0.04f;
            float cx = localBounds.width() * 0.5f;
            float cy = localBounds.height() * 0.5f;
            float rx = Math.max(80f, localBounds.width() * 0.32f);
            float ry = Math.max(60f, localBounds.height() * 0.28f);
            for (int i = 0; i < LENS_COUNT; i++) {
                double angle = t + i * (Math.PI * 2.0 / LENS_COUNT);
                float lw = 190f;
                float lh = 120f;
                float lx = cx + (float) Math.cos(angle) * rx - lw * 0.5f;
                float ly = cy + (float) Math.sin(angle * 1.15) * ry - lh * 0.5f;
                var lens = RoundedRect.of(lx, ly, lw, lh, 28f);
                canvas.drawOpticalGlass(lens, specs[i]);
                canvas.strokeRoundedRect(lens, 1.5f, Brush.solid(Color.argb8(0x88FFFFFF)));
            }
        }
    }
}
