package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.render.cpu.internal.sdf.SDF;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.GlyphBlueZones;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.RasterCachePolicy;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.TriangleMesh;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.geometry.LineSegmentSink;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.geometry.StrokeExpander;
import org.glavo.oruto.scene.strips.GlyphOutlineStrategy;
import org.glavo.oruto.scene.strips.LineBuffer;
import org.glavo.oruto.scene.strips.StripRasterizer;
import org.glavo.oruto.scene.strips.StrokeCoverageCache;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.SceneNode;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Flattens a scene into ordered device-space commands and shared strip ranges.
@NotNullByDefault
final class Commands extends CommandTable {
    /// Borrows a sample for planning and rasterization.
    void usePose(@Nullable EvaluatedPose sample) {
        setPose(sample);
    }

    /// Device target dimensions.
    int width, height;
    /// Physical pixels that may contribute to the output, including complete dirty tiles.
    private int workL, workT, workR, workB;
    /// True while measuring backdrop dependencies without preparing draw operands.
    private boolean planning;
    /// Custom glyph artwork may affect pixels beyond recorded run or fragment bounds.
    private boolean localGlyphs;
    /// Enclosing device bounds, four integers per clip. Disabled for backdrop dependencies.
    private int[] workStack = new int[64];
    /// Next saved clip offset, or -1 when sources can be sampled from outside the clip.
    private int workDepth;
    /// Current frame services.
    private SceneRenderResources resources = SceneRenderResources.EMPTY;
    /// Flattening destination.
    private final LineBuffer lines = new LineBuffer();
    /// The resolver observes the original baseline even when rendering in a local grid.
    private float deviceBaseline, localBaseline;
    /// Translates the resolver's adjustments into the local grid for vertical hinting.
    private final GlyphBlueZones localZones = (baseline, xHeight, capHeight) ->
            lines.beginHinting(localBaseline + (baseline - deviceBaseline), xHeight, capHeight);
    /// Shared analytic strips for all paths in this frame.
    final StripRasterizer strips = new StripRasterizer();
    /// Lazily retained immutable path coverage.
    private @Nullable PathCache paths;
    /// Translation-aware coverage for strokes exceeding the small-path retention budget.
    private final StrokeCoverageCache denseStrokes = new StrokeCoverageCache(lines);
    /// Positioned glyphs and reusable coverage for stable outline providers.
    @Nullable GlyphMasks glyphs;
    /// True when the active font catalog opts in to reuse.
    private boolean cacheGlyphs;
    /// Requested grid-fitting mode for upright glyphs.
    GlyphHintingMode hinting = GlyphHintingMode.NONE;
    /// Physical channel layout for this frame, disabled for transparent clears.
    SubpixelLayout order = SubpixelLayout.NONE;
    /// Active target color space for cache eligibility checks.
    private ColorSpace targetColorSpace = ColorSpace.SRGB;
    /// Active color-management policy for cache eligibility checks.
    private ColorManagementPolicy colorPolicy = ColorManagementPolicy.MANAGED;
    /// Configured budget for the optional static subtree raster cache (`0` disables caching).
    long rasterCacheBudgetBytes = StaticSubtreeCache.DEFAULT_BUDGET_BYTES;
    /// Lazily allocated cache created only when a `STATIC_SUBTREE` layer is encountered.
    @Nullable StaticSubtreeCache rasterCache;
    /// Root scale used for the text rendering thresholds.
    private float displayScale;
    /// Isolated layers require scalar glyph coverage.
    private int isolation;
    /// Curve workspace.
    private final PathFlattener flat = new PathFlattener();
    /// Stroke workspace.
    private final StrokeExpander expander = new StrokeExpander();

    /// Physical position, UV and premultiplied color per triangle vertex.
    float[] vertices = new float[0];
    /// Live vertex count in {@link #vertices} (8 floats per vertex).
    private int vertexCount;
    /// Command, three vertex offsets and four half-open bounds per triangle.
    int[] faces = new int[0];
    /// Size of the live triangle prefix in integers.
    private int faceSize;
    /// A small destination may still need to read a large area of source pixels.
    boolean largeReduction;
    /// Active layer command indices for O(1) push/pop pairing.
    private int[] layerStack = new int[16];
    /// Current depth in {@link #layerStack}.
    private int layerDepth;
    /// Physical rectangles (`x0, y0, x1, y1`) where assigned hardware underlays require `alpha = 0` punch-through.
    int[] holeCoords = new int[0];
    /// Number of active underlay hole-punch rectangles in {@link #holeCoords}.
    int holeCount;
    /// Bitmask/flags tracking which configured hole rectangles were matched by an external surface command.
    boolean[] holeMatched = new boolean[0];

    /// Updates the physical underlay hole-punch rectangles for subsequent frames without steady-state allocation.
    void setUnderlayHolePunchRects(java.util.List<IntRect> rects) {
        int count = rects.size();
        if (count == 0) {
            holeCount = 0;
            return;
        }
        if (holeCoords.length < count * 4) {
            holeCoords = new int[count * 4];
        }
        if (holeMatched.length < count) {
            holeMatched = new boolean[count];
        }
        int out = 0;
        for (int i = 0; i < count; i++) {
            var r = rects.get(i);
            if (r.isEmpty()) continue;
            holeCoords[out * 4] = r.x();
            holeCoords[out * 4 + 1] = r.y();
            holeCoords[out * 4 + 2] = r.right();
            holeCoords[out * 4 + 3] = r.bottom();
            holeMatched[out] = false;
            out++;
        }
        holeCount = out;
    }

    /// Resets per-frame hole-match tracking before flattening a scene.
    void resetHoleMatches() {
        for (int i = 0; i < holeCount; i++) {
            holeMatched[i] = false;
        }
    }

    /// Appends a physical position, texture coordinate and premultiplied linear color.
    private void vertex(TriangleMesh mesh, int id) {
        int p = vertexCount * 8;
        float x = mesh.x(id), y = mesh.y(id);
        vertices[p] = (float) (matrix[m] * x + matrix[m + 1] * y + matrix[m + 2]);
        vertices[p + 1] = (float) (matrix[m + 3] * x + matrix[m + 4] * y + matrix[m + 5]);
        vertices[p + 2] = mesh.u(id);
        vertices[p + 3] = mesh.v(id);
        int rgba = mesh.rgba8(id);
        float alpha = (rgba >>> 24) / 255f;
        for (int c = 0; c < 3; c++) vertices[p + 4 + c] = Color.srgb8ToLinear((rgba >>> (c * 8)) & 255) * alpha;
        vertices[p + 7] = alpha;
        vertexCount++;
    }

    /// Shares transformed vertices within an indexed draw and skips unused sparse input ranges.
    @Override public void drawTriangleMesh(TriangleMesh mesh) {
        if (!visible(mesh.bounds(), 0, 0, 0)) return;
        @Nullable var source = mesh.textureId() == null ? null : resources.images().resolve(mesh.textureId());
        if (mesh.textureId() != null && source == null) return;
        int n = mesh.triangleCount() * 3, base = vertexCount;
        int size = Math.multiplyExact(Math.addExact(vertexCount, Math.min(n, mesh.vertexCount())), 8);
        if (vertices.length < size) vertices = Arrays.copyOf(vertices, Math.max(size, vertices.length * 2));
        int end = Math.addExact(faceSize, Math.multiplyExact(mesh.triangleCount(), 8));
        if (faces.length < end) faces = Arrays.copyOf(faces, Math.max(end, faces.length * 2));
        boolean indexed = mesh.vertexCount() <= n;
        if (indexed) {
            for (int j = 0; j < mesh.vertexCount(); j++) vertex(mesh, j);
        }
        int i = command(MESH);
        first[i] = faceSize;
        last[i] = end;
        if (source == null) payload[i] = -1;
        else texture(i, source, mesh.sampling(), 0, 0, source.width(), source.height());
        opacity[i] = mesh.opacity();
        mode[i] = mesh.blendMode();
        left[i] = width;
        top[i] = height;
        right[i] = bottom[i] = 0;
        for (int j = 0; j < n; j += 3) {
            int l = width, r = 0, a = height, b = 0;
            faces[faceSize++] = i;
            for (int k = 0; k < 3; k++) {
                int id = mesh.index(j + k);
                int p = (indexed ? base + id : vertexCount) * 8;
                if (!indexed) vertex(mesh, id);
                faces[faceSize++] = p;
                float px = vertices[p], py = vertices[p + 1];
                l = Math.min(l, (int) Math.floor(px));
                a = Math.min(a, (int) Math.floor(py));
                r = Math.max(r, (int) Math.ceil(px));
                b = Math.max(b, (int) Math.ceil(py));
            }
            faces[faceSize++] = l;
            faces[faceSize++] = a;
            faces[faceSize++] = r;
            faces[faceSize++] = b;
            left[i] = Math.min(left[i], l);
            top[i] = Math.min(top[i], a);
            right[i] = Math.max(right[i], r);
            bottom[i] = Math.max(bottom[i], b);
        }
    }

    /// Reserves neighboring samples for the entire lens footprint.
    @Override public void drawOpticalGlass(RoundedRect bounds, OpticalGlassSpec spec) {
        var r = bounds.bounds();
        var radii = bounds.normalizedRadii();
        int i = box(GLASS, r.x(), r.y(), r.width(), r.height(), radii.topLeft(), radii.topRight(),
                radii.bottomRight(), radii.bottomLeft(), 0, 1);
        float blur = spec.blurRadius() * scale[i];
        float bend = spec.refractionStrength() * scale[i], dispersion = spec.dispersion() * scale[i];
        if (!planning) {
            color(i, spec.tint());
            effect(i, bend, dispersion, blur, Math.max(6, Math.min(w[i], h[i]) * 0.30f) * scale[i]);
            opacity[i] = spec.rimHighlight();
        }
        // Each fractional pass can reach one whole texel beyond its truncated radius.
        double reach = Math.ceil((double) bend + dispersion);
        if (blur > 0.05f) {
            if (blur > Blender.FULL_RES_BLUR_MAX_RADIUS) {
                reach += Blender.requiredBlurHalo(blur, true);
            } else {
                for (float weight : OpticalGlassSpec.glassBlurSchedule(blur))
                    reach += Math.ceil(blur * weight);
            }
        }
        radius[i] = (int) Math.min(Math.max(width, height), reach);
    }

    /// Starts a frame and returns whether all glyph artwork is bounded by its recorded runs.
    boolean begin(CPURenderTarget target, float factor, SceneRenderResources resources, boolean hasText) {
        return begin(target.width(), target.height(), target.colorSpace(), factor, resources, hasText);
    }

    /// Starts a logical frame without borrowing destination storage. Encoding happens at tile output.
    boolean begin(int width, int height, ColorSpace colorSpace, float factor, SceneRenderResources resources, boolean hasText) {
        return begin(width, height, colorSpace, ColorManagementPolicy.MANAGED, factor, resources, hasText);
    }

    /// Starts a logical frame with explicit color-management policy for static cache eligibility.
    boolean begin(int width, int height, ColorSpace colorSpace, ColorManagementPolicy policy,
                  float factor, SceneRenderResources resources, boolean hasText) {
        if (!(factor > 0) || !Float.isFinite(factor)) throw new IllegalArgumentException("Invalid scale");
        this.resources = resources;
        this.targetColorSpace = colorSpace;
        this.colorPolicy = policy;
        this.width = width;
        this.height = height;
        workL = workT = 0;
        workR = width;
        workB = height;
        localGlyphs = !hasText || !resources.colors().mayDrawOutsideRun();
        largeReduction = false;
        workDepth = -1;
        count = linearSize = effectSize = vertexCount = faceSize = layerDepth = 0;
        strips.reset();
        if (paths != null) paths.begin();
        gradients.begin();
        @Nullable Object key = hasText ? resources.glyphs().glyphCacheKey() : null;
        cacheGlyphs = key != null;
        if (key != null) {
            if (glyphs == null) glyphs = new GlyphMasks();
            glyphs.begin(key);
        }
        displayScale = factor;
        isolation = 0;
        resetTransform(factor);
        return localGlyphs;
    }

    /// Without backdrop reads, no draws beyond the selected tiles can affect them.
    void limit(TileBins bins) {
        workDepth = 0;
        workL = Math.min(width, bins.left * 32);
        workT = Math.min(height, bins.top * 32);
        workR = Math.min(width, bins.right * 32);
        workB = Math.min(height, bins.bottom * 32);
    }

    /// Collects only filters, layers and clips to bound the sources of a partial redraw.
    void limitBackdrop(SceneNode root, TileBins bins) {
        planning = true;
        try {
            visit(root);
        } finally {
            planning = false;
        }
        bins.plan(this);
        workL = (int) bins.backdrop.x0;
        workT = (int) bins.backdrop.y0;
        workR = (int) bins.backdrop.x1;
        workB = (int) bins.backdrop.y1;
        // An isolated filter may read beyond its parent clip. Keep clip tightening disabled.
        count = linearSize = 0;
    }

    /// Conservatively includes vector clips and transformed lenses without flattening their outlines.
    private void fullBounds(int i) {
        left[i] = top[i] = 0;
        right[i] = width;
        bottom[i] = height;
    }

    /// Saves the enclosing work rectangle, intersecting only conservative device bounds.
    private void intersect(int i) {
        if (workDepth < 0) return;
        if (workDepth == workStack.length) workStack = Arrays.copyOf(workStack, workDepth * 2);
        workStack[workDepth++] = workL;
        workStack[workDepth++] = workT;
        workStack[workDepth++] = workR;
        workStack[workDepth++] = workB;
        workL = Math.max(workL, left[i]);
        workT = Math.max(workT, top[i]);
        workR = Math.min(workR, right[i]);
        workB = Math.min(workB, bottom[i]);
    }

    /// The dependency pass only needs fragments that contain a lens or backdrop blur.
    @Override
    public boolean shouldReplay(DisplayList child) {
        if (workDepth < 0 && (child.hasUnboundedLens() || !child.lensArea().isEmpty())) return true;
        return !planning && super.shouldReplay(child);
    }

    /// Recorded bounds include all finite writes except custom, dynamically resolved artwork.
    @Override
    protected boolean visible(float x, float y, float width, float height) {
        return planning || !localGlyphs || visible(x, y, width, height, 0);
    }

    /// Tests local control bounds after stroke expansion and baseline translation.
    private boolean visible(Rect r, double x, double y, double pad) {
        return visible(r.x() + x, r.y() + y, r.width(), r.height(), pad);
    }

    /// Accounts for the LCD fringe, grid fitting and rounding at clip boundaries.
    private boolean visible(double x, double y, double w, double h, double pad) {
        if (planning || workL >= workR || workT >= workB) return false;
        double cx = x + w * 0.5, cy = y + h * 0.5;
        double hw = w * 0.5 + pad, hh = h * 0.5 + pad;
        double mid = matrix[m] * cx + matrix[m+1] * cy + matrix[m+2];
        double half = Math.abs(matrix[m]) * hw + Math.abs(matrix[m+1]) * hh + 2;
        if (mid + half <= workL || mid - half >= workR) return false;
        mid = matrix[m+3] * cx + matrix[m+4] * cy + matrix[m+5];
        half = Math.abs(matrix[m+3]) * hw + Math.abs(matrix[m+4]) * hh + 2;
        return !(mid + half <= workT || mid - half >= workB);
    }

    /// Drops borrowed frame resources.
    void release() {
        resources = SceneRenderResources.EMPTY;
        Arrays.fill(image, 0, imageCount, null);
        imageCount = 0;
        releasePaints();
    }

    /// Stores the inverse local mapping for paint and image sampling.
    private int command(int tag) {
        int i = add(tag);
        glyphSize[i] = 0;
        resolvedLcd[i] = false;
        inverse(i);
        return i;
    }

    /// Clip and lens bounds participate in damage propagation outside the tentative work window.
    private boolean fullWindow(int i) {
        return glyphSize[i] > 0 || (workDepth < 0 && (kind(i) == CLIP || kind(i) == GLASS));
    }

    /// Starts device-space path collection.
    private void start(int i) {
        start(i, lines);
    }

    /// Observes unclipped stroke edges when populating a translated coverage entry.
    private void start(int i, LineSegmentSink sink) {
        if (fullWindow(i)) lines.reset(0, 0, width, height);
        else lines.reset(workL, workT, workR, workB);
        flat.begin(matrix[m], matrix[m+1], matrix[m+2], matrix[m+3], matrix[m+4], matrix[m+5],
                0.003f, true, sink);
    }

    /// Publishes a range and derives its work bounds from emitted strips.
    private void finish(int i, FillRule rule) {
        finish(i, rule, false);
    }

    /// Resolves device glyphs before the sparse fallback can oversample their edges.
    private void finish(int i, FillRule rule, boolean deviceGlyph) {
        flat.finish();
        first[i] = strips.size();
        if (deviceGlyph && strips.appendHintedGlyph(lines, has(i, LCD), flat.oversampledGlyph())) resolvedLcd[i] = has(i, LCD);
        else if (glyphSize[i] > 0) strips.appendGlyph(lines, has(i, LCD));
        else strips.append(lines, rule);
        stripBounds(i);
    }

    /// Computes conservative device bounds for the newly appended range.
    private void stripBounds(int i) {
        last[i] = strips.size();
        left[i] = width;
        top[i] = height;
        right[i] = bottom[i] = 0;
        for (int k = first[i]; k < last[i]; k++) {
            left[i] = Math.min(left[i], has(i, LCD) ? (strips.left(k) - 1) / 3 : strips.left(k));
            right[i] = Math.max(right[i], has(i, LCD) ? (strips.right(k) + 3) / 3 : strips.right(k));
            top[i] = Math.min(top[i], strips.top(k));
            bottom[i] = Math.max(bottom[i], strips.top(k) + 4);
        }
    }

    /// Selects the retained or transient strip storage for the current command.
    StripRasterizer coverageSource(int i) {
        return has(i, RETAINED) ? Objects.requireNonNull(paths).stored : strips;
    }

    /// Resolves path geometry independently of its brush or use as a clip.
    private void path(int i, Path path, @Nullable Stroke stroke, FillRule rule) {
        boolean full = fullWindow(i);
        int l = full ? 0 : workL, t = full ? 0 : workT;
        int r = full ? width : workR, b = full ? height : workB;
        boolean dense = stroke != null && path.verbCount() > PathCache.MAX_VERBS && StrokeCoverageCache.accepts(path, stroke);
        if (dense) {
            first[i] = strips.size();
            if (denseStrokes.restore(path, stroke, matrix, m, l, t, r, b, strips)) {
                stripBounds(i);
                return;
            }
            start(i, denseStrokes.observe(l, t, r, b));
        } else {
            if (paths == null) paths = new PathCache();
            if (paths.restore(path, stroke, rule, matrix, m, l, t, r, b, this, i)) return;
            start(i);
        }
        if (stroke == null) path.forEach(flat);
        else {
            lines.enableAdaptiveSweep(path.verbCount());
            expander.expandInto(path, stroke, (float) (0.05 / Math.max(1, stretch())), flat);
        }
        finish(i, rule);
        if (dense) denseStrokes.store(path, stroke, matrix, m, strips, first[i]);
        else paths.store(path, stroke, rule, matrix, m, l, t, r, b, this, i);
    }

    /// A convex box contains a tile intersection if it contains all four corners.
    boolean interior(int i, int l, int top, int r, int bottom) {
        double u = xx(i)*l+tx[i]-x[i], v = yy(i)*top+ty[i]-y[i];
        double s = xx(i)*r+tx[i]-x[i], z = yy(i)*bottom+ty[i]-y[i];
        double pad = border[i] == 0 ? 0 : border[i]/2 + 0.5/scale[i];
        return inside(i, u, v, pad) && inside(i, s, v, pad) && inside(i, u, z, pad) && inside(i, s, z, pad);
    }

    /// Tests the interior excluding any stroked boundary.
    private boolean inside(int i, double u, double v, double pad) {
        return SDF.distance(u, v, w[i], h[i], tl[i], tr[i], br[i], bl[i]) <= -pad;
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
        if (u + v + s + z > 0) mark(i, ROUNDED);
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
        boolean nonUniform = Math.abs(Math.abs(matrix[m]) - Math.abs(matrix[m + 4]))
                > 1e-5 * Math.max(Math.abs(matrix[m]), Math.abs(matrix[m + 4]));
        if (matrix[m + 1] != 0 || matrix[m + 3] != 0 || (stroke > 0 && nonUniform)) {
            if (planning) {
                fullBounds(i);
                return i;
            }
            int l = left[i], t = top[i], r = right[i], bot = bottom[i];
            start(i);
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
        intersect(box(CLIP, x, y, width, height, tl, tr, br, bl, 0, 0));
    }

    /// Intersects with a filled path.
    @Override
    public void pushPathClip(Path path, FillRule fillRule) {
        int i = command(CLIP);
        if (planning) {
            fullBounds(i);
        } else if (workDepth < 0 || visible(path.controlBounds(), 0, 0, 0)) {
            path(i, path, null, fillRule);
        } else {
            left[i] = top[i] = right[i] = bottom[i] = 0;
            first[i] = last[i] = 0;
        }
        intersect(i);
    }

    /// Restores the enclosing clip.
    @Override
    public void popClip() {
        add(UNCLIP);
        if (workDepth >= 0) {
            workB = workStack[--workDepth];
            workR = workStack[--workDepth];
            workT = workStack[--workDepth];
            workL = workStack[--workDepth];
        }
    }

    /// Begins isolated composition. Missing bounds have zero coordinates.
    @Override
    public void pushLayer(float opacity, BlendMode blendMode, boolean hasBounds, float bx, float by,
                float bw, float bh, float backdropBlurRadius) {
        if (hasBounds) pushRectClip(bx, by, bw, bh);
        isolation++;
        int i = add(LAYER);
        this.opacity[i] = opacity;
        mode[i] = blendMode;
        if (hasBounds) mark(i, INSET);
        int r = (int) Math.ceil(backdropBlurRadius * stretch() / (3 * Math.sqrt(2)));
        int limit = Math.max(width, height);
        radius[i] = Math.clamp(r, 0, limit);
        if (layerDepth == layerStack.length) layerStack = Arrays.copyOf(layerStack, layerDepth * 2);
        layerStack[layerDepth++] = i;
    }

    /// Composites the current layer.
    @Override
    public void popLayer() {
        if (layerDepth == 0) throw new IllegalStateException("Unmatched layer");
        isolation--;
        int i = add(END);
        int j = layerStack[--layerDepth];
        first[i] = j;
        last[j] = i;
        if (has(j, INSET)) popClip();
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
        if (!visible(x, y, width, height, 0)) return;
        color(box(BOX, x, y, width, height, tl, tr, br, bl, 0, 0), brush);
    }

    /// Strokes a rounded border centered on the outline.
    @Override
    public void strokeRoundedRect(float x, float y, float width, float height, float tl, float tr, float br,
                float bl, float strokeWidth, Brush brush) {
        if (!visible(x, y, width, height, strokeWidth / 2)) return;
        color(box(BOX, x, y, width, height, tl, tr, br, bl, strokeWidth, strokeWidth/2), brush);
    }

    /// Draws a box shadow.
    @Override
    public void drawShadow(float x, float y, float width, float height, float tl, float tr, float br,
                float bl, float offsetX, float offsetY, float blurRadius, float spreadRadius,
                Color color, boolean inset) {
        double pad = inset ? 0 : Math.max(Math.abs(offsetX), Math.abs(offsetY))
                + Math.max(0, spreadRadius) + Math.ceil(2*blurRadius);
        if (!visible(x, y, width, height, pad)) return;
        int i = box(SHADOW, x, y, width, height, tl, tr, br, bl, 0, pad);
        effect(i, offsetX, offsetY, blurRadius, spreadRadius);
        if (inset) mark(i, INSET);
        color(i, color);
    }

    /// Fills path interiors.
    @Override
    public void fillPath(Path path, FillRule fillRule, Brush brush) {
        if (!visible(path.controlBounds(), 0, 0, 0)) return;
        int i = command(VECTOR);
        path(i, path, null, fillRule);
        color(i, brush);
    }

    /// Strokes the path.
    @Override
    public void strokePath(Path path, Stroke stroke, Brush brush) {
        if (!visible(path.controlBounds(), 0, 0, stroke.conservativeOutset())) return;
        int i = command(VECTOR);
        path(i, path, stroke, FillRule.NON_ZERO);
        color(i, brush);
    }

    /// Draws an image. Missing source coordinates are zero.
    @Override
    public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH,
                boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                ImageSampling sampling, float opacity) {
        if (!visible(dstX, dstY, dstW, dstH, 0)) return;
        image(resources.images().resolve(imageId), dstX, dstY, dstW, dstH, hasSourceRect,
                srcX, srcY, srcW, srcH, sampling, opacity);
    }

    /// Replays a cached static subtree bitmap when guardrails allow, skipping child traversal.
    @Override protected boolean tryReplayCachedLayer(LayerNode node) {
        if (planning || rasterCacheBudgetBytes <= 0L
                || node.spec().cachePolicy() != RasterCachePolicy.STATIC_SUBTREE) {
            return false;
        }
        StaticSubtreeCache cache = rasterCache;
        if (cache == null) {
            cache = new StaticSubtreeCache();
            cache.setBudgetBytes(rasterCacheBudgetBytes);
            cache.beginFrame();
            rasterCache = cache;
        }
        @Nullable var hit = cache.tryResolve(
                node, pose,
                matrix[m], matrix[m + 1], matrix[m + 2], matrix[m + 3], matrix[m + 4], matrix[m + 5],
                workL, workT, workR, workB,
                targetColorSpace, colorPolicy, hinting, resources, planning);
        if (hit == null) {
            return false;
        }
        image(hit.image(), hit.dstLocalX(), hit.dstLocalY(), hit.dstLocalW(), hit.dstLocalH(),
                false, 0f, 0f, 0f, 0f, ImageSampling.NEAREST, effectiveOpacity(node));
        return true;
    }

    /// Uses ordinary image filtering and clip coverage, or punches a transparent underlay hole when promoted.
    @Override public void drawExternalSurface(ExternalSurfaceId id, long revision, Rect destination,
                             ImageSampling sampling, float opacity) {
        if (!visible(destination, 0, 0, 0)) return;
        if (holeCount > 0 && !planning) {
            int match = matchHole(destination);
            if (match >= 0) {
                emitHoleClear(match);
                return;
            }
        }
        image(resources.externals().resolve(id), destination.x(), destination.y(), destination.width(),
                destination.height(), false, 0, 0, 0, 0, sampling, opacity);
    }

    /// Finds an active underlay hole matching the mapped physical bounds of {@code destination}.
    private int matchHole(Rect destination) {
        double lx0 = destination.x(), ly0 = destination.y(), lx1 = destination.maxX(), ly1 = destination.maxY();
        double m00 = matrix[m], m01 = matrix[m + 1], m02 = matrix[m + 2];
        double m10 = matrix[m + 3], m11 = matrix[m + 4], m12 = matrix[m + 5];
        double ax = m00 * lx0 + m01 * ly0 + m02, ay = m10 * lx0 + m11 * ly0 + m12;
        double bx = m00 * lx1 + m01 * ly0 + m02, by = m10 * lx1 + m11 * ly0 + m12;
        double cx = m00 * lx0 + m01 * ly1 + m02, cy = m10 * lx0 + m11 * ly1 + m12;
        double dx = m00 * lx1 + m01 * ly1 + m02, dy = m10 * lx1 + m11 * ly1 + m12;
        int x0 = (int) Math.round(Math.min(Math.min(ax, bx), Math.min(cx, dx)));
        int y0 = (int) Math.round(Math.min(Math.min(ay, by), Math.min(cy, dy)));
        int x1 = (int) Math.round(Math.max(Math.max(ax, bx), Math.max(cx, dx)));
        int y1 = (int) Math.round(Math.max(Math.max(ay, by), Math.max(cy, dy)));
        for (int i = 0; i < holeCount; i++) {
            int o = i * 4;
            int hx0 = holeCoords[o], hy0 = holeCoords[o + 1], hx1 = holeCoords[o + 2], hy1 = holeCoords[o + 3];
            if (x0 < hx1 && x1 > hx0 && y0 < hy1 && y1 > hy0
                    && Math.abs(x0 - hx0) <= 2 && Math.abs(y0 - hy0) <= 2
                    && Math.abs(x1 - hx1) <= 2 && Math.abs(y1 - hy1) <= 2) {
                holeMatched[i] = true;
                return i;
            }
        }
        return -1;
    }

    /// Emits a `CLEAR` punch-through command over the exact physical underlay hole rectangle.
    private void emitHoleClear(int holeIndex) {
        int o = holeIndex * 4;
        int x0 = Math.max(0, holeCoords[o]);
        int y0 = Math.max(0, holeCoords[o + 1]);
        int x1 = Math.min(width, holeCoords[o + 2]);
        int y1 = Math.min(height, holeCoords[o + 3]);
        if (x0 >= x1 || y0 >= y1) return;
        int i = add(HOLE_CLEAR);
        left[i] = x0;
        top[i] = y0;
        right[i] = x1;
        bottom[i] = y1;
        first[i] = -1;
        scale[i] = 1f;
        opacity[i] = 1f;
    }

    /// Queues borrowed rows for rasterization.
    private void image(@Nullable SceneImageView view, float dstX, float dstY, float dstW, float dstH,
                       boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                       ImageSampling sampling, float opacity) {
        if (view == null || dstW <= 0 || dstH <= 0 || (hasSourceRect && (srcW <= 0 || srcH <= 0))) return;
        int i = box(IMAGE, dstX, dstY, dstW, dstH, 0, 0, 0, 0, 0, 0);
        if (hasSourceRect) texture(i, view, sampling, srcX, srcY, srcW, srcH);
        else texture(i, view, sampling, 0, 0, view.width(), view.height());
        if (sampling == ImageSampling.BICUBIC) {
            double pixels = hasSourceRect ? (double) srcW * srcH : (double) view.width() * view.height();
            double area = (double) dstW * dstH * scale[i] * scale[i];
            largeReduction |= pixels >= 65536 && pixels >= area * 4;
        }
        this.opacity[i] = opacity;
    }

    /// Draws positioned glyphs at a local origin.
    @Override
    public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {
        if (planning || (localGlyphs && !visible(run.bounds(), x, y, 0))) return;
        float size = glyphSize(run);
        boolean upright = matrix[m] > 0 && matrix[m+4] > 0 && matrix[m+1] == 0 && matrix[m+3] == 0
                && run.orientation() == GlyphOrientation.HORIZONTAL_0;
        boolean subpixel = upright && isolation == 0 && brush instanceof SolidBrush
                && GlyphOutlineStrategy.supportsLCD(run, order, displayScale, size);
        var strategy = upright
                ? GlyphOutlineStrategy.resolve(hinting, subpixel ? order : SubpixelLayout.NONE, displayScale, size)
                        .forFace(resources.glyphs(), run, size,
                                Math.abs(matrix[m] - matrix[m+4]) <= 1e-4, matrix[m] == matrix[m+4])
                : GlyphOutlineStrategy.DESIGN;
        boolean deviceFit = strategy.deviceFit();
        boolean physical = strategy.physical();
        boolean local = upright && run.fontSize() * Math.max(matrix[m], matrix[m+4]) <= 64;
        @Nullable GlyphMasks cache = cacheGlyphs && local ? glyphs : null;
        int batch = -1;
        for (int j = 0; j < run.glyphCount(); j++) {
            double px = (double) x + run.xOffset(j), py = (double) y + run.yOffset(j);
            if (paintGlyph(resources.colors(), run, j, brush, px, py)) {
                batch = -1;
                continue;
            }
            if (cache != null) {
                double tx = matrix[m] * px + matrix[m+2], ty = matrix[m+4] * py + matrix[m+5];
                if (Math.abs(tx) < Integer.MAX_VALUE / 2 && Math.abs(ty) < Integer.MAX_VALUE / 2) {
                    int ix = (int) Math.floor(tx), iy = deviceFit ? (int) Math.round(ty) : (int) Math.floor(ty);
                    @Nullable var mask = cache.lookup(resources.glyphs(), run, j, matrix[m], matrix[m+4],
                            tx - ix, deviceFit ? 0 : ty - iy, size, strategy, subpixel);
                    if (mask != null) {
                        int l = ix + mask.dx, a = iy + mask.dy, r = l + mask.width, b = a + mask.height;
                        if (mask.width == 0 || l >= workR || r <= workL || a >= workB || b <= workT) continue;
                        // At viewport edges retain the ordinary pre-filter clipping order.
                        if (l >= 0 && a >= 0 && r <= width && b <= height) {
                            if (mask == cache.pending) {
                                batch = -1;
                                int i = command(VECTOR);
                                glyphSize[i] = size;
                                if (subpixel) mark(i, LCD);
                                first[i] = strips.size();
                                cache.copyPending(strips, ix, iy);
                                resolvedLcd[i] = subpixel && mask.resolved;
                                stripBounds(i);
                                color(i, brush);
                                continue;
                            }
                            // Bound per-tile scans even for long, nonmonotone or multi-line runs.
                            if (batch < 0 || cache.count - first[batch] >= 32) {
                                batch = command(GLYPHS);
                                first[batch] = cache.count;
                                left[batch] = width;
                                top[batch] = height;
                                right[batch] = bottom[batch] = 0;
                                glyphSize[batch] = size;
                                if (subpixel) mark(batch, LCD);
                                color(batch, brush);
                            }
                            cache.append(mask, l, a);
                            last[batch] = cache.count;
                            left[batch] = Math.min(left[batch], l);
                            top[batch] = Math.min(top[batch], a);
                            right[batch] = Math.max(right[batch], r);
                            bottom[batch] = Math.max(bottom[batch], b);
                            continue;
                        }
                    }
                }
            }
            batch = -1;
            int i = command(VECTOR);
            glyphSize[i] = size;
            pushGlyph(run, px, py);
            if (subpixel) mark(i, LCD);
            double gx = matrix[m+2], gy = matrix[m+5];
            if (deviceFit) gy = Math.round(gy);
            int origin = GlyphMasks.ORIGIN;
            if (local && gx >= -origin && gx <= width + (double) origin
                    && gy >= -origin && gy <= height + (double) origin && height <= Integer.MAX_VALUE - 2 * origin) {
                // Match cached outlines down to the float rounding of fractional device coordinates.
                int dx = (int) Math.floor(gx) - origin, dy = (int) Math.floor(gy) - origin;
                lines.reset(-dx, -dy, width - dx, height - dy);
                flat.begin(physical ? 1 : matrix[m], 0, gx - dx, 0, physical ? 1 : matrix[m+4], gy - dy,
                        0.003f, true, lines);
                if (strategy == GlyphOutlineStrategy.AUTO) {
                    deviceBaseline = (float) gy;
                    localBaseline = (float) (gy - dy);
                    resources.glyphs().beginHinting(run.fontId(), size, deviceBaseline, localZones);
                }
            } else if (physical) {
                lines.reset(0, 0, width, height);
                flat.begin(1, 0, gx, 0, 1, gy, 0.003f, true, lines);
            } else {
                start(i);
                if (strategy == GlyphOutlineStrategy.AUTO) {
                    resources.glyphs().beginHinting(run.fontId(), size, (float) gy, lines);
                }
            }
            boolean found = strategy.emit(resources.glyphs(), run, j, size, flat, subpixel);
            popTransform();
            if (found) {
                finish(i, FillRule.NON_ZERO, physical);
                color(i, brush);
            } else {
                flat.finish();
                count--;
            }
        }
    }
}
