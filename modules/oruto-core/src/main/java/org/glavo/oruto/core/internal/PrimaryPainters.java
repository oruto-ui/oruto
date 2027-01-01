package org.glavo.oruto.core.internal;

import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.core.scene.PrimaryPainter;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.RichTextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.MeshGradient;
import org.glavo.oruto.scene.NinePatch;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.text.DecorationSegment;
import org.glavo.oruto.text.TextDecorationStyle;
import org.glavo.oruto.text.TextLayoutResult;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Stateless value-equal painter records reused by widgets and {@code SceneProjector}
/// so display lists never retain widget instances and cache comparisons stay structural.
@NotNullByDefault
public final class PrimaryPainters {
    /// Transparent zero-radius shadow substituted on e-paper displays.
    public static final Shadow NO_SHADOW = new Shadow(0f, 0f, 0f, 0f, Color.TRANSPARENT, false);

    /// Utility holder only.
    private PrimaryPainters() {}

    /// Resolves the effective redaction reason for a widget, respecting {@link Widget#unredacted(boolean)}.
    public static @Nullable RedactionReason effectiveRedaction(Widget widget) {
        if (widget.isUnredacted()) return null;
        RedactionReasons reasons = widget.environment().get(Environment.REDACTION_REASONS);
        if (reasons.contains(RedactionReason.PRIVACY) && widget.isSensitive()) {
            return RedactionReason.PRIVACY;
        }
        if (reasons.contains(RedactionReason.PLACEHOLDER)) {
            return RedactionReason.PLACEHOLDER;
        }
        return null;
    }

    /// Creates a primary painter delegating to a {@link PrimaryPainter} leaf widget.
    public static Consumer<Canvas> primary(PrimaryPainter painter, Rect area) {
        return new PrimaryPainterDrawing(painter, area);
    }

    /// Creates a stateless skin painter for a {@link Control}.
    public static Consumer<Canvas> skin(Control<?, ?> control, Rect area, float scale) {
        return new SkinDrawing(control, area, scale);
    }

    /// Creates a stateless painter for a mesh gradient widget.
    public static Consumer<Canvas> meshGradient(MeshGradient gradient, Rect area) {
        return new MeshDrawing(gradient, area);
    }

    /// Creates a rounded box/component decoration painter.
    public static Consumer<Canvas> decoration(RoundedRect shape, @Nullable OpticalGlassSpec glass, Shadow shadow,
                                              Brush background, @Nullable NinePatch ninePatch,
                                              ImageSampling ninePatchSampling, @Nullable MeshGradient meshGradient,
                                              float width, Color border, boolean includeForeground) {
        return new Decoration(shape, glass, shadow, background, ninePatch, ninePatchSampling,
                meshGradient, width, border, includeForeground);
    }

    /// Creates a foreground inset-shadow and border painter rendered above clipped children.
    public static Consumer<Canvas> foregroundDecoration(RoundedRect shape, Shadow shadow, float width, Color border) {
        return new ForegroundDecoration(shape, shadow, width, border);
    }

    /// Creates a 9-patch border-slice image painter.
    public static Consumer<Canvas> ninePatchImage(Rect area, NinePatch patch, ImageSampling sampling) {
        return new NinePatchImage(area, patch, sampling);
    }

    /// Creates a redacted image placeholder painter.
    public static Consumer<Canvas> redactedImage(Rect area, RedactionReason reason) {
        return new RedactedImage(area, reason);
    }

    /// Creates a fitted image painter.
    public static Consumer<Canvas> image(Rect area, ImageResourceId id, Size size, ImageFit fit, ImageSampling sampling) {
        return new Image(area, id, size, fit, sampling);
    }

    /// Creates a plain or rich text layout painter.
    public static Consumer<Canvas> text(TextLayoutResult layout, Color foreground,
                                        @Nullable @Unmodifiable List<RichTextWidget.Highlight> highlights,
                                        @Nullable @Unmodifiable List<RichTextWidget.SpanBox> spanBoxes,
                                        @Nullable RedactionReason redaction) {
        return new Text(layout, foreground, highlights, spanBoxes, redaction);
    }

    /// Creates a painter drawing one or two spaced copies of a single-line marquee layout.
    public static Consumer<Canvas> marqueeText(TextLayoutResult layout, Color foreground,
                                               float baseX, float secondOffsetX, float secondOffsetY) {
        return new MarqueeText(layout, foreground, baseX, secondOffsetX, secondOffsetY);
    }

    /// Value-equal adapter invoking {@link PrimaryPainter#paintPrimary(Canvas, Rect)}.
    @NotNullByDefault
    private record PrimaryPainterDrawing(PrimaryPainter painter, Rect area) implements Consumer<Canvas> {
        /// Records the widget's primary visual content in local coordinates.
        @Override
        public void accept(Canvas canvas) {
            painter.paintPrimary(canvas, area);
        }
    }

    /// Only recorded primitives cross the publication boundary.
    @NotNullByDefault
    private record SkinDrawing(Control<?, ?> control, Rect area, float scale) implements Consumer<Canvas> {
        /// Records the currently selected skin in control-local coordinates.
        @Override
        public void accept(Canvas canvas) {
            control.paint(canvas, area, scale);
        }
    }

    /// Leaf drawing record for a mesh gradient widget.
    @NotNullByDefault
    private record MeshDrawing(MeshGradient gradient, Rect area) implements Consumer<Canvas> {
        /// Tessellates and emits the gradient triangles across {@code area}.
        @Override
        public void accept(Canvas canvas) {
            canvas.drawMeshGradient(gradient, area);
        }
    }

    /// Rounded decoration with a border entirely inside the snapped outer bounds.
    @NotNullByDefault
    private record Decoration(RoundedRect shape, @Nullable OpticalGlassSpec glass, Shadow shadow,
                              Brush background, @Nullable NinePatch ninePatch, ImageSampling ninePatchSampling,
                              @Nullable MeshGradient meshGradient,
                              float width, Color border, boolean includeForeground)
            implements Consumer<Canvas> {
        /// Keeps inset shadows above the background and outside shadows below it.
        @Override
        public void accept(Canvas canvas) {
            if (shape.bounds().isEmpty()) return;
            if (!shadow.inset() && shadow.color().alpha() > 0) canvas.drawShadow(shape, shadow);
            if (glass != null) canvas.drawOpticalGlass(shape, glass);
            if (!(background instanceof SolidBrush solid) || solid.color().alpha() > 0) {
                canvas.fillRoundedRect(shape, background);
            }
            if (meshGradient != null) {
                if (shape.normalizedRadii().isZero()) {
                    canvas.drawMeshGradient(meshGradient, shape.bounds());
                } else {
                    canvas.withClip(shape, clip -> clip.drawMeshGradient(meshGradient, shape.bounds()));
                }
            }
            if (ninePatch != null) {
                canvas.drawNinePatch(ninePatch, shape.bounds(), ninePatchSampling, 1f);
            }
            if (includeForeground) paintForeground(canvas, shape, shadow, width, border);
        }
    }

    /// 9-patch border-slice image filling the widget area directly.
    @NotNullByDefault
    private record NinePatchImage(Rect area, NinePatch patch, ImageSampling sampling) implements Consumer<Canvas> {
        /// Expands the 9-patch specification across the allocated widget bounds.
        @Override
        public void accept(Canvas canvas) {
            if (area.isEmpty()) return;
            canvas.drawNinePatch(patch, area, sampling, 1f);
        }
    }

    /// Foreground inset shadow and border rendered above clipped box children.
    @NotNullByDefault
    private record ForegroundDecoration(RoundedRect shape, Shadow shadow, float width, Color border)
            implements Consumer<Canvas> {
        /// Records the inset shadow followed by the inner-aligned border.
        @Override
        public void accept(Canvas canvas) {
            if (shape.bounds().isEmpty()) return;
            paintForeground(canvas, shape, shadow, width, border);
        }
    }

    /// Draws inset shadows and borders entirely within the rounded box outline.
    private static void paintForeground(Canvas canvas, RoundedRect shape, Shadow shadow, float width, Color border) {
        if (shadow.inset() && shadow.color().alpha() > 0) canvas.drawShadow(shape, shadow);
        if (width > 0 && border.alpha() > 0) {
            var inner = shape.bounds().inset(width / 2, width / 2);
            if (inner.isEmpty()) {
                canvas.fillRoundedRect(shape, Brush.solid(border));
                return;
            }
            var r = shape.normalizedRadii();
            var radii = new CornerRadii(Math.max(0, r.topLeft() - width / 2),
                    Math.max(0, r.topRight() - width / 2), Math.max(0, r.bottomRight() - width / 2),
                    Math.max(0, r.bottomLeft() - width / 2));
            canvas.strokeRoundedRect(RoundedRect.of(inner, radii), width, Brush.solid(border));
        }
    }

    /// Layout-preserving placeholder rectangle emitted instead of redacted image draws.
    @NotNullByDefault
    private record RedactedImage(Rect area, RedactionReason reason) implements Consumer<Canvas> {
        /// Paints a muted rounded block without referencing the underlying image resource.
        @Override
        public void accept(Canvas canvas) {
            if (area.isEmpty()) return;
            float alpha = reason == RedactionReason.PRIVACY ? 0.38f : 0.22f;
            float radius = Math.min(6f, Math.min(area.width(), area.height()) * 0.25f);
            canvas.fillRoundedRect(RoundedRect.of(area, CornerRadii.all(radius)),
                    Brush.solid(Color.srgb(0.5f, 0.52f, 0.56f, alpha)));
        }
    }

    /// Draws one base copy (plus an optional second seamless copy for {@code CIRCULAR} marquee looping).
    @NotNullByDefault
    private record MarqueeText(TextLayoutResult layout, Color foreground,
                               float baseX, float secondOffsetX, float secondOffsetY)
            implements Consumer<Canvas> {
        /// Emits glyph runs once for ping-pong or twice spaced by cycle distance for circular wrap.
        @Override
        public void accept(Canvas canvas) {
            var single = new Text(layout, foreground, null, null, null);
            if (baseX == 0f) {
                single.accept(canvas);
            } else {
                canvas.withTransform(Affine.translate(baseX, 0f), single);
            }
            if (secondOffsetX != 0f || secondOffsetY != 0f) {
                canvas.withTransform(Affine.translate(baseX + secondOffsetX, secondOffsetY), single);
            }
        }
    }

    /// Text layout offsets already include each span's origin.
    @NotNullByDefault
    private record Text(TextLayoutResult layout, Color foreground,
                        @Nullable @Unmodifiable List<RichTextWidget.Highlight> highlights,
                        @Nullable @Unmodifiable List<RichTextWidget.SpanBox> spanBoxes,
                        @Nullable RedactionReason redaction) implements Consumer<Canvas> {
        /// Kappa constant for circular quarter-arc cubic Bezier approximation.
        private static final float KAPPA = 0.55228475f;

        /// Emits a sliced border path omitting split interior vertical edges.
        private static void strokeSlicedBox(Canvas canvas, Rect rect, CornerRadii radii,
                                            boolean drawLeft, boolean drawRight, float width, Brush brush) {
            float half = width * 0.5f;
            float l = rect.x() + (drawLeft ? half : 0f);
            float r = rect.x() + rect.width() - (drawRight ? half : 0f);
            float t = rect.y() + half;
            float b = rect.y() + rect.height() - half;
            if (r <= l || b <= t) return;
            float maxR = Math.min(r - l, b - t) * 0.5f;
            float tl = drawLeft ? Math.min(radii.topLeft(), maxR) : 0f;
            float tr = drawRight ? Math.min(radii.topRight(), maxR) : 0f;
            float br = drawRight ? Math.min(radii.bottomRight(), maxR) : 0f;
            float bl = drawLeft ? Math.min(radii.bottomLeft(), maxR) : 0f;
            var path = Path.builder();
            path.moveTo(l + tl, t);
            path.lineTo(r - tr, t);
            if (drawRight) {
                if (tr > 0f) {
                    float c = tr * KAPPA;
                    path.cubicTo(r - tr + c, t, r, t + tr - c, r, t + tr);
                }
                path.lineTo(r, b - br);
                if (br > 0f) {
                    float c = br * KAPPA;
                    path.cubicTo(r, b - br + c, r - br + c, b, r - br, b);
                }
                path.lineTo(l + bl, b);
            } else {
                path.moveTo(r, b);
                path.lineTo(l + bl, b);
            }
            if (drawLeft) {
                if (bl > 0f) {
                    float c = bl * KAPPA;
                    path.cubicTo(l + bl - c, b, l, b - bl + c, l, b - bl);
                }
                path.lineTo(l, t + tl);
                if (tl > 0f) {
                    float c = tl * KAPPA;
                    path.cubicTo(l, t + tl - c, l + tl - c, t, l + tl, t);
                }
            }
            canvas.strokePath(path.build(), Stroke.width(width), brush);
        }

        /// Samples the live foreground even if the layout itself was reused.
        @Override
        public void accept(Canvas canvas) {
            if (redaction != null) {
                float alpha = redaction == RedactionReason.PRIVACY ? 0.38f : 0.22f;
                var maskBrush = Brush.solid(Color.of(foreground.space(),
                        foreground.c0(), foreground.c1(), foreground.c2(), foreground.alpha() * alpha));
                boolean vertical = layout.writingMode().isVertical();
                for (var line : layout.lines()) {
                    var b = line.bounds();
                    if (b.isEmpty()) continue;
                    float inset = (vertical ? b.width() : b.height()) * 0.15f;
                    var bar = vertical ? b.inset(inset, 0f) : b.inset(0f, inset);
                    if (bar.isEmpty()) continue;
                    float radius = Math.min(4f, Math.min(bar.width(), bar.height()) * 0.5f);
                    canvas.fillRoundedRect(RoundedRect.of(bar, CornerRadii.all(radius)), maskBrush);
                }
                return;
            }
            if (spanBoxes != null) {
                for (var box : spanBoxes) {
                    var b = box.bounds();
                    if (b.isEmpty()) continue;
                    if (box.background() != null) {
                        if (box.cornerRadii().isZero()) canvas.fillRect(b, box.background());
                        else canvas.fillRoundedRect(RoundedRect.of(b, box.cornerRadii()), box.background());
                    }
                    if (box.borderColor() != null && box.borderWidth() > 0f) {
                        var strokeBrush = Brush.solid(box.borderColor());
                        float bw = box.borderWidth();
                        if (box.drawLeftBorder() && box.drawRightBorder()) {
                            float half = bw * 0.5f;
                            var inner = b.inset(half, half);
                            if (!inner.isEmpty()) {
                                canvas.strokeRoundedRect(RoundedRect.of(inner, box.cornerRadii().inset(half)), bw, strokeBrush);
                            }
                        } else {
                            strokeSlicedBox(canvas, b, box.cornerRadii(),
                                    box.drawLeftBorder(), box.drawRightBorder(), bw, strokeBrush);
                        }
                    }
                }
            }
            if (highlights != null) {
                for (var h : highlights) canvas.fillRect(h.bounds(), Brush.solid(h.color()));
            }
            var fallback = Brush.solid(foreground);
            for (var span : layout.positionedGlyphRuns()) {
                var brush = highlights == null ? fallback : Brush.solid(span.color());
                var run = span.glyphRun();
                float skew = run.syntheticObliqueSkew();
                float sx = span.horizontalScale();
                if (skew == 0 && sx == 1) draw(canvas, run, brush);
                else if (run.orientation() == GlyphOrientation.ROTATED_90_CW) {
                    float originX = run.glyphCount() > 0 ? run.xOffset(0) : 0f;
                    canvas.withTransform(new Affine(1, 0, 0, skew, 1, -skew * originX), c -> draw(c, run, brush));
                } else {
                    // Positive Y points down. Keep the baseline fixed and move ascenders right.
                    canvas.withTransform(new Affine(sx, -skew, (1 - sx) * span.x() + skew * span.y(), 0, 1, 0),
                            c -> draw(c, run, brush));
                }
            }
            for (var mark : layout.decorations()) {
                if (mark.width() <= 0 || mark.thickness() <= 0) continue;
                var ink = mark.color() == null ? fallback : Brush.solid(mark.color());
                if (layout.writingMode().isVertical()) {
                    canvas.withTransform(new Affine(0, 1, mark.x(), 1, 0, mark.y()),
                            c -> decorate(c, mark, 0, 0, ink));
                } else decorate(canvas, mark, mark.x(), mark.y(), ink);
            }
        }

        /// Synthetic weight uses the same outline on every renderer.
        private static void draw(Canvas canvas, GlyphRun run, Brush brush) {
            canvas.drawGlyphRun(run, 0, 0, brush);
            if (run.syntheticBold()) {
                float offset = Math.max(.5f, run.fontSize() * .035f);
                boolean rotated = run.orientation() == GlyphOrientation.ROTATED_90_CW;
                canvas.drawGlyphRun(run, rotated ? 0 : offset, rotated ? offset : 0, brush);
            }
        }

        /// Draws each mark around its metric center, limiting the final pattern to the run advance.
        private static void decorate(Canvas canvas, DecorationSegment mark, float x, float y, Brush ink) {
            float t = mark.thickness(), width = mark.width(), top = y - t * .5f;
            switch (mark.style()) {
                case SOLID -> canvas.fillRect(new Rect(x, top, width, t), ink);
                case DOTTED, DASHED -> {
                    boolean dotted = mark.style() == TextDecorationStyle.DOTTED;
                    float length = dotted ? t : 3 * t;
                    float step = Math.max(.5f, length + t);
                    for (float start = 0; start < width; start += step) {
                        float w = Math.min(length, width - start);
                        if (dotted) canvas.fillCircle(x + start + w / 2, y, w / 2, ink);
                        else canvas.fillRect(new Rect(x + start, top, w, t), ink);
                    }
                }
                case WAVY -> {
                    var path = Path.builder();
                    path.moveTo(x, y);
                    float step = Math.max(2, 3 * t), amplitude = 2 * t;
                    for (float start = 0; start < width; start += step) {
                        float end = Math.min(width, start + step);
                        path.quadTo(x + (start + end) / 2, y + amplitude * ((end - start) / step), x + end, y);
                        amplitude = -amplitude;
                    }
                    canvas.strokePath(path.build(), Stroke.width(t), ink);
                }
            }
        }
    }

    /// Centered image fit in a snapped destination.
    @NotNullByDefault
    private record Image(Rect area, ImageResourceId id, Size size, ImageFit fit, ImageSampling sampling)
            implements Consumer<Canvas> {
        /// Computes an optional source crop before recording the image reference.
        @Override
        public void accept(Canvas canvas) {
            if (area.isEmpty() || size.isEmpty()) return;
            float w = size.width(), h = size.height();
            float xScale = area.width() / w, yScale = area.height() / h;
            Rect destination = area;
            @Nullable Rect source = null;
            switch (fit) {
                case FILL -> {}
                case CONTAIN -> {
                    float ratio = Math.min(xScale, yScale);
                    destination = center(area.width(), area.height(), w * ratio, h * ratio);
                }
                case COVER -> {
                    float ratio = Math.max(xScale, yScale);
                    source = center(w, h, area.width() / ratio, area.height() / ratio);
                }
                case NONE -> {
                    float dw = Math.min(w, area.width()), dh = Math.min(h, area.height());
                    destination = center(area.width(), area.height(), dw, dh);
                    source = center(w, h, dw, dh);
                }
            }
            canvas.drawImage(id, destination, source, sampling, 1);
        }

        /// Centers a rectangle in a source or destination box.
        private static Rect center(float w, float h, float width, float height) {
            return new Rect((w - width) / 2, (h - height) / 2, width, height);
        }
    }
}
