package org.glavo.oruto.example.benchmark.scenes;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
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
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.svg.SVGDocument;
import org.glavo.oruto.widgets.svg.SVGView;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Complex procedural vector paths (cubic Beziers, dashed strokes, even-odd stars) plus
/// a parsed SVG emblem continuously rotating and scaling.
@NotNullByDefault
public final class SparseStripsSVGScene implements BenchmarkScene {
    private static final String EMBLEM_SVG = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 120 120">
              <defs>
                <linearGradient id="g" x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0%" stop-color="#38bdf8"/>
                  <stop offset="100%" stop-color="#8b5cf6"/>
                </linearGradient>
              </defs>
              <circle cx="60" cy="60" r="52" fill="#0f172a" stroke="url(#g)" stroke-width="6"/>
              <path d="M60 16 L72 46 L104 46 L78 66 L88 96 L60 77 L32 96 L42 66 L16 46 L48 46 Z"
                    fill="url(#g)" stroke="#e2e8f0" stroke-width="2" fill-rule="evenodd"/>
              <circle cx="60" cy="60" r="14" fill="#f8fafc"/>
            </svg>
            """;

    private int currentFrame;
    private @Nullable VectorFieldWidget widget;

    @Override public String id() { return "sparse_strips_svg"; }
    @Override public String title() { return "Sparse Strips & SVG Vector"; }
    @Override public String category() { return "Vector"; }
    @Override public float weight() { return 1.0f; }
    @Override public String description() { return "Cubic Beziers, dashed strokes, even-odd stars, and parsed SVG emblem"; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        currentFrame = 0;
        var svgDoc = SVGDocument.parse(EMBLEM_SVG);
        var field = new VectorFieldWidget();
        widget = field;
        return Stack.of(
                new VectorFieldSpec(WidgetModifiers.EMPTY, field),
                Box.of(SVGView.of(svgDoc).size(180f, 180f)).padding(24f, 24f)
        );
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

    @NotNullByDefault
    private static final class VectorFieldSpec extends AbstractWidgetSpec<VectorFieldSpec> {
        private final VectorFieldWidget node;
        VectorFieldSpec(WidgetModifiers modifiers, VectorFieldWidget node) {
            super(modifiers);
            this.node = node;
        }
        @Override protected VectorFieldSpec withModifiers(WidgetModifiers next) { return new VectorFieldSpec(next, node); }
        @Override protected Widget createWidget() { return node; }
    }

    @NotNullByDefault
    private final class VectorFieldWidget extends Widget implements OverlayPainter {
        private final Path starPath;
        private final Path wavePath;
        private final Stroke dashedStroke = Stroke.width(3f).dashed(14f, 7f, 4f, 7f);

        VectorFieldWidget() {
            var star = Path.builder();
            int points = 10;
            for (int i = 0; i < points; i++) {
                double angle = -Math.PI * 0.5 + i * (Math.PI * 2.0 / points);
                float r = (i % 2 == 0) ? 140f : 56f;
                float x = (float) Math.cos(angle) * r;
                float y = (float) Math.sin(angle) * r;
                if (i == 0) star.moveTo(x, y);
                else star.lineTo(x, y);
            }
            star.closePath();
            // Inner concentric cutout exercising even-odd fill.
            star.addCircle(0f, 0f, 34f);
            starPath = star.build();

            var wave = Path.builder();
            wave.moveTo(-220f, 0f);
            for (int i = 0; i < 6; i++) {
                float x0 = -220f + i * 74f;
                float sign = (i % 2 == 0) ? -1f : 1f;
                wave.cubicTo(x0 + 24f, sign * 95f, x0 + 50f, -sign * 95f, x0 + 74f, 0f);
            }
            wavePath = wave.build();
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 1280f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 720f;
            return LayoutMetrics.of(w, h);
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect localBounds) {
            canvas.fillRect(localBounds, Brush.solid(Color.argb8(0xFF0B1120)));
            float angle = currentFrame * 0.03f;
            float scale = 0.85f + 0.25f * (float) Math.sin(currentFrame * 0.05);
            float cx = localBounds.width() * 0.5f;
            float cy = localBounds.height() * 0.5f;

            for (int i = 0; i < 12; i++) {
                float ox = cx + (float) Math.cos(i * Math.PI / 6.0 + angle * 0.4f) * Math.min(cx, cy) * 0.55f;
                float oy = cy + (float) Math.sin(i * Math.PI / 6.0 + angle * 0.4f) * Math.min(cx, cy) * 0.55f;
                var xf = Affine.translate(ox, oy)
                        .multiply(Affine.rotate(angle * (i % 2 == 0 ? 1f : -1f)))
                        .multiply(Affine.scale(scale * 0.65f, scale * 0.65f));
                int tint = (i % 3 == 0) ? 0xCC38BDF8 : (i % 3 == 1 ? 0xCCA855F7 : 0xCC34D399);
                canvas.withTransform(xf, c -> {
                    c.fillPath(starPath, FillRule.EVEN_ODD, Brush.solid(Color.argb8(tint)));
                    c.strokePath(wavePath, dashedStroke, Brush.solid(Color.argb8(0xFFE2E8F0)));
                });
            }
        }
    }
}
