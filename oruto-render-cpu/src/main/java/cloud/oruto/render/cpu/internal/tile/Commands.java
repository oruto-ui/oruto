package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.resource.GlyphRun;
import cloud.oruto.base.resource.ImageResourceId;
import cloud.oruto.render.cpu.CpuRenderTarget;
import cloud.oruto.render.cpu.ImageView;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.scene.strips.LineBuffer;
import cloud.oruto.scene.strips.StripRasterizer;
import cloud.oruto.scene.BlendMode;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.FillRule;
import cloud.oruto.scene.ImageSampling;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.geometry.PathFlattener;
import cloud.oruto.scene.geometry.StrokeExpander;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Flattens a scene into ordered device-space commands and shared strip ranges.
@NotNullByDefault
final class Commands extends CommandTable {
    /// Device target dimensions and maximum backdrop dependency.
    int width, height, halo;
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
        count = halo = 0;
        strips.reset();
        resetTransform(factor);
    }

    /// Drops borrowed frame resources.
    void release() {
        resources = RenderResources.EMPTY;
        Arrays.fill(image, 0, count, null);
    }

    /// Stores the inverse local mapping for paint and image sampling.
    private int command(int tag) {
        int i = add(tag);
        glyphSize[i] = 0;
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

    /// Appends one edge of a rounded shape.
    private void contour(int i, float pad) {
        contour(flat, x[i], y[i], w[i], h[i], tl[i], tr[i], br[i], bl[i], pad);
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
            if (paintGlyph(resources.colors(), run, j, brush, px, py)) continue;
            int i = command(VECTOR);
            glyphSize[i] = glyphSize(run);
            pushGlyph(run, px, py);
            start();
            boolean found = resources.glyphs().emitOutline(run.fontId(), run.glyphId(j), run.fontSize(), run.variations(), flat);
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
}
