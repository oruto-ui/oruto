package cloud.oruto.core.scene;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.base.resource.ImageResourceId;
import cloud.oruto.font.FontFace;
import cloud.oruto.font.color.*;
import cloud.oruto.scene.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Records baseline-relative glyph fragments for either renderer.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ColorGlyphArtwork implements ColrPainter {
    /// Design-space face.
    private final FontFace face;
    /// Nested drawing scopes.
    private final Deque<List<Consumer<Canvas>>> frames = new ArrayDeque<>();
    /// Clip, layer or transform wrappers.
    private final Deque<BiConsumer<Canvas, Consumer<Canvas>>> wraps = new ArrayDeque<>();
    /// Unbounded paints are constrained to the face design envelope.
    private final Rect bounds;

    /// Starts one recording.
    private ColorGlyphArtwork(FontFace face) {
        this.face = face;
        float em = face.unitsPerEm();
        bounds = face.metrics().boundingBox().union(new Rect(-em, -em, 3*em, 3*em));
        frames.push(new ArrayList<>());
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

    /// Applies a local matrix.
    public void pushTransform(Affine m) { push((c, body) -> c.withTransform(m, body)); }

    /// Restores the parent matrix.
    public void popTransform() { pop(); }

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
    public void pushLayer(ColrCompositeMode mode) {
        BlendMode blend = switch (mode) {
            case DEST_IN -> BlendMode.DST_IN;
            case DEST_OUT -> BlendMode.DST_OUT;
            case DEST_OVER -> BlendMode.DST_OVER;
            case SRC, CLEAR, SRC_IN, SRC_OUT, SRC_ATOP, MULTIPLY, PLUS, SCREEN, OVERLAY, DARKEN, LIGHTEN ->
                    BlendMode.valueOf(mode.name());
            default -> BlendMode.SRC_OVER;
        };
        push((c, body) -> c.withLayer(LayerSpec.blend(blend), body));
    }

    /// Finishes an isolated group.
    public void popLayer() { pop(); }

    /// Applies a clipped fill.
    private void fill(Brush brush) { frames.element().add(c -> c.fillRect(bounds, brush)); }

    /// Fills the active clip.
    public void fillSolid(Color color) { fill(Brush.solid(color)); }

    /// Converts a stop interval to scene coordinates.
    private static List<ColorStop> stops(ColrColorLine line) {
        var list = new ArrayList<ColorStop>();
        for (int i = 0; i < line.stopCount(); i++) {
            list.add(new ColorStop(Math.clamp(line.stopOffset(i), 0, 1), line.stopColor(i)));
        }
        if (list.isEmpty()) list.add(new ColorStop(0, Color.TRANSPARENT));
        if (list.size() == 1) list.add(new ColorStop(1, list.getFirst().color()));
        return list;
    }

    /// Converts extend modes.
    private static GradientSpread spread(ColrExtend mode) {
        return switch (mode) {
            case PAD -> GradientSpread.CLAMP;
            case REFLECT -> GradientSpread.REFLECT;
            case REPEAT -> GradientSpread.REPEAT;
        };
    }

    /// Projects the end point perpendicular to the rotation axis.
    public void fillLinearGradient(Point a, Point b, Point axis, ColrExtend mode, ColrColorLine line) {
        float x = axis.x()-a.x(), y = axis.y()-a.y();
        float norm = x*x + y*y;
        if (norm > 0) {
            float k = ((b.x()-a.x())*x + (b.y()-a.y())*y) / norm;
            b = new Point(b.x()-x*k, b.y()-y*k);
        }
        fill(Gradient.linear(a, b, stops(line), spread(mode), GradientInterpolation.SRGB));
    }

    /// Paints a radial ramp.
    public void fillRadialGradient(Point a, float r0, Point b, float r1, ColrExtend mode, ColrColorLine line) {
        fill(Gradient.radial(b, r1, stops(line), spread(mode), GradientInterpolation.SRGB));
    }

    /// Approximates a sweep with adjacent colored wedges.
    public void fillSweepGradient(Point center, float start, float end, ColrExtend mode, ColrColorLine line) {
        if (line.stopCount() == 0 || start == end) return;
        float r = bounds.width() + bounds.height();
        for (int i = 0; i < 360; i += 2) {
            float t = (i+1-start)/(end-start);
            if (mode == ColrExtend.REPEAT) t -= (float) Math.floor(t);
            if (mode == ColrExtend.REFLECT) t = (float) Math.abs(Math.IEEEremainder(t, 2f));
            int j = 0;
            while (j+1 < line.stopCount() && line.stopOffset(j+1) <= t) j++;
            var brush = Brush.solid(line.stopColor(j));
            var p = Path.builder();
            p.moveTo(center.x(), center.y());
            for (int k = i; k <= i+2; k += 2) {
                p.lineTo(center.x()+r*(float) Math.cos(Math.toRadians(k)),
                        center.y()+r*(float) Math.sin(Math.toRadians(k)));
            }
            p.closePath();
            var path = p.build();
            frames.element().add(c -> c.fillPath(path, FillRule.NON_ZERO, brush));
        }
    }
}
