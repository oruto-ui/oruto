package org.glavo.oruto.core.scene;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.color.*;
import org.glavo.oruto.scene.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Records baseline-relative glyph fragments for either renderer.
@NotNullByDefault
public final class ColorGlyphArtwork implements COLRPainter {
    /// Design-space face.
    private final FontFace face;
    /// Nested drawing scopes.
    private final Deque<List<Consumer<Canvas>>> frames = new ArrayDeque<>();
    /// Clip, layer or transform wrappers.
    private final Deque<BiConsumer<Canvas, Consumer<Canvas>>> wraps = new ArrayDeque<>();
    /// Cumulative design-space transform stack for computing inverse-mapped fill bounds.
    private final Deque<Affine> transforms = new ArrayDeque<>();
    /// Unbounded paints are constrained to the face design envelope.
    private final Rect bounds;

    /// Starts one recording.
    private ColorGlyphArtwork(FontFace face) {
        this.face = face;
        float em = face.unitsPerEm();
        bounds = face.metrics().boundingBox().union(new Rect(-em, -em, 3*em, 3*em));
        frames.push(new ArrayList<>());
        transforms.push(Affine.IDENTITY);
    }

    /// Records COLR art. Unsupported scene blend modes use source-over. Two-circle gradients
    /// use the outer circle and sweep gradients are tessellated in angular steps.
    public static @Nullable DisplayList vector(FontFace face, int id, float size, int palette, Color foreground) {
        if (!face.hasColorGlyph(id)) return null;
        var art = new ColorGlyphArtwork(face);
        face.paintColorGlyph(id, palette, foreground, art);
        float scale = size / face.unitsPerEm();
        return DisplayList.record(c -> c.withTransform(Affine.scale(scale, -scale), art::replay));
    }

    /// Positions a decoded image using its source strike's pixel bearings.
    public static DisplayList bitmap(GlyphBitmap bitmap, ImageResourceId image, float size, boolean sbix) {
        float k = size / bitmap.ppem();
        var rect = new Rect(bitmap.originOffsetX()*k, -(bitmap.originOffsetY() + (sbix ? bitmap.height() : 0))*k,
                bitmap.width()*k, bitmap.height()*k);
        return DisplayList.record(c -> c.drawImage(image, rect));
    }

    /// Records all top-level paints.
    private void replay(Canvas c) { frames.element().forEach(op -> op.accept(c)); }

    /// Begins a nested lexical operation.
    private void push(BiConsumer<Canvas, Consumer<Canvas>> wrap) {
        wraps.push(wrap);
        frames.push(new ArrayList<>());
    }

    /// Closes a nested lexical operation.
    private void pop() {
        var body = frames.pop();
        var wrap = wraps.pop();
        frames.element().add(c -> wrap.accept(c, child -> body.forEach(op -> op.accept(child))));
    }

    /// Applies a local matrix and tracks the cumulative transform for inverse-mapped fill bounds.
    public void pushTransform(Affine m) {
        transforms.push(transforms.element().multiply(m));
        push((c, body) -> c.withTransform(m, body));
    }

    /// Restores the parent matrix.
    public void popTransform() {
        transforms.pop();
        pop();
    }

    /// Records a design-space outline clip.
    public void pushClipGlyph(int id) {
        var path = Path.builder();
        face.emitOutline(id, face.unitsPerEm(), false, new OutlineAdapter(path));
        var outline = path.build();
        push((c, body) -> c.withClip(outline, FillRule.NON_ZERO, body));
    }

    /// Restricts drawing to a clip box.
    public void pushClipRect(Rect box) { push((c, body) -> c.withClip(box, body)); }

    /// Restores clipping.
    public void popClip() { pop(); }

    /// Uses the corresponding scene compositing operator when available.
    public void pushLayer(COLRCompositeMode mode) {
        BlendMode blend = switch (mode) {
            case CLEAR -> BlendMode.CLEAR;
            case SRC -> BlendMode.SRC;
            case DEST_OVER -> BlendMode.DST_OVER;
            case SRC_IN -> BlendMode.SRC_IN;
            case DEST_IN -> BlendMode.DST_IN;
            case SRC_OUT -> BlendMode.SRC_OUT;
            case DEST_OUT -> BlendMode.DST_OUT;
            case SRC_ATOP -> BlendMode.SRC_ATOP;
            case MULTIPLY -> BlendMode.MULTIPLY;
            case PLUS -> BlendMode.PLUS;
            case SCREEN -> BlendMode.SCREEN;
            case OVERLAY -> BlendMode.OVERLAY;
            case DARKEN -> BlendMode.DARKEN;
            case LIGHTEN -> BlendMode.LIGHTEN;
            default -> BlendMode.SRC_OVER;
        };
        push((c, body) -> c.withLayer(LayerSpec.blend(blend), body));
    }

    /// Finishes an isolated group.
    public void popLayer() { pop(); }

    /// Applies a clipped fill mapped back through the active design-space transform.
    private void fill(Brush brush) {
        @Nullable Affine inverse = transforms.element().invert();
        Rect area = bounds;
        if (inverse != null && Math.abs(transforms.element().determinant()) > 1e-12) {
            Rect mapped = inverse.transformBounds(bounds);
            float pad = face.unitsPerEm() * 0.25f;
            area = new Rect(mapped.x() - pad, mapped.y() - pad, mapped.width() + 2 * pad, mapped.height() + 2 * pad);
        }
        Rect fillBounds = area;
        frames.element().add(c -> c.fillRect(fillBounds, brush));
    }

    /// Fills the active clip.
    public void fillSolid(Color color) { fill(Brush.solid(color)); }

    /// Normalizes stop offsets into `[0, 1]` and returns the original `[min, max]` interval.
    private static List<ColorStop> stops(COLRColorLine line, float[] range) {
        var list = new ArrayList<ColorStop>();
        int count = line.stopCount();
        if (count == 0) {
            range[0] = 0;
            range[1] = 1;
            list.add(new ColorStop(0, Color.TRANSPARENT));
            list.add(new ColorStop(1, Color.TRANSPARENT));
            return list;
        }
        float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < count; i++) {
            float offset = line.stopOffset(i);
            min = Math.min(min, offset);
            max = Math.max(max, offset);
        }
        boolean normalize = min < 0f || max > 1f;
        float lo = normalize ? min : 0f;
        float hi = normalize ? max : 1f;
        float span = hi - lo;
        range[0] = lo;
        range[1] = hi;
        if (span <= 0f) {
            var color = line.stopColor(count - 1);
            list.add(new ColorStop(0, color));
            list.add(new ColorStop(1, color));
            return list;
        }
        for (int i = 0; i < count; i++) {
            float t = Math.clamp((line.stopOffset(i) - lo) / span, 0f, 1f);
            list.add(new ColorStop(t, line.stopColor(i)));
        }
        list.sort(java.util.Comparator.comparingDouble(ColorStop::offset));
        if (list.size() == 1) list.add(new ColorStop(1, list.getFirst().color()));
        return list;
    }

    /// Interpolates two points along the segment parameter.
    private static Point lerp(Point a, Point b, float t) {
        return new Point(a.x() + (b.x() - a.x()) * t, a.y() + (b.y() - a.y()) * t);
    }

    /// Converts extend modes.
    private static GradientSpread spread(COLRExtend mode) {
        return switch (mode) {
            case PAD -> GradientSpread.CLAMP;
            case REFLECT -> GradientSpread.REFLECT;
            case REPEAT -> GradientSpread.REPEAT;
        };
    }

    /// Projects the end point perpendicular to the rotation axis.
    public void fillLinearGradient(Point a, Point b, Point axis, COLRExtend mode, COLRColorLine line) {
        float x = axis.x()-a.x(), y = axis.y()-a.y();
        float norm = x*x + y*y;
        if (norm > 0) {
            float k = ((b.x()-a.x())*x + (b.y()-a.y())*y) / norm;
            b = new Point(b.x()-x*k, b.y()-y*k);
        }
        float[] range = new float[2];
        var stops = stops(line, range);
        Point p0 = range[0] == 0f ? a : lerp(a, b, range[0]);
        Point p1 = range[1] == 1f ? b : lerp(a, b, range[1]);
        fill(Gradient.linear(p0, p1, stops, spread(mode), GradientInterpolation.SRGB));
    }

    /// Paints a radial ramp, remapping `[lo, hi]` before reversing when `r0 > r1`.
    public void fillRadialGradient(Point a, float r0, Point b, float r1, COLRExtend mode, COLRColorLine line) {
        float[] range = new float[2];
        var stops = stops(line, range);
        if (range[0] != 0f || range[1] != 1f) {
            float baseR0 = r0, baseR1 = r1;
            Point baseA = a, baseB = b;
            a = lerp(baseA, baseB, range[0]);
            b = lerp(baseA, baseB, range[1]);
            r0 = baseR0 + (baseR1 - baseR0) * range[0];
            r1 = baseR0 + (baseR1 - baseR0) * range[1];
        }
        if (r0 > r1) {
            Point tp = a; a = b; b = tp;
            float tr = r0; r0 = r1; r1 = tr;
            var reversed = new ArrayList<ColorStop>(stops.size());
            for (int i = stops.size() - 1; i >= 0; i--) {
                var s = stops.get(i);
                reversed.add(new ColorStop(1f - s.offset(), s.color()));
            }
            stops = reversed;
        }
        r0 = Math.max(0f, r0);
        r1 = Math.max(0f, r1);
        if (r0 > 0f && r1 > r0 && a.equals(b)) {
            float inner = r0 / r1;
            var mapped = new ArrayList<ColorStop>(stops.size());
            for (var s : stops) mapped.add(new ColorStop(Math.clamp(inner + s.offset() * (1f - inner), 0f, 1f), s.color()));
            stops = mapped;
        }
        fill(Gradient.radial(b, r1, stops, spread(mode), GradientInterpolation.SRGB));
    }

    /// Interpolates adjacent sweep color stops in sRGB space across the inverse-transformed bounds.
    public void fillSweepGradient(Point center, float start, float end, COLRExtend mode, COLRColorLine line) {
        if (line.stopCount() == 0 || start == end) return;
        float[] range = new float[2];
        var stops = stops(line, range);
        float baseSpan = end - start;
        float s0 = start + baseSpan * range[0];
        float s1 = start + baseSpan * range[1];
        if (s0 == s1) return;
        if (s0 > s1) {
            float tmp = s0; s0 = s1; s1 = tmp;
            var reversed = new ArrayList<ColorStop>(stops.size());
            for (int i = stops.size() - 1; i >= 0; i--) {
                var s = stops.get(i);
                reversed.add(new ColorStop(1f - s.offset(), s.color()));
            }
            stops = reversed;
        }
        float span = s1 - s0;
        Rect area = bounds;
        @Nullable Affine inverse = transforms.element().invert();
        if (inverse != null && Math.abs(transforms.element().determinant()) > 1e-12) {
            area = inverse.transformBounds(bounds);
        }
        float r = 0f;
        float[] xs = {area.x(), area.maxX()};
        float[] ys = {area.y(), area.maxY()};
        for (float px : xs) {
            for (float py : ys) {
                r = Math.max(r, (float) Math.hypot(px - center.x(), py - center.y()));
            }
        }
        if (r <= 0f) r = bounds.width() + bounds.height();
        for (int i = 0; i < 360; i += 2) {
            float rel = ((i + 1f - s0) % 360f + 360f) % 360f;
            float t;
            if (mode == COLRExtend.REPEAT) {
                t = rel / span;
                t -= (float) Math.floor(t);
            } else if (mode == COLRExtend.REFLECT) {
                t = rel / span;
                t = Math.abs((float) Math.IEEEremainder(t, 2f));
            } else if (rel <= span) {
                t = rel / span;
            } else {
                // Outside the sweep arc in PAD mode, pick the closer angular endpoint across the 360° wrap.
                float distToEnd = rel - span;
                float distToStart = 360f - rel;
                t = distToEnd <= distToStart ? 1f : 0f;
            }
            Color color = sampleStop(stops, t);
            var brush = Brush.solid(color);
            var p = Path.builder();
            p.moveTo(center.x(), center.y());
            for (int k = i; k <= i + 2; k += 2) {
                p.lineTo(center.x() + r * (float) Math.cos(Math.toRadians(k)),
                        center.y() + r * (float) Math.sin(Math.toRadians(k)));
            }
            p.closePath();
            var path = p.build();
            frames.element().add(c -> c.fillPath(path, FillRule.NON_ZERO, brush));
        }
    }

    /// Linearly interpolates between adjacent normalized stops in sRGB space for sweep wedges.
    private static Color sampleStop(List<ColorStop> stops, float t) {
        if (t <= stops.getFirst().offset()) return stops.getFirst().color();
        for (int j = 0; j + 1 < stops.size(); j++) {
            float o0 = stops.get(j).offset(), o1 = stops.get(j + 1).offset();
            if (t <= o1) {
                if (o1 <= o0) return stops.get(j + 1).color();
                float u = (t - o0) / (o1 - o0);
                var c0 = stops.get(j).color().toSRGB();
                var c1 = stops.get(j + 1).color().toSRGB();
                return Color.srgb(c0.c0() + (c1.c0() - c0.c0()) * u,
                        c0.c1() + (c1.c1() - c0.c1()) * u,
                        c0.c2() + (c1.c2() - c0.c2()) * u,
                        Math.clamp(c0.alpha() + (c1.alpha() - c0.alpha()) * u, 0f, 1f));
            }
        }
        return stops.getLast().color();
    }
}
