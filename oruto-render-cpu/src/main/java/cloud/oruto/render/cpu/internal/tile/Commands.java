package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.resource.GlyphOrientation;
import cloud.oruto.base.resource.GlyphRun;
import cloud.oruto.base.resource.ImageResourceId;
import cloud.oruto.render.cpu.CpuRenderTarget;
import cloud.oruto.render.cpu.ImageView;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.render.cpu.internal.strips.LineBuffer;
import cloud.oruto.render.cpu.internal.strips.StripRasterizer;
import cloud.oruto.scene.BlendMode;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.DisplayListSink;
import cloud.oruto.scene.FillRule;
import cloud.oruto.scene.ImageSampling;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.PathClip;
import cloud.oruto.scene.RectClip;
import cloud.oruto.scene.RoundedRectClip;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.geometry.PathFlattener;
import cloud.oruto.scene.geometry.StrokeExpander;
import cloud.oruto.scene.tree.*;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Flattens a scene into ordered device-space commands and shared strip ranges.
@NotNullByDefault
final class Commands extends CommandTable implements DisplayListSink {
    /// Device target dimensions and maximum backdrop dependency.
    int width, height, halo;
    /// Current transform stack, six doubles per level.
    private double[] matrix = new double[96];
    /// Stack pointer.
    private int m;
    /// Current frame services.
    private RenderResources resources = RenderResources.EMPTY;
    /// Flattening destination.
    private final LineBuffer lines = new LineBuffer();
    /// Shared analytic strips for all paths in this frame.
    final StripRasterizer strips = new StripRasterizer();
    /// Curve workspace.
    private final PathFlattener flat = new PathFlattener();
    /// Stroke workspace.
    private final StrokeExpander expander = new StrokeExpander();

    /// Starts a frame with the root scale.
    void begin(CpuRenderTarget target, float factor, RenderResources resources) {
        if (!(factor > 0) || !Float.isFinite(factor)) throw new IllegalArgumentException("Invalid scale");
        this.resources = resources;
        width = target.width();
        height = target.height();
        count = halo = m = 0;
        strips.reset();
        matrix[0] = matrix[4] = factor;
    }

    /// Drops borrowed frame resources.
    void release() {
        resources = RenderResources.EMPTY;
        Arrays.fill(image, 0, count, null);
    }

    /// Pushes in double precision, including large scrolling and glyph offsets.
    private void push(double u, double v, double tx, double p, double q, double ty) {
        if (m + 12 > matrix.length) matrix = Arrays.copyOf(matrix, matrix.length * 2);
        for (int i = m; i <= m + 3; i += 3) {
            matrix[i+6] = matrix[i]*u + matrix[i+1]*p;
            matrix[i+7] = matrix[i]*v + matrix[i+1]*q;
            matrix[i+8] = matrix[i]*tx + matrix[i+1]*ty + matrix[i+2];
        }
        m += 6;
    }

    /// Traverses paint order without iterators.
    void visit(SceneNode node) {
        switch (node) {
            case GroupNode group -> {
                var children = group.children();
                for (int i = 0; i < children.size(); i++) visit(children.get(i));
            }
            case TransformNode n -> {
                var t = n.transform();
                pushTransform(t.m00(), t.m01(), t.m02(), t.m10(), t.m11(), t.m12());
                visit(n.child());
                popTransform();
            }
            case ClipNode n -> {
                switch (n.clip()) {
                    case RectClip rect -> clip(rect.rect());
                    case RoundedRectClip round -> {
                        var box = round.roundedRect();
                        var rect = box.bounds();
                        var r = box.radii();
                        double maxX = Math.max((double) r.topLeft()+r.topRight(), (double) r.bottomLeft()+r.bottomRight());
                        double maxY = Math.max((double) r.topLeft()+r.bottomLeft(), (double) r.topRight()+r.bottomRight());
                        double ratio = r.isZero() ? 1 : Math.min(1, Math.min(rect.width()/maxX, rect.height()/maxY));
                        pushRoundedRectClip(rect.x(), rect.y(), rect.width(), rect.height(),
                                (float)(r.topLeft()*ratio), (float)(r.topRight()*ratio),
                                (float)(r.bottomRight()*ratio), (float)(r.bottomLeft()*ratio));
                    }
                    case PathClip path -> pushPathClip(path.path(), path.fillRule());
                }
                visit(n.child());
                popClip();
            }
            case LayerNode n -> {
                var spec = n.spec();
                var rect = Objects.requireNonNullElse(spec.bounds(), Rect.EMPTY);
                pushLayer(spec.opacity(), spec.blendMode(), spec.bounds() != null, rect.x(), rect.y(),
                        rect.width(), rect.height(), spec.backdropBlurRadius());
                visit(n.child());
                popLayer();
            }
            case ScrollNode n -> {
                var rect = n.viewport();
                clip(rect);
                push(1, 0, rect.x() - n.scrollX(), 0, 1, rect.y() - n.scrollY());
                visit(n.child());
                popTransform();
                popClip();
            }
            case DisplayListNode n -> {
                push(1, 0, n.offset().x(), 0, 1, n.offset().y());
                n.displayList().replayFlattened(this);
                popTransform();
            }
        }
    }

    /// Uses a local rectangular clip.
    private void clip(Rect box) {
        pushRectClip(box.x(), box.y(), box.width(), box.height());
    }

    /// Upper bound on the largest singular value.
    private double stretch() {
        return Math.sqrt(matrix[m]*matrix[m] + matrix[m+1]*matrix[m+1]
                + matrix[m+3]*matrix[m+3] + matrix[m+4]*matrix[m+4]);
    }

    /// Stores the inverse local mapping for paint and image sampling.
    private int command(int tag) {
        int i = add(tag);
        double u = matrix[m], v = matrix[m+1], tx = matrix[m+2];
        double p = matrix[m+3], q = matrix[m+4], ty = matrix[m+5];
        double det = u*q - v*p;
        double k = det == 0 ? 0 : 1/det;
        a[i] = q*k;
        b[i] = -v*k;
        d[i] = -p*k;
        e[i] = u*k;
        c[i] = -a[i]*tx - b[i]*ty;
        f[i] = -d[i]*tx - e[i]*ty;
        scale[i] = (float) Math.sqrt(Math.abs(det));
        return i;
    }

    /// Starts device-space path collection.
    private void start() {
        lines.reset(0, 0, width, height);
        flat.begin(matrix[m], matrix[m+1], matrix[m+2], matrix[m+3], matrix[m+4], matrix[m+5],
                0.003f, true, lines);
    }

    /// Publishes a range and derives its work bounds from emitted strips.
    private void finish(int i, FillRule rule) {
        flat.finish();
        first[i] = strips.size();
        strips.append(lines, rule);
        last[i] = strips.size();
        left[i] = width;
        top[i] = height;
        right[i] = bottom[i] = 0;
        for (int k = first[i]; k < last[i]; k++) {
            left[i] = Math.min(left[i], strips.left(k));
            right[i] = Math.max(right[i], strips.right(k));
            top[i] = Math.min(top[i], strips.top(k));
            bottom[i] = Math.max(bottom[i], strips.top(k) + 4);
        }
    }

    /// Sends a rounded contour directly to the curve flattener.
    private void contour(int i, float pad) {
        float l = x[i]-pad, t = y[i]-pad, r = x[i]+w[i]+pad, bottomEdge = y[i]+h[i]+pad;
        if (r <= l || bottomEdge <= t) return;
        float k = 0.55228475f;
        float u = Math.max(0, tl[i]+pad), v = Math.max(0, tr[i]+pad);
        float s = Math.max(0, br[i]+pad), z = Math.max(0, bl[i]+pad);
        if (pad < 0 && u+v+s+z > 0) {
            float factor = Math.min(1, Math.min((r-l)/Math.max(u+v, s+z), (bottomEdge-t)/Math.max(u+z, v+s)));
            u *= factor;
            v *= factor;
            s *= factor;
            z *= factor;
        }
        flat.moveTo(l+u, t);
        flat.lineTo(r-v, t);
        if (v > 0) flat.cubicTo(r-v+k*v, t, r, t+v-k*v, r, t+v);
        flat.lineTo(r, bottomEdge-s);
        if (s > 0) flat.cubicTo(r, bottomEdge-s+k*s, r-s+k*s, bottomEdge, r-s, bottomEdge);
        flat.lineTo(l+z, bottomEdge);
        if (z > 0) flat.cubicTo(l+z-k*z, bottomEdge, l, bottomEdge-z+k*z, l, bottomEdge-z);
        flat.lineTo(l, t+u);
        if (u > 0) flat.cubicTo(l, t+u-k*u, l+u-k*u, t, l+u, t);
        flat.closePath();
    }

    /// Prepares the analytic box or its transformed contour fallback.
    private int box(int tag, float px, float py, float w0, float h0, float u, float v, float s, float z,
                    float stroke, double pad) {
        int i = command(tag);
        x[i] = px;
        y[i] = py;
        w[i] = w0;
        h[i] = h0;
        tl[i] = u;
        tr[i] = v;
        br[i] = s;
        bl[i] = z;
        rounded[i] = u+v+s+z > 0;
        border[i] = stroke;
        double cx = px + w0*0.5, cy = py + h0*0.5;
        for (int j = 0; j <= 3; j += 3) {
            double mid = matrix[m+j]*cx + matrix[m+j+1]*cy + matrix[m+j+2];
            double half = Math.abs(matrix[m+j])*(w0*0.5+pad) + Math.abs(matrix[m+j+1])*(h0*0.5+pad);
            int low = (int)Math.floor(mid-half), high = (int)Math.ceil(mid+half);
            if (j == 0) {
                left[i] = low;
                right[i] = high;
            } else {
                top[i] = low;
                bottom[i] = high;
            }
        }
        if (matrix[m+1] != 0 || matrix[m+3] != 0) {
            int l = left[i], t = top[i], r = right[i], bot = bottom[i];
            start();
            contour(i, stroke/2);
            if (stroke > 0) contour(i, -stroke/2);
            finish(i, FillRule.EVEN_ODD);
            if (tag == SHADOW) {
                left[i] = l;
                top[i] = t;
                right[i] = r;
                bottom[i] = bot;
            }
        }
        return i;
    }

    /// Concatenates a local transform.
    @Override
    public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {
        push(m00, m01, m02, m10, m11, m12);
    }

    /// Restores the enclosing transform.
    @Override
    public void popTransform() {
        m -= 6;
    }

    /// Intersects the current clip with a rectangle.
    @Override
    public void pushRectClip(float x, float y, float width, float height) {
        pushRoundedRectClip(x, y, width, height, 0, 0, 0, 0);
    }

    /// Intersects with normalized rounded corners.
    @Override
    public void pushRoundedRectClip(float x, float y, float width, float height, float tl, float tr, float br,
                float bl) {
        box(CLIP, x, y, width, height, tl, tr, br, bl, 0, 0);
    }

    /// Intersects with a filled path.
    @Override
    public void pushPathClip(Path path, FillRule fillRule) {
        int i = command(CLIP);
        start();
        path.forEach(flat);
        finish(i, fillRule);
    }

    /// Restores the enclosing clip.
    @Override
    public void popClip() {
        add(UNCLIP);
    }

    /// Begins isolated composition. Missing bounds have zero coordinates.
    @Override
    public void pushLayer(float opacity, BlendMode blendMode, boolean hasBounds, float bx, float by,
                float bw, float bh, float backdropBlurRadius) {
        if (hasBounds) pushRectClip(bx, by, bw, bh);
        int i = add(LAYER);
        this.opacity[i] = opacity;
        mode[i] = blendMode;
        inset[i] = hasBounds;
        int r = (int) Math.ceil(backdropBlurRadius * stretch() / (3 * Math.sqrt(2)));
        radius[i] = Math.min(r, Math.max(width, height));
        halo = Math.addExact(halo, Math.multiplyExact(radius[i], 3));
    }

    /// Composites the current layer.
    @Override
    public void popLayer() {
        int i = add(END);
        int depth = 0;
        for (int j = i - 1; j >= 0; j--) {
            if (kind[j] == END) depth++;
            if (kind[j] == LAYER && depth-- == 0) {
                first[i] = j;
                if (inset[j]) popClip();
                return;
            }
        }
        throw new IllegalStateException("Unmatched layer");
    }

    /// Fills a rectangle.
    @Override
    public void fillRect(float x, float y, float width, float height, Brush brush) {
        fillRoundedRect(x, y, width, height, 0, 0, 0, 0, brush);
    }

    /// Fills a normalized rounded rectangle.
    @Override
    public void fillRoundedRect(float x, float y, float width, float height, float tl, float tr, float br,
                float bl, Brush brush) {
        color(box(BOX, x, y, width, height, tl, tr, br, bl, 0, 0), brush);
    }

    /// Strokes a rounded border centered on the outline.
    @Override
    public void strokeRoundedRect(float x, float y, float width, float height, float tl, float tr, float br,
                float bl, float strokeWidth, Brush brush) {
        color(box(BOX, x, y, width, height, tl, tr, br, bl, strokeWidth, strokeWidth/2), brush);
    }

    /// Draws a box shadow.
    @Override
    public void drawShadow(float x, float y, float width, float height, float tl, float tr, float br,
                float bl, float offsetX, float offsetY, float blurRadius, float spreadRadius,
                Color color, boolean inset) {
        double pad = inset ? 0 : Math.max(Math.abs(offsetX), Math.abs(offsetY))
                + Math.max(0, spreadRadius) + Math.ceil(2*blurRadius);
        int i = box(SHADOW, x, y, width, height, tl, tr, br, bl, 0, pad);
        ox[i] = offsetX;
        oy[i] = offsetY;
        blur[i] = blurRadius;
        spread[i] = spreadRadius;
        this.inset[i] = inset;
        color(i, color);
    }

    /// Fills path interiors.
    @Override
    public void fillPath(Path path, FillRule fillRule, Brush brush) {
        int i = command(VECTOR);
        start();
        path.forEach(flat);
        finish(i, fillRule);
        color(i, brush);
    }

    /// Strokes the path.
    @Override
    public void strokePath(Path path, Stroke stroke, Brush brush) {
        int i = command(VECTOR);
        start();
        expander.expandInto(path, stroke, (float) (0.05 / Math.max(1, stretch())), flat);
        finish(i, FillRule.NON_ZERO);
        color(i, brush);
    }

    /// Draws an image. Missing source coordinates are zero.
    @Override
    public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH,
                boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                ImageSampling sampling, float opacity) {
        @Nullable ImageView view = resources.images().resolve(imageId);
        if (view == null || dstW <= 0 || dstH <= 0 || (hasSourceRect && (srcW <= 0 || srcH <= 0))) return;
        int i = box(IMAGE, dstX, dstY, dstW, dstH, 0, 0, 0, 0, 0, 0);
        image[i] = view;
        sx[i] = hasSourceRect ? srcX : 0;
        sy[i] = hasSourceRect ? srcY : 0;
        sw[i] = hasSourceRect ? srcW : view.width();
        sh[i] = hasSourceRect ? srcH : view.height();
        this.sampling[i] = sampling;
        this.opacity[i] = opacity;
    }

    /// Draws positioned glyphs at a local origin.
    @Override
    public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {
        for (int j = 0; j < run.glyphCount(); j++) {
            double px = (double) x + run.xOffset(j), py = (double) y + run.yOffset(j);
            int i = command(VECTOR);
            if (run.orientation() == GlyphOrientation.HORIZONTAL_0) push(1, 0, px, 0, 1, py);
            else push(0, -1, px, 1, 0, py);
            start();
            boolean found = resources.glyphs().emitOutline(run.fontId(), run.glyphId(j), run.fontSize(), flat);
            popTransform();
            if (found) {
                finish(i, FillRule.NON_ZERO);
                color(i, brush);
            } else {
                flat.finish();
                count--;
            }
        }
    }

    /// References an immutable child fragment.
    @Override
    public void drawDisplayList(DisplayList child) {
        child.replayFlattened(this);
    }
}
