package org.glavo.oruto.render.gpu;

import org.glavo.oruto.render.gpu.internal.*;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.geometry.*;
import org.glavo.oruto.scene.strips.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.spi.gpu.GPUBlendState.SRC_OVER_PREMULTIPLIED;
import static org.glavo.oruto.spi.gpu.GPUFilterMode.*;
import static org.glavo.oruto.spi.gpu.GPUPipelineKind.*;

/// Lowers shared traversal into hardware instances and ordered attachment passes.
@NotNullByDefault
final class SceneBatcher extends SceneTraversal {
    /// Transparent attachment initialization.
    private static final GPULoadOp CLEAR = GPULoadOp.clear(Color.TRANSPARENT);
    /// Coverage brush for isolation masks.
    private static final Brush WHITE = Brush.solid(Color.WHITE);
    /// Maps explicitly so changes in either enumeration cannot silently change blending.
    static GPUBlendState mapBlendMode(BlendMode mode) {
        return blend(mode);
    }

    /// Maps explicitly so changes in either enumeration cannot silently change blending.
    private static GPUBlendState blend(BlendMode mode) {
        return switch (mode) {
            case SRC_OVER -> SRC_OVER_PREMULTIPLIED;
            case SRC -> GPUBlendState.SRC;
            case CLEAR -> GPUBlendState.CLEAR;
            case DST_OVER -> GPUBlendState.DST_OVER;
            case SRC_IN -> GPUBlendState.SRC_IN;
            case DST_IN -> GPUBlendState.DST_IN;
            case SRC_OUT -> GPUBlendState.SRC_OUT;
            case DST_OUT -> GPUBlendState.DST_OUT;
            case SRC_ATOP -> GPUBlendState.SRC_ATOP;
            case PLUS -> GPUBlendState.PLUS;
            case MULTIPLY -> GPUBlendState.MULTIPLY;
            case SCREEN -> GPUBlendState.SCREEN;
            case OVERLAY -> GPUBlendState.OVERLAY;
            case DARKEN -> GPUBlendState.DARKEN;
            case LIGHTEN -> GPUBlendState.LIGHTEN;
        };
    }
    /// Submission state.
    final BatchStream stream;
    /// Frame paint cache.
    final PaintAtlas paint;
    /// Image pages shared across surfaces.
    final PagedAtlasCache atlas;
    /// Standalone streaming allocations.
    final ExternalTextureCache external;
    /// Isolated layer attachments.
    final OffscreenLayerPool pool;
    /// Nested clip/layer scope stack and offscreen attachment leasing helper.
    private final BatcherIsolationPool isolation = new BatcherIsolationPool();
    /// Glyph atlas miss rasterization, LCD packing, and quad batching helper.
    private final BatcherGlyphEmitter glyphEmitter = new BatcherGlyphEmitter();
    /// Borrowed frame callbacks.
    private GPURenderResources resources = GPURenderResources.EMPTY;
    /// Shared geometry workspaces.
    private final LineBuffer lines = new LineBuffer();
    /// All frame coverage in one upload.
    private final StripRasterizer strips = new StripRasterizer();
    /// Reusable Wang subdivision.
    private final PathFlattener flat = new PathFlattener();
    /// Stroke workspace.
    private final StrokeExpander strokes = new StrokeExpander();
    /// Paint-independent coverage for dense, retained outlines.
    private final StrokeCoverageCache strokeCache = new StrokeCoverageCache(lines);
    /// Full frame bounds.
    private int width, height;
    /// True when the current render pass actually recorded work (not skipped for empty damage).
    private boolean rendered;
    /// Cached full repaint operation.
    private GPULoadOp background = CLEAR;
    /// Unbounded retained layers and cached conservative child bounds.
    private @Nullable LayerNode[] layers = new LayerNode[16];
    /// Bounds for corresponding retained layers.
    private @Nullable Rect[] bounds = new Rect[16];
    /// Retained bounds cursor.
    private int layerCount;

    /// Allocates frame workspaces without creating GPU storage.
    SceneBatcher(PagedAtlasCache atlas) {
        this.atlas = atlas;
        external = new ExternalTextureCache(atlas);
        stream = new BatchStream(atlas.device, atlas.tracker);
        paint = new PaintAtlas(atlas.device);
        pool = new OffscreenLayerPool(atlas.device, atlas.tracker);
    }

    /// Records the scene in device coordinates, preserving pixels outside partial damage.
    long render(Scene scene, GPUTexture destination, GPURenderResources services, @Nullable Rect damage) {
        return render(scene, null, destination, services, damage);
    }

    /// Output color-management configuration controlling the optional RGBA16_FLOAT resolve pass.
    GPUColorConfig colorConfig = GPUColorConfig.DEFAULT;
    /// Format used by isolated intermediate layers and optical-glass snapshots in the active frame.
    private GPUTextureFormat activeLayerFormat = GPUTextureFormat.RGBA8_UNORM;
    /// Tracks whether the previous frame encountered wide-gamut or HDR images/external surfaces.
    private boolean hadWideOrHdrMedia;
    /// Tracks whether the current frame encountered wide-gamut or HDR images/external surfaces.
    private boolean sawWideOrHdrMedia;
    /// Tracks whether the current frame sampled an HDR or floating-point texture whose peak is unknown.
    private boolean sawHdrFloatMedia;

    /// Records a sampled scene.
    long render(Scene scene, @Nullable EvaluatedPose pose, GPUTexture destination, GPURenderResources services,
                @Nullable Rect damage) {
        boolean forceResolve = destination.format() == GPUTextureFormat.RGBA16_FLOAT
                || colorConfig.targetColorSpace() != DisplayColorSpace.SRGB
                || colorConfig.policy() != ColorManagementPolicy.MANAGED
                || colorConfig.sdrWhiteScale() != 1.0f
                || colorConfig.pqOutput()
                || scene.colorFlags() != 0
                || hadWideOrHdrMedia;
        long fence = renderPass(scene, pose, destination, services, damage, forceResolve);
        if (!forceResolve && sawWideOrHdrMedia) {
            // Re-record immediately so the very first frame containing wide-gamut/HDR media uses FP16 resolve.
            hadWideOrHdrMedia = true;
            fence = renderPass(scene, pose, destination, services, damage, true);
        } else if (damage == null && !sawWideOrHdrMedia) {
            hadWideOrHdrMedia = false;
        }
        return fence;
    }

    /// Encodes either the zero-extra-pass SDR fast path or the pooled RGBA16_FLOAT + OUTPUT_RESOLVE path.
    private long renderPass(Scene scene, @Nullable EvaluatedPose pose, GPUTexture destination,
                            GPURenderResources services, @Nullable Rect damage, boolean resolve) {
        setPose(pose);
        resources = services;
        displayScale = scene.scaleFactor();
        width = destination.width();
        height = destination.height();
        layerCount = 0;
        rendered = false;
        sawWideOrHdrMedia = false;
        sawHdrFloatMedia = false;
        strips.reset();
        paint.reset();
        resetTransform(scene.scaleFactor());
        stream.left = stream.top = 0;
        stream.right = width;
        stream.bottom = height;
        int dl = 0, dt = 0, dr = width, db = height;
        if (damage != null) {
            if (damage.isEmpty()) return stream.fence;
            intersect(damage.x(), damage.y(), damage.width(), damage.height());
            if (empty()) return stream.fence;
            dl = stream.left;
            dt = stream.top;
            dr = stream.right;
            db = stream.bottom;
        }
        Color clearColor = resolve ? scene.backgroundColor().toExtendedLinearSRGB() : scene.backgroundColor();
        activeLayerFormat = resolve ? GPUTextureFormat.RGBA16_FLOAT : GPUTextureFormat.RGBA8_UNORM;
        @Nullable GPUTexture intermediate = resolve ? pool.acquire(width, height, GPUTextureFormat.RGBA16_FLOAT) : null;
        GPUTexture renderTarget = intermediate != null ? intermediate : destination;
        opaqueTarget = scene.backgroundColor().alpha() == 1 ? renderTarget : null;
        isolation.beginFrame(renderTarget, width, height);
        if (damage != null) {
            stream.begin(renderTarget, resolve ? GPULoadOp.dontCare() : GPULoadOp.load(), 0, 0, width, height);
            int i = stream.add(SDF_BOX, GPUBlendState.SRC, null, NEAREST, null);
            stream.put(i, 0, 0, width, height);
            color(i + 8, clearColor);
        } else {
            if (background.clearColor() != clearColor) background = GPULoadOp.clear(clearColor);
            stream.begin(renderTarget, background, 0, 0, width, height);
        }
        rendered = true;
        visit(scene.root());
        if (!resolve && sawWideOrHdrMedia) {
            // Abort the direct SDR stream so the caller immediately re-records in RGBA16_FLOAT.
            isolation.clearReferences();
            layerCount = 0;
            stream.reset();
            rendered = false;
            return stream.fence;
        }
        if (intermediate != null) {
            stream.left = dl;
            stream.top = dt;
            stream.right = dr;
            stream.bottom = db;
            BatcherMediaEmitter.emitOutputResolve(stream, destination, intermediate,
                    damage != null, width, height, colorConfig, sawHdrFloatMedia, scene.peakLuminance());
        }
        if (damage == null) external.sweep();
        long fence = stream.submit(strips, external.drainPending3D());
        external.commitSubmitted();
        return fence;
    }

    /// Whether the most recent render call submitted a command buffer.
    boolean lastSubmitted() { return rendered; }

    /// Drops references to borrowed targets and ends scratch reservations.
    void release() {
        setPose(null);
        opaqueTarget = null;
        resources = GPURenderResources.EMPTY;
        isolation.clearReferences();
        stream.reset();
        external.finish(stream.fence);
        if (rendered) pool.endFrame(stream.fence);
        rendered = false;
    }

    /// Defers all GPU storage reclamation behind the latest successful submission.
    void purge() {
        external.purge(stream.fence);
        pool.purgeAll();
        paint.purge(stream.tracker, stream.fence);
        stream.purge();
        strokeCache.clear();
        Arrays.fill(layers, null);
        Arrays.fill(bounds, null);
        glyphEmitter.purge();
    }

    /// Projects a local point after double precision accumulation.
    float projectX(float x, float y) {
        return x(x, y);
    }

    /// Projects the vertical coordinate.
    float projectY(float x, float y) {
        return y(x, y);
    }

    /// Projects a horizontal vector component under the active transform.
    float scaleX(float w) {
        return (float) (matrix[m] * w);
    }

    /// Projects a vertical vector component under the active transform.
    float scaleY(float h) {
        return (float) (matrix[m + 4] * h);
    }

    /// Projects a horizontal shear term under the active transform.
    float skewX(float h) {
        return (float) (matrix[m + 1] * h);
    }

    /// Projects a vertical shear term under the active transform.
    float skewY(float w) {
        return (float) (matrix[m + 3] * w);
    }

    /// Records that the active frame encountered wide-gamut or HDR media.
    void markWideOrHdr(boolean hdrFloat) {
        sawWideOrHdrMedia = true;
        if (hdrFloat) sawHdrFloatMedia = true;
    }

    /// Projects a local point after double precision accumulation.
    private float x(float x, float y) {
        return (float) (matrix[m] * x + matrix[m + 1] * y + matrix[m + 2]);
    }

    /// Projects the vertical coordinate.
    private float y(float x, float y) {
        return (float) (matrix[m + 3] * x + matrix[m + 4] * y + matrix[m + 5]);
    }

    /// Physical distance scale for isotropic effects.
    private float scale() {
        return (float) Math.sqrt(Math.abs(matrix[m] * matrix[m + 4] - matrix[m + 1] * matrix[m + 3]));
    }

    /// Whether axes are unmixed and forward.
    private boolean direct() {
        return matrix[m + 1] == 0 && matrix[m + 3] == 0 && matrix[m] > 0 && matrix[m + 4] > 0;
    }

    /// Whether axes are unmixed, forward, and uniformly scaled.
    private boolean uniformDirect() {
        return direct() && Math.abs(matrix[m] - matrix[m + 4]) <= 1e-5 * Math.max(matrix[m], matrix[m + 4]);
    }

    /// Whether a blend mode modifies backdrop pixels even where source alpha is zero.
    private static boolean altersBackdropWhenTransparent(BlendMode mode) {
        return switch (mode) {
            case CLEAR, SRC, SRC_IN, DST_IN, SRC_OUT -> true;
            default -> false;
        };
    }

    /// Whether the current clip has no visible pixels.
    boolean isClipEmpty() {
        return empty();
    }

    /// Intersects a transformed local bounding box with the current scissor.
    void intersectClip(float x, float y, float w, float h) {
        intersect(x, y, w, h);
    }

    /// Writes a linear premultiplied color operand.
    void writeColor(int i, Color c) {
        color(i, c);
    }

    /// Projects an axis-aligned box and its radii.
    void writeBox(int i, float x, float y, float w, float h, float tl, float tr, float br, float bl) {
        box(i, x, y, w, h, tl, tr, br, bl);
    }

    /// Streams sparse coverage rectangles sharing a paint operand.
    void emitStrips(int first, Brush brush) {
        emit(first, brush);
    }

    /// Flattens and emits a rounded box contour into the strip rasterizer.
    void emitContour(float x, float y, float w, float h, float tl, float tr, float br, float bl,
                     float expand, FillRule rule, Brush brush, GPUBlendState blend) {
        start();
        contour(flat, x, y, w, h, tl, tr, br, bl, expand);
        emit(finish(rule), brush, blend);
    }

    /// Materializes a deferred rounded clip scope into an offscreen coverage mask.
    void materializeRoundedMask(BatcherIsolationPool.Scope s) {
        lines.reset(0, 0, width, height);
        flat.begin(1, 0, 0, 0, 1, 0, 0.003f, true, lines);
        contour(flat, s.l, s.t, s.r - s.l, s.b - s.t, s.tl, s.tr, s.br, s.bl, 0);
        isolation.mask(this, s, finish(FillRule.NON_ZERO), strips.size(), activeLayerFormat);
    }

    /// Checks whether a primitive intersects the curved corners of a deferred rounded clip.
    void checkCorners(float l, float t, float r, float b) {
        isolation.corners(this, l, t, r, b);
    }

    /// Whether the current clip has no visible pixels.
    private boolean empty() {
        return stream.left >= stream.right || stream.top >= stream.bottom;
    }

    /// Intersects a transformed local bounding box with the current scissor.
    private void intersect(float x, float y, float w, float h) {
        double cx = x + w * 0.5, cy = y + h * 0.5;
        double px = matrix[m] * cx + matrix[m + 1] * cy + matrix[m + 2];
        double py = matrix[m + 3] * cx + matrix[m + 4] * cy + matrix[m + 5];
        double dx = (Math.abs(matrix[m]) * w + Math.abs(matrix[m + 1]) * h) * 0.5;
        double dy = (Math.abs(matrix[m + 3]) * w + Math.abs(matrix[m + 4]) * h) * 0.5;
        stream.left = Math.max(stream.left, (int) Math.floor(px - dx));
        stream.top = Math.max(stream.top, (int) Math.floor(py - dy));
        stream.right = Math.min(stream.right, (int) Math.ceil(px + dx));
        stream.bottom = Math.min(stream.bottom, (int) Math.ceil(py + dy));
        if (w <= 0 || h <= 0) stream.right = stream.left;
    }

    /// Saves scissor and attachment coordinates.
    private BatcherIsolationPool.Scope save() {
        return isolation.save(this);
    }

    /// Starts a vector primitive in the full device grid.
    private void start() {
        start(lines);
    }

    /// Optionally observes the expanded outline before viewport clipping.
    private void start(LineSegmentSink sink) {
        lines.reset(0, 0, width, height);
        flat.begin(matrix[m], matrix[m+1], matrix[m+2], matrix[m+3], matrix[m+4], matrix[m+5],
                0.003f, true, sink);
    }

    /// Appends the current winding coverage.
    private int finish(FillRule rule) {
        return finish(rule, false);
    }

    /// Rasterizes device outlines directly when no atlas region is available.
    private int finish(FillRule rule, boolean deviceGlyph) {
        flat.finish();
        int first = strips.size();
        if (!deviceGlyph || !strips.appendHintedGlyph(lines, false, flat.oversampledGlyph())) strips.append(lines, rule);
        return first;
    }

    /// Writes linear premultiplied color.
    private void color(int i, Color c) {
        Color rgb = paint.linear(c);
        float a = c.alpha();
        stream.put(i, rgb.c0() * a, rgb.c1() * a, rgb.c2() * a, a);
    }

    /// Writes a paint operand and returns its ABI flags.
    private int brush(int i, Brush brush) {
        GradientSpread spread;
        int flags;
        if (brush instanceof SolidBrush solid) {
            color(i, solid.color());
            return 0;
        } else if (brush instanceof LinearGradient g) {
            float ax = g.start().x(), ay = g.start().y(), bx = g.end().x(), by = g.end().y();
            // A gradient normal transforms by inverse transpose under nonuniform scaling.
            double dx = bx - (double) ax, dy = by - (double) ay;
            double nx = matrix[m + 4] * dx - matrix[m + 3] * dy;
            double ny = matrix[m] * dy - matrix[m + 1] * dx;
            double det = matrix[m] * matrix[m + 4] - matrix[m + 1] * matrix[m + 3];
            double k = nx == 0 && ny == 0 ? 0 : det * (dx * dx + dy * dy) / (nx * nx + ny * ny);
            float px = x(ax, ay), py = y(ax, ay);
            stream.put(i, px, py, (float) (px + nx * k), (float) (py + ny * k));
            spread = g.spread();
            flags = GPUInstanceLayout.LINEAR;
        } else {
            RadialGradient g = (RadialGradient) brush;
            float cx = g.center().x(), cy = g.center().y();
            stream.put(i, x(cx, cy), y(cx, cy), g.radius() * (float) Math.hypot(matrix[m], matrix[m+1]),
                    g.radius() * (float) Math.hypot(matrix[m+3], matrix[m+4]));
            spread = g.spread();
            flags = GPUInstanceLayout.RADIAL;
        }
        return flags | switch (spread) {
            case CLAMP -> 0;
            case REPEAT -> GPUInstanceLayout.REPEAT;
            case REFLECT -> GPUInstanceLayout.REFLECT;
        };
    }

    /// Streams sparse coverage rectangles sharing a paint operand.
    private void emit(int first, Brush brush) {
        emit(first, brush, SRC_OVER_PREMULTIPLIED);
    }

    /// Uses a custom operator when subtracting an outline from a transformed shadow.
    private void emit(int first, Brush brush, GPUBlendState mode) {
        emit(first, brush, mode, 0);
    }

    /// A positive device size enables perceptual glyph coverage.
    private void emit(int first, Brush brush, GPUBlendState mode, float ppem) {
        if (first == strips.size() || empty()) return;
        paint.prepare(brush);
        int source = -1;
        for (int j = first; j < strips.size(); j++) {
            int i = stream.add(SPARSE_STRIP, mode, null, NEAREST, paint.texture);
            stream.put(i, strips.left(j), strips.top(j), strips.right(j), strips.top(j) + 4);
            if (source < 0) {
                source = i;
                stream.data[i + 7] = brush(i + 8, brush);
                stream.data[i + 12] = paint.v;
            } else System.arraycopy(stream.data, source + 7, stream.data, i + 7, 6);
            stream.data[i + 4] = strips.alphaOffset(j);
            stream.data[i + 5] = strips.alphaPitch(j);
            stream.data[i + 6] = stream.pitch;
            stream.data[i + 13] = ppem;
        }
    }

    /// Fills an arbitrary outline.
    @Override
    public void fillPath(Path path, FillRule rule, Brush brush) {
        materialize();
        if (empty()) return;
        start();
        path.forEach(flat);
        emit(finish(rule), brush);
    }

    /// Expands in local space before device-space subdivision.
    @Override
    public void strokePath(Path path, Stroke stroke, Brush brush) {
        materialize();
        if (empty()) return;
        boolean cacheable = StrokeCoverageCache.accepts(path, stroke);
        int first = strips.size();
        if (cacheable && strokeCache.restore(path, stroke, matrix, m,
                stream.left, stream.top, stream.right, stream.bottom, strips)) {
            emit(first, brush);
            return;
        }
        start(cacheable ? strokeCache.observe(0, 0, width, height) : lines);
        lines.enableAdaptiveSweep(path.verbCount());
        strokes.expandInto(path, stroke, (float) (0.05 / Math.max(1, stretch())), flat);
        finish(FillRule.NON_ZERO);
        if (cacheable) strokeCache.store(path, stroke, matrix, m, strips, first);
        emit(first, brush);
    }

    /// Streams glyph outlines with the requested per-run orientation.
    @Override
    public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {
        glyphEmitter.drawRun(this, run, x, y, brush, lines, flat, resources);
    }

    /// Package-private bridge invoking color glyph painting from {@link BatcherGlyphEmitter}.
    boolean paintGlyphRunItem(GlyphRun run, int j, Brush brush, double px, double py) {
        return paintGlyph(resources.colors(), run, j, brush, px, py);
    }

    /// Package-private bridge pushing one glyph's transform.
    void pushGlyphTransform(GlyphRun run, double px, double py) {
        pushGlyph(run, px, py);
    }

    /// Package-private bridge computing effective glyph pixel size.
    float computeGlyphSize(GlyphRun run) {
        return glyphSize(run);
    }

    /// Package-private transform/target accessors for {@link BatcherGlyphEmitter}.
    boolean isDirect() { return direct(); }
    boolean isUniformDirect() { return uniformDirect(); }
    float displayScale() { return displayScale; }
    int frameWidth() { return width; }
    int frameHeight() { return height; }
    double translateX() { return matrix[m + 2]; }
    double translateY() { return matrix[m + 5]; }
    boolean isOpaqueActiveTarget() { return opaqueTarget == isolation.target(); }
    boolean hasPendingRoundedClip() { return isolation.hasPendingRoundedClip(); }
    void materializeClip() { materialize(); }
    void beginOutline(LineSegmentSink sink) { start(sink); }
    void emitOutline(boolean deviceGlyph, Brush brush, float ppem) {
        emit(finish(FillRule.NON_ZERO, deviceGlyph), brush, SRC_OVER_PREMULTIPLIED, ppem);
    }

    /// Streams each triangle as a four-vertex strip ending in a degenerate triangle.
    @Override
    public void drawTriangleMesh(TriangleMesh mesh) {
        materialize();
        BatcherMediaEmitter.drawTriangleMesh(this, mesh, resources);
    }

    /// Captures a halo around the lens with multi-pass Gaussian tent blurring in attachment-relative coordinates.
    @Override
    public void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect bounds, OpticalGlassSpec spec) {
        BatcherGlassEmitter.draw(this, isolation, bounds, spec, scale(), activeLayerFormat);
    }

    /// Packs a parallelogram and source texel edges. Bicubic requests use linear filtering.
    @Override
    public void drawImage(ImageResourceId id, float x, float y, float w, float h, boolean source,
                          float sx, float sy, float sw, float sh, ImageSampling sampling, float opacity) {
        checkClip(x, y, w, h, 0);
        BatcherMediaEmitter.drawImage(this, id, x, y, w, h, source, sx, sy, sw, sh, sampling, opacity, resources);
    }

    /// Projects an axis-aligned box and its radii.
    private void box(int i, float x, float y, float w, float h, float tl, float tr, float br, float bl) {
        stream.put(i, x(x, y), y(x, y), (float) (matrix[m] * w), (float) (matrix[m + 4] * h));
        float s = scale();
        stream.put(i + 4, tl * s, tr * s, br * s, bl * s);
    }

    /// Fills a square-cornered box.
    @Override
    public void fillRect(float x, float y, float w, float h, Brush brush) {
        fillRoundedRect(x, y, w, h, 0, 0, 0, 0, brush);
    }

    /// Fills a rounded box.
    @Override
    public void fillRoundedRect(float x, float y, float w, float h, float tl, float tr, float br, float bl, Brush brush) {
        strokeRoundedRect(x, y, w, h, tl, tr, br, bl, 0, brush);
    }

    /// Encodes centered borders or walks both transformed contours.
    @Override
    public void strokeRoundedRect(float x, float y, float w, float h, float tl, float tr, float br, float bl,
                                  float stroke, Brush brush) {
        checkClip(x, y, w, h, stroke);
        if (empty()) return;
        if (!direct() || (tl + tr + br + bl > 0 || stroke > 0) && !uniformDirect()) {
            start();
            contour(flat, x, y, w, h, tl, tr, br, bl, stroke / 2);
            if (stroke > 0) contour(flat, x, y, w, h, tl, tr, br, bl, -stroke / 2);
            emit(finish(FillRule.EVEN_ODD), brush);
            return;
        }
        paint.prepare(brush);
        int i = stream.add(SDF_BOX, SRC_OVER_PREMULTIPLIED, null, NEAREST, paint.texture);
        box(i, x, y, w, h, tl, tr, br, bl);
        int flags = brush(i + 8, brush);
        stream.put(i + 12, stroke * scale(), paint.v, flags | (stroke > 0 ? GPUInstanceLayout.STROKE : 0), 0);
    }

    /// Uses analytic erf shadows on the direct path and isolated coverage for transformed shadows.
    @Override
    public void drawShadow(float x, float y, float w, float h, float tl, float tr, float br, float bl,
                           float dx, float dy, float blur, float spread, Color color, boolean inset) {
        materialize();
        if (empty()) return;
        if (!uniformDirect()) {
            transformedShadow(x, y, w, h, tl, tr, br, bl, dx, dy, blur, spread, color, inset);
            return;
        }
        int i = stream.add(SDF_SHADOW, SRC_OVER_PREMULTIPLIED, null, NEAREST, null);
        box(i, x, y, w, h, tl, tr, br, bl);
        float s = scale();
        stream.put(i + 8, (float) (dx * matrix[m]), (float) (dy * matrix[m+4]),
                Math.copySign(blur * s, inset ? -1 : 1), spread * s);
        color(i + 12, color);
    }

    /// Blurs transformed coverage, then subtracts the original silhouette or its inverse.
    private void transformedShadow(float x, float y, float w, float h, float tl, float tr, float br, float bl,
                                   float dx, float dy, float blur, float spread, Color tint, boolean inset) {
        isolation.drawTransformedShadow(this, x, y, w, h, tl, tr, br, bl, dx, dy, blur, spread, tint,
                inset, scale(), activeLayerFormat);
    }

    /// Uses scissors for integral aligned edges and coverage masks elsewhere.
    @Override
    public void pushRectClip(float x, float y, float w, float h) {
        pushRoundedRectClip(x, y, w, h, 0, 0, 0, 0);
    }

    /// Clips to a normalized rounded shape.
    @Override
    public void pushRoundedRectClip(float x, float y, float w, float h, float tl, float tr, float br, float bl) {
        BatcherIsolationPool.Scope scope = save();
        intersect(x, y, w, h);
        if (empty()) return;
        if ((uniformDirect() || direct() && tl + tr + br + bl == 0) && integral(x(x, y)) && integral(y(x, y))
                && integral(x(x, y) + matrix[m] * w) && integral(y(x, y) + matrix[m+4] * h)) {
            double x0 = x(x, y), y0 = y(x, y);
            double x1 = x0 + matrix[m] * w, y1 = y0 + matrix[m + 4] * h;
            if (tl + tr + br + bl > 0) {
                scope.pending = true;
                scope.l = (float) x0;
                scope.t = (float) y0;
                scope.r = (float) x1;
                scope.b = (float) y1;
                scope.tl = tl * scale();
                scope.tr = tr * scale();
                scope.br = br * scale();
                scope.bl = bl * scale();
            }
            stream.left = Math.max(scope.left, (int) Math.rint(Math.min(x0, x1)));
            stream.top = Math.max(scope.top, (int) Math.rint(Math.min(y0, y1)));
            stream.right = Math.min(scope.right, (int) Math.rint(Math.max(x0, x1)));
            stream.bottom = Math.min(scope.bottom, (int) Math.rint(Math.max(y0, y1)));
            return;
        }
        start();
        contour(flat, x, y, w, h, tl, tr, br, bl, 0);
        isolation.mask(this, scope, finish(FillRule.NON_ZERO), strips.size(), activeLayerFormat);
    }

    /// Treats floating-point noise at snapped edges as integral.
    private static boolean integral(double value) {
        return Math.abs(value - Math.rint(value)) < 0.0001;
    }

    /// Clips all child content with the path's analytic coverage.
    @Override
    public void pushPathClip(Path path, FillRule rule) {
        BatcherIsolationPool.Scope scope = save();
        Rect rect = path.controlBounds();
        intersect(rect.x(), rect.y(), rect.width(), rect.height());
        if (empty()) return;
        start();
        path.forEach(flat);
        isolation.mask(this, scope, finish(rule), strips.size(), activeLayerFormat);
    }

    /// Restores the enclosing attachment and scissor.
    @Override
    public void popClip() {
        isolation.popClip(this);
    }

    /// Caches implicit retained layer bounds across repeated submissions.
    @Override
    protected void beginLayer(LayerNode node) {
        if (node.spec().bounds() != null || node.spec().backdropBlurRadius() > 0
                || altersBackdropWhenTransparent(node.spec().blendMode())) {
            super.beginLayer(node);
            return;
        }
        if (pose != null && !pose.isEmpty()) {
            Rect r = node.localBounds(pose);
            pushLayer(effectiveOpacity(node), node.spec().blendMode(), true, r.x(), r.y(), r.width(), r.height(), 0);
            return;
        }
        if (layerCount == layers.length) {
            layers = Arrays.copyOf(layers, layerCount * 2);
            bounds = Arrays.copyOf(bounds, layerCount * 2);
        }
        int i = layerCount++;
        if (layers[i] != node) {
            bounds[i] = node.localBounds();
            layers[i] = node;
        }
        Rect r = bounds[i];
        pushLayer(effectiveOpacity(node), node.spec().blendMode(), true, r.x(), r.y(), r.width(), r.height(),
                node.spec().backdropBlurRadius());
    }

    /// Reads the completed backdrop before recording layer content.
    @Override
    public void pushLayer(float opacity, BlendMode mode, boolean bounded, float x, float y, float w, float h,
                          float blur) {
        BatcherIsolationPool.Scope scope = save();
        if (bounded) intersect(x, y, w, h);
        if (empty()) return;
        isolation.isolate(this, scope, opacity, blend(mode), activeLayerFormat);
        scope.backdropBlur = blur > 0;
        if (blur > 0) {
            BatcherIsolationPool.composite(stream, scope.parent, null, scope.x, scope.y, scope.w, scope.h,
                    1, blur * scale() * 0.5f, GPUBlendState.SRC);
        }
    }

    /// Composites the completed layer.
    @Override
    public void popLayer() {
        popClip();
    }

    /// Samples the entire standalone texture using the image pipeline.
    @Override
    public void drawExternalSurface(ExternalSurfaceId id, long revision, org.glavo.oruto.base.geometry.Rect dst,
                                    ImageSampling sampling, float opacity) {
        materialize();
        BatcherMediaEmitter.drawExternalSurface(this, id, dst, sampling, opacity, resources);
    }

    /// Tests an analytic box in device coordinates.
    private void checkClip(float x, float y, float w, float h, float stroke) {
        if (!isolation.hasPendingRoundedClip()) return;
        if (!direct()) materialize();
        else isolation.corners(this, x(x - stroke, y), y(x, y - stroke), x(x + w + stroke, y), y(x, y + h + stroke));
    }

    /// Copies the current backdrop including any previously emitted interior draws.
    private void materialize() {
        isolation.materialize(this);
    }

    SubpixelLayout order = SubpixelLayout.NONE;
    GlyphHintingMode hinting = GlyphHintingMode.NONE;
    private float displayScale;
    private @Nullable GPUTexture opaqueTarget;
}
