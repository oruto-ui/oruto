package org.glavo.oruto.render.gpu;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.geometry.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.strips.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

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
    /// Current attachment and origin.
    private @Nullable GPUTexture target;
    /// Attachment origin and full frame bounds.
    private int ox, oy, width, height, validW, validH;
    /// True when the current render pass actually recorded work (not skipped for empty damage).
    private boolean rendered;
    /// Cached full repaint operation.
    private GPULoadOp background = CLEAR;
    /// Nested clip and layer state.
    private @Nullable Scope[] scopes = new Scope[16];
    /// Current stack depth.
    private int depth;
    /// Unbounded retained layers and cached conservative child bounds.
    private @Nullable LayerNode[] layers = new LayerNode[16];
    /// Bounds for corresponding retained layers.
    private @Nullable Rect[] bounds = new Rect[16];
    /// Retained bounds cursor.
    private int layerCount;

    /// One saved scissor with optional isolated target.
    @NotNullByDefault
    private static final class Scope {
        /// Device-space deferred rounded clip.
        boolean pending;
        /// True when this scope holds a backdrop-blurred layer whose contents already include the backdrop.
        boolean backdropBlur;
        /// Edges and radii in pixels.
        float l, t, r, b, tl, tr, br, bl;
        /// Parent scissor and origin.
        int left, top, right, bottom, x, y, w, h;
        /// Parent attachment when isolated.
        @Nullable GPUTexture parent;
        /// Optional mask attachment.
        @Nullable GPUTexture mask;
        /// Group opacity.
        float opacity;
        /// Composition operator.
        GPUBlendState blend = SRC_OVER_PREMULTIPLIED;
    }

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
        width = validW = destination.width();
        height = validH = destination.height();
        ox = oy = depth = layerCount = 0;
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
        target = renderTarget;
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
            for (int i = 0; i < depth; i++) scopes[i].parent = scopes[i].mask = null;
            depth = layerCount = 0;
            stream.reset();
            rendered = false;
            return stream.fence;
        }
        if (intermediate != null) {
            stream.left = dl;
            stream.top = dt;
            stream.right = dr;
            stream.bottom = db;
            stream.begin(destination, damage != null ? GPULoadOp.load() : GPULoadOp.dontCare(), 0, 0, width, height);
            int i = stream.add(OUTPUT_RESOLVE, GPUBlendState.SRC, intermediate, NEAREST, null);
            stream.put(i, 0, 0, width, height);
            stream.put(i + 4, 0, 0, (float) width / intermediate.width(), (float) height / intermediate.height());
            int encoding = colorConfig.pqOutput() ? 3
                    : (destination.format() == GPUTextureFormat.RGBA16_FLOAT
                            || colorConfig.targetColorSpace() == DisplayColorSpace.EXTENDED_LINEAR_SRGB) ? 2
                    : colorConfig.targetColorSpace() == DisplayColorSpace.DISPLAY_P3 ? 1
                    : colorConfig.targetColorSpace() == DisplayColorSpace.REC_2020 ? 4 : 0;
            int modeFlags = colorConfig.toneMapping().ordinal()
                    | (colorConfig.policy() == ColorManagementPolicy.EXACT_BYPASS ? 4 : 0)
                    | (encoding << 3);
            float contentPeak = sawHdrFloatMedia ? Float.MAX_VALUE : scene.peakLuminance();
            stream.put(i + 8, colorConfig.targetHeadroom(), contentPeak, colorConfig.sdrWhiteScale(), modeFlags);
            stream.put(i + 12, colorConfig.sdrWhiteNits(), 0f, 0f, 0f);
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
        target = null;
        opaqueTarget = null;
        resources = GPURenderResources.EMPTY;
        for (int i = 0; i < depth; i++) scopes[i].parent = scopes[i].mask = null;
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
        coverage = new float[0];
        pixels = new byte[0];
        lcdCoverage = new float[0];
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
    private Scope save() {
        materialize();
        if (depth == scopes.length) scopes = Arrays.copyOf(scopes, depth * 2);
        if (scopes[depth] == null) scopes[depth] = new Scope();
        Scope s = scopes[depth++];
        s.pending = false;
        s.backdropBlur = false;
        s.x = ox;
        s.y = oy;
        s.w = validW;
        s.h = validH;
        s.left = stream.left;
        s.top = stream.top;
        s.right = stream.right;
        s.bottom = stream.bottom;
        return s;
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
        if (empty()) return;
        for (int j = 0; j < run.glyphCount(); j++) {
            double px = (double) x + run.xOffset(j), py = (double) y + run.yOffset(j);
            if (paintGlyph(resources.colors(), run, j, brush, px, py)) continue;
            boolean eligible = uniformDirect() && run.syntheticObliqueSkew() == 0;
            pushGlyph(run, px, py);
            float size = glyphSize(run);
            boolean upright = run.orientation() == org.glavo.oruto.base.resource.GlyphOrientation.HORIZONTAL_0;
            var effective = GlyphHintingMode.NONE;
            if (upright && direct() && hinting.active(displayScale, size)) {
                boolean nativeFit = eligible && (hinting.prefersNative(displayScale, size)
                        ? resources.glyphs().supportsNativeHinting(run.fontId(), size)
                        : resources.glyphs().supportsNativeLightHinting(run.fontId()));
                effective = nativeFit ? GlyphHintingMode.NATIVE : GlyphHintingMode.AUTO_VERTICAL;
            }
            boolean light = eligible && effective == GlyphHintingMode.AUTO_VERTICAL
                    && resources.glyphs().supportsAutoLightHinting(run.fontId());
            boolean raster = eligible && upright && effective == GlyphHintingMode.NONE && size > 0 && size <= 128
                    && resources.glyphs().supportsUnhintedRasterOutlines();
            if (brush instanceof SolidBrush solid && eligible && size <= 128
                    && cachedGlyph(run, j, solid, effective, light, raster)) {
                popTransform();
                continue;
            }
            materialize();
            boolean found;
            if (raster) {
                lines.reset(0, 0, width, height);
                flat.begin(1, 0, matrix[m+2], 0, 1, matrix[m+5], 0.003f, true, lines);
                found = resources.glyphs().emitUnhintedRasterOutline(run.fontId(), run.glyphId(j), size,
                        run.variations(), flat.hintedGlyph(false));
            } else if (light || effective == GlyphHintingMode.NATIVE) {
                lines.reset(0, 0, width, height);
                flat.begin(1, 0, matrix[m+2], 0, 1, Math.round(matrix[m+5]), 0.003f, true, lines);
                found = light ? resources.glyphs().emitAutoLightOutline(run.fontId(), run.glyphId(j), size, run.variations(), flat.hintedGlyph(false))
                        : resources.glyphs().emitHintedOutline(run.fontId(), run.glyphId(j), size, run.variations(), flat.hintedGlyph(false));
            } else {
                start();
                if (effective == GlyphHintingMode.AUTO_VERTICAL)
                    resources.glyphs().beginHinting(run.fontId(), size, (float) matrix[m+5], lines);
                found = resources.glyphs().emitOutline(run.fontId(), run.glyphId(j), run.fontSize(), run.variations(), flat);
            }
            popTransform();
            if (found) emit(finish(FillRule.NON_ZERO, raster || light || effective == GlyphHintingMode.NATIVE),
                    brush, SRC_OVER_PREMULTIPLIED, glyphSize(run));
            else flat.finish();
        }
    }

    /// Converts a renderer-agnostic image view into a GPU texel upload descriptor.
    private static @Nullable GPUImageData toGPUImage(@Nullable SceneImageView view) {
        if (view == null) return null;
        @Nullable GPUTextureFormat format = switch (view.pixelFormat()) {
            case RGBA8_UNORM -> GPUTextureFormat.RGBA8_UNORM;
            case BGRA8_UNORM -> GPUTextureFormat.BGRA8_UNORM;
            case RGBA16_FLOAT -> GPUTextureFormat.RGBA16_FLOAT;
            default -> null;
        };
        return format == null ? null : new GPUImageData(view.segment(), view.width(), view.height(),
                view.strideBytes(), format, view.alphaMode() == SceneAlphaMode.PREMULTIPLIED,
                view.colorSpace());
    }

    /// Streams each triangle as a four-vertex strip ending in a degenerate triangle.
    @Override public void drawTriangleMesh(TriangleMesh mesh) {
        materialize();
        if (empty()) return;
        @Nullable var id = mesh.textureId();
        @Nullable PagedAtlasCache.Region region = null;
        if (id != null) {
            region = atlas.lookup(id);
            if (region == null || region.width() != region.texture().width() || region.height() != region.texture().height()) {
                @Nullable var data = toGPUImage(resources.images().resolve(id));
                if (data == null) return;
                region = atlas.mesh(id, data);
            }
        }
        for (int j = 0; j < mesh.triangleCount(); j++) {
            int a = mesh.index(j*3), b = mesh.index(j*3+1), c = mesh.index(j*3+2);
            int i = stream.add(TRIANGLE_MESH, blend(mesh.blendMode()), region == null ? null : region.texture(),
                    mesh.sampling() == ImageSampling.NEAREST ? NEAREST : LINEAR, null);
            stream.straight[i/16] = region != null && !region.premultiplied();
            stream.put(i, x(mesh.x(a), mesh.y(a)), y(mesh.x(a), mesh.y(a)),
                    x(mesh.x(b), mesh.y(b)), y(mesh.x(b), mesh.y(b)));
            stream.put(i+4, x(mesh.x(c), mesh.y(c)), y(mesh.x(c), mesh.y(c)), mesh.u(c), mesh.v(c));
            stream.put(i+8, mesh.u(a), mesh.v(a), mesh.u(b), mesh.v(b));
            stream.put(i+12, Float.intBitsToFloat(mesh.rgba8(a)), Float.intBitsToFloat(mesh.rgba8(b)),
                    Float.intBitsToFloat(mesh.rgba8(c)), mesh.opacity());
        }
    }

    /// Captures a halo around the lens with multi-pass Gaussian tent blurring in attachment-relative coordinates.
    @Override public void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect bounds, OpticalGlassSpec spec) {
        materialize();
        if (empty()) return;
        var r = bounds.bounds();
        var radii = bounds.normalizedRadii();
        var parent = target;
        save();
        stream.left = ox;
        stream.top = oy;
        stream.right = ox + validW;
        stream.bottom = oy + validH;
        float pad = spec.halo() + 2 / Math.max(0.001f, scale());
        intersect(r.x()-pad, r.y()-pad, r.width()+2*pad, r.height()+2*pad);
        if (empty()) {
            popClip();
            return;
        }
        float blurPx = spec.blurRadius() * scale();
        GPUTexture snapshot;
        if (blurPx <= 0.05f) {
            snapshot = pool.acquire(validW, validH, activeLayerFormat);
            stream.begin(snapshot, CLEAR, ox, oy, validW, validH);
            composite(parent, null, ox, oy, validW, validH, 1, 0, GPUBlendState.SRC);
        } else {
            float[] weights = OpticalGlassSpec.glassBlurSchedule(blurPx);
            GPUTexture dst = pool.acquire(validW, validH, activeLayerFormat);
            @Nullable GPUTexture alt = weights.length > 1 ? pool.acquire(validW, validH, activeLayerFormat) : null;
            stream.begin(dst, CLEAR, ox, oy, validW, validH);
            composite(parent, null, ox, oy, validW, validH, 1, blurPx * weights[0], GPUBlendState.SRC);
            GPUTexture src = dst;
            float scMinX = stream.left - ox, scMinY = stream.top - oy;
            float scMaxX = stream.right - ox, scMaxY = stream.bottom - oy;
            for (int p = 1; p < weights.length; p++) {
                dst = Objects.requireNonNull(alt);
                alt = src;
                stream.begin(dst, CLEAR, ox, oy, validW, validH);
                compositeClamped(src, ox, oy, scMinX, scMinY, scMaxX, scMaxY, blurPx * weights[p]);
                src = dst;
            }
            if (alt != null) pool.release(alt);
            snapshot = src;
        }
        popClip();
        stream.begin(parent, GPULoadOp.load(), ox, oy, validW, validH);
        int i = stream.add(OPTICAL_GLASS, SRC_OVER_PREMULTIPLIED, snapshot, LINEAR, null);
        box(i, r.x(), r.y(), r.width(), r.height(), radii.topLeft(), radii.topRight(),
                radii.bottomRight(), radii.bottomLeft());
        color(i+8, spec.tint());
        stream.put(i+12, spec.refractionStrength()*scale(), spec.dispersion()*scale(), spec.rimHighlight(),
                Math.max(6*scale(), Math.min(stream.data[i+2], stream.data[i+3])*0.30f));
        pool.release(snapshot);
    }

    /// Packs a parallelogram and source texel edges. Bicubic requests use linear filtering.
    @Override
    public void drawImage(ImageResourceId id, float x, float y, float w, float h, boolean source,
                          float sx, float sy, float sw, float sh, ImageSampling sampling, float opacity) {
        checkClip(x, y, w, h, 0);
        if (empty() || w <= 0 || h <= 0 || (source && (sw <= 0 || sh <= 0))) return;
        @Nullable PagedAtlasCache.Region region = atlas.lookup(id);
        if (region == null) {
            @Nullable GPUImageData data = toGPUImage(resources.images().resolve(id));
            if (data == null) return;
            region = atlas.put(id, data);
        }
        GPUTexture page = region.texture();
        ColorSpace space = region.colorSpace();
        if (space.isWideGamut() || space.isHDR() || page.format() == GPUTextureFormat.RGBA16_FLOAT) {
            sawWideOrHdrMedia = true;
            if (space.isHDR() || page.format() == GPUTextureFormat.RGBA16_FLOAT) sawHdrFloatMedia = true;
        }
        int colorMode = switch (space) {
            case SRGB -> 0;
            case LINEAR_SRGB -> 1;
            case DISPLAY_P3 -> 2;
            case REC2020 -> 3;
            case EXTENDED_LINEAR_SRGB -> 4;
            case REC2100_PQ -> 5;
            case REC2100_HLG -> 6;
        };
        float srcX0 = source ? sx : 0f;
        float srcY0 = source ? sy : 0f;
        float srcW = source ? sw : region.width();
        float srcH = source ? sh : region.height();
        float u0 = Math.clamp(region.x() + srcX0, region.x(), region.x() + region.width());
        float v0 = Math.clamp(region.y() + srcY0, region.y(), region.y() + region.height());
        float u1 = Math.clamp(region.x() + srcX0 + srcW, region.x(), region.x() + region.width());
        float v1 = Math.clamp(region.y() + srcY0 + srcH, region.y(), region.y() + region.height());
        if (u1 <= u0 || v1 <= v0) return;
        if (source && sampling != ImageSampling.NEAREST) {
            float cropW = u1 - u0;
            float cropH = v1 - v0;
            boolean croppedX = srcX0 > 0f || srcX0 + srcW < region.width();
            boolean croppedY = srcY0 > 0f || srcY0 + srcH < region.height();
            if (croppedX) {
                double dstPhysW = Math.hypot(matrix[m] * w, matrix[m + 3] * w);
                if (dstPhysW > cropW || cropW <= 1f) {
                    float inset = Math.min(0.5f, cropW * 0.5f);
                    u0 += inset;
                    u1 -= inset;
                }
            }
            if (croppedY) {
                double dstPhysH = Math.hypot(matrix[m + 1] * h, matrix[m + 4] * h);
                if (dstPhysH > cropH || cropH <= 1f) {
                    float inset = Math.min(0.5f, cropH * 0.5f);
                    v0 += inset;
                    v1 -= inset;
                }
            }
        }
        int i = stream.add(IMAGE_QUAD, SRC_OVER_PREMULTIPLIED, page,
                sampling == ImageSampling.NEAREST ? NEAREST : LINEAR, null);
        stream.put(i, x(x, y), y(x, y), (float) (matrix[m] * w), (float) (matrix[m + 4] * h));
        stream.put(i + 4, u0 / page.width(), v0 / page.height(), u1 / page.width(), v1 / page.height());
        stream.put(i + 8, 1, 1, 1, 1);
        int flags = (region.premultiplied() ? 0 : GPUInstanceLayout.STRAIGHT_ALPHA) | (colorMode << 2);
        stream.put(i + 12, opacity, flags,
                (float) (matrix[m + 1] * h), (float) (matrix[m + 3] * w));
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
        Scope scope = save();
        float pad = inset ? 0 : Math.max(0, spread) + 3 * blur;
        intersect(inset ? x : x + dx - pad, inset ? y : y + dy - pad, w + pad * 2, h + pad * 2);
        if (!empty()) {
            isolate(scope, 1, SRC_OVER_PREMULTIPLIED);
            start();
            contour(flat, x + dx, y + dy, w, h, tl, tr, br, bl, inset ? -spread : spread);
            emit(finish(FillRule.NON_ZERO), WHITE);
            if (blur > 0) {
                GPUTexture src = target;
                int srcW = validW, srcH = validH;
                attachment();
                composite(src, null, ox, oy, srcW, srcH, 1, blur * scale() / 2, GPUBlendState.SRC);
                pool.release(src);
            }
            GPUTexture blurred = target;
            int blurW = validW, blurH = validH;
            attachment();
            if (inset) {
                start();
                contour(flat, x, y, w, h, tl, tr, br, bl, 0);
                emit(finish(FillRule.NON_ZERO), WHITE);
                composite(blurred, null, ox, oy, blurW, blurH, 1, 0, GPUBlendState.DST_OUT);
            } else {
                composite(blurred, null, ox, oy, blurW, blurH, 1, 0, GPUBlendState.SRC);
                start();
                contour(flat, x, y, w, h, tl, tr, br, bl, 0);
                emit(finish(FillRule.NON_ZERO), WHITE, GPUBlendState.DST_OUT);
            }
            pool.release(blurred);
            int i = stream.add(SDF_BOX, GPUBlendState.SRC_IN, null, NEAREST, null);
            stream.put(i, ox, oy, stream.right - ox, stream.bottom - oy);
            color(i + 8, tint);
        }
        popClip();
    }

    /// Allocates only the current clipped region.
    private void attachment() {
        ox = stream.left;
        oy = stream.top;
        validW = stream.right - ox;
        validH = stream.bottom - oy;
        target = pool.acquire(validW, validH, activeLayerFormat);
        stream.begin(target, CLEAR, ox, oy, validW, validH);
    }

    /// Starts a group with an independent color attachment.
    private void isolate(Scope s, float opacity, GPUBlendState blend) {
        s.parent = target;
        s.opacity = opacity;
        s.blend = blend;
        attachment();
    }

    /// Samples a previously completed attachment in its own coordinate system, clamping blur taps to valid content.
    private void composite(GPUTexture src, @Nullable GPUTexture mask, int x, int y, int srcValidW, int srcValidH,
                           float opacity, float blur, GPUBlendState mode) {
        int i = stream.add(blur > 0 ? KAWASE_BLUR : LAYER_COMPOSITE, mode, src, LINEAR, mask);
        stream.put(i, stream.left, stream.top, stream.right - stream.left, stream.bottom - stream.top);
        stream.put(i + 4, (float) (stream.left - x) / src.width(), (float) (stream.top - y) / src.height(),
                (float) (stream.right - x) / src.width(), (float) (stream.bottom - y) / src.height());
        stream.put(i + 8, opacity, blur / src.width(), blur / src.height(), mask == null ? 0 : GPUInstanceLayout.MASKED);
        if (blur > 0) {
            stream.put(i + 12, 0f, 0f, (float) srcValidW / src.width(), (float) srcValidH / src.height());
        }
    }

    /// Blurs a populated sub-rectangle of an intermediate attachment while clamping taps to its edges.
    private void compositeClamped(GPUTexture src, int x, int y, float minX, float minY, float maxX, float maxY,
                                  float blur) {
        int i = stream.add(KAWASE_BLUR, GPUBlendState.SRC, src, LINEAR, null);
        stream.put(i, stream.left, stream.top, stream.right - stream.left, stream.bottom - stream.top);
        stream.put(i + 4, (float) (stream.left - x) / src.width(), (float) (stream.top - y) / src.height(),
                (float) (stream.right - x) / src.width(), (float) (stream.bottom - y) / src.height());
        stream.put(i + 8, 1f, blur / src.width(), blur / src.height(), 0f);
        stream.put(i + 12, minX / src.width(), minY / src.height(), maxX / src.width(), maxY / src.height());
    }

    /// Starts a masked group. The mask and color attachment use identical buckets.
    private void mask(Scope scope, int first) {
        if (first == strips.size()) stream.right = stream.left;
        if (empty()) return;
        isolate(scope, 1, SRC_OVER_PREMULTIPLIED);
        emit(first, WHITE);
        scope.mask = target;
        attachment();
        // Clips preserve the backdrop for destination-dependent blends inside the mask.
        composite(scope.parent, null, scope.x, scope.y, scope.w, scope.h, 1, 0, GPUBlendState.SRC);
    }

    /// Uses scissors for integral aligned edges and coverage masks elsewhere.
    @Override
    public void pushRectClip(float x, float y, float w, float h) {
        pushRoundedRectClip(x, y, w, h, 0, 0, 0, 0);
    }

    /// Clips to a normalized rounded shape.
    @Override
    public void pushRoundedRectClip(float x, float y, float w, float h, float tl, float tr, float br, float bl) {
        Scope scope = save();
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
        mask(scope, finish(FillRule.NON_ZERO));
    }

    /// Treats floating-point noise at snapped edges as integral.
    private static boolean integral(double value) {
        return Math.abs(value - Math.rint(value)) < 0.0001;
    }

    /// Clips all child content with the path's analytic coverage.
    @Override
    public void pushPathClip(Path path, FillRule rule) {
        Scope scope = save();
        Rect rect = path.controlBounds();
        intersect(rect.x(), rect.y(), rect.width(), rect.height());
        if (empty()) return;
        start();
        path.forEach(flat);
        mask(scope, finish(rule));
    }

    /// Restores the enclosing attachment and scissor.
    @Override
    public void popClip() {
        Scope s = scopes[--depth];
        if (s.parent != null) {
            GPUTexture src = target;
            int srcW = validW, srcH = validH;
            target = s.parent;
            ox = s.x;
            oy = s.y;
            validW = s.w;
            validH = s.h;
            stream.begin(target, GPULoadOp.load(), ox, oy, validW, validH);
            if (s.mask != null) {
                // Replace only covered pixels, including when the original backdrop is translucent.
                composite(s.mask, null, stream.left, stream.top, srcW, srcH, 1, 0, GPUBlendState.DST_OUT);
                s.blend = GPUBlendState.PLUS;
            } else if (s.backdropBlur && s.blend == SRC_OVER_PREMULTIPLIED) {
                // Interpolate instead of double-blending the already-blurred backdrop over translucent parents.
                if (s.opacity >= 1f) {
                    s.blend = GPUBlendState.SRC;
                } else {
                    int fade = stream.add(SDF_BOX, GPUBlendState.DST_OUT, null, NEAREST, null);
                    stream.put(fade, stream.left, stream.top, stream.right - stream.left, stream.bottom - stream.top);
                    stream.put(fade + 8, 0, 0, 0, s.opacity);
                    s.blend = GPUBlendState.PLUS;
                }
            }
            composite(src, s.mask, stream.left, stream.top, srcW, srcH, s.opacity, 0, s.blend);
            pool.release(src);
            if (s.mask != null) pool.release(s.mask);
            s.parent = s.mask = null;
        }
        stream.left = s.left;
        stream.top = s.top;
        stream.right = s.right;
        stream.bottom = s.bottom;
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
        Scope scope = save();
        if (bounded) intersect(x, y, w, h);
        if (empty()) return;
        isolate(scope, opacity, blend(mode));
        scope.backdropBlur = blur > 0;
        if (blur > 0) composite(scope.parent, null, scope.x, scope.y, scope.w, scope.h, 1, blur * scale() * 0.5f, GPUBlendState.SRC);
    }

    /// Composites the completed layer.
    @Override
    public void popLayer() {
        popClip();
    }

    /// Samples the entire standalone texture using the image pipeline.
    @Override public void drawExternalSurface(ExternalSurfaceId id, long revision, org.glavo.oruto.base.geometry.Rect dst,
                                               ImageSampling sampling, float opacity) {
        materialize();
        if (empty() || dst.isEmpty()) return;
        @Nullable var frame = external.resolve(id, resources.externals().resolve(id));
        if (frame == null) return;
        if (frame.texture().format() == GPUTextureFormat.RGBA16_FLOAT) {
            sawWideOrHdrMedia = true;
            sawHdrFloatMedia = true;
        }
        int i = stream.add(IMAGE_QUAD, SRC_OVER_PREMULTIPLIED, frame.texture(),
                sampling == ImageSampling.NEAREST ? NEAREST : LINEAR, null);
        box(i, dst.x(), dst.y(), dst.width(), dst.height(), 0, 0, 0, 0);
        stream.put(i + 4, 0, 0, 1, 1);
        stream.put(i + 8, 1, 1, 1, 1);
        // Shared sRGB render targets encode RGB after linear premultiplication: skip both unpremultiply and premultiply.
        int encoding = !frame.premultiplied() ? GPUInstanceLayout.STRAIGHT_ALPHA
                : frame.imported() != null && frame.texture().format() != org.glavo.oruto.spi.gpu.GPUTextureFormat.RGBA16_FLOAT
                ? (GPUInstanceLayout.STRAIGHT_ALPHA | 2) : 0;
        stream.put(i + 12, opacity, encoding,
                (float) (matrix[m + 1] * dst.height()), (float) (matrix[m + 3] * dst.width()));
    }

    /// Independent coverage workspace so atlas misses never disturb queued strip draws.
    private final StripRasterizer glyphs = new StripRasterizer();
    /// Coverage and padded upload pixels allocated lazily on first atlas miss.
    private float[] coverage = new float[0];
    /// Shared upload buffer allocated lazily on first atlas miss.
    private byte[] pixels = new byte[0];

    /// Emits one device-aligned instance per resident monochrome glyph.
    private boolean cachedGlyph(GlyphRun run, int j, SolidBrush solid, GlyphHintingMode effective,
                                boolean light, boolean raster) {
        double x = matrix[m + 2], y = matrix[m + 5];
        boolean deviceFit = light || effective == GlyphHintingMode.NATIVE;
        float size = deviceFit ? glyphSize(run) : Math.round(glyphSize(run) * 4) * 0.25f;
        if (size <= 0) return false;
        double inline = run.orientation() == org.glavo.oruto.base.resource.GlyphOrientation.HORIZONTAL_0 ? x : y;
        int phase = Math.clamp((int) ((inline - Math.floor(inline)) * 4), 0, 3);
        boolean upright = run.orientation() == org.glavo.oruto.base.resource.GlyphOrientation.HORIZONTAL_0;
        boolean lcd = upright && !run.verticalLayout() && displayScale < 1.5f && order != SubpixelLayout.NONE && size <= 32
                && opaqueTarget == target && (depth == 0 || !scopes[depth - 1].pending);
        var layout = lcd ? order : SubpixelLayout.NONE;
        int index = ((run.glyphId(j) * 31 + (int) (size * 4)) * 4 + phase) & 4095;
        var key = keys[index];
        if (key == null || !key.fontId().equals(run.fontId()) || key.glyphId() != run.glyphId(j)
                || key.orientation() != run.orientation() || key.layout() != layout || key.hinting() != effective || key.autoLight() != light || key.pixelSize() != size || key.subpixelPhase() != phase || !key.variations().equals(run.variations())) {
            keys[index] = key = new GlyphCacheKey(run.fontId(), run.glyphId(j), size, phase, run.variations(), layout, effective, run.orientation(), light);
        }
        var region = atlas.lookup(key);
        if (region == null) {
            lines.reset(0, 0, 512, 512);
            if (!light && effective == GlyphHintingMode.AUTO_VERTICAL) resources.glyphs().beginHinting(run.fontId(), size, 256, lines);
            boolean mask = raster && !lcd;
            float scale = deviceFit || mask ? 1 : size / run.fontSize();
            if (upright) flat.begin(scale, 0, 256 + phase * 0.25f, 0, scale, 256, 0.003f, true, lines);
            else flat.begin(0, -scale, 256, scale, 0, 256 + phase * 0.25f, 0.003f, true, lines);
            boolean found = mask
                    ? resources.glyphs().emitUnhintedRasterOutline(run.fontId(), key.glyphId(), size,
                            run.variations(), flat.hintedGlyph(false))
                    : light
                    ? resources.glyphs().emitAutoLightOutline(run.fontId(), key.glyphId(), size, run.variations(), flat.hintedGlyph(lcd))
                    : deviceFit
                    ? resources.glyphs().emitHintedOutline(run.fontId(), key.glyphId(), size, run.variations(), flat.hintedGlyph(lcd))
                    : resources.glyphs().emitOutline(run.fontId(), key.glyphId(), run.fontSize(), run.variations(), flat);
            flat.finish();
            glyphs.reset();
            boolean resolved = found && (mask || deviceFit)
                    && glyphs.appendHintedGlyph(lines, lcd, flat.oversampledGlyph());
            if (found && !resolved) {
                lines.finishGlyph(lcd);
                glyphs.append(lines, FillRule.NON_ZERO);
            }
            if (glyphs.size() == 0) return true;
            int l = lcd ? 1536 : 512, t = 512, r = 0, b = 0;
            for (int k = 0; k < glyphs.size(); k++) {
                l = Math.min(l, glyphs.left(k));
                r = Math.max(r, glyphs.right(k));
                t = Math.min(t, glyphs.top(k));
                b = Math.max(b, glyphs.top(k) + 4);
            }
            if (lcd) {
                l = (l - 1) / 3;
                r = (r + 3) / 3;
            }
            if (l <= 0 || t <= 0 || r >= 512 || b >= 512 || r - l > 254 || b - t > 254) return false;
            int w = Math.max(1, r - l + 2), h = Math.max(1, b - t + 2);
            if (lcd) {
                if (pixels.length < w * h * 4) pixels = new byte[w * h * 4];
                packLcd(l - 1, t - 1, w, h, resolved);
            } else {
                int needed = w * h;
                if (coverage.length < needed) coverage = new float[needed];
                if (pixels.length < needed) pixels = new byte[needed];
                glyphs.copy(0, glyphs.size(), l - 1, t - 1, w, h, coverage);
                for (int k = 0; k < needed; k++) pixels[k] = (byte) Math.round(coverage[k] * 255);
            }
            region = atlas.put(key, new GPUImageData(java.lang.foreign.MemorySegment.ofArray(pixels),
                    w, h, lcd ? w * 4 : w, lcd ? GPUTextureFormat.RGBA8_UNORM : GPUTextureFormat.R8_UNORM,
                    true), l - 257, t - 257);
        }
        if (region.width() == 1) return true;
        float left = (upright ? (float) Math.floor(x) : Math.round(x)) + region.offsetX();
        float top = (upright ? Math.round(y) : (float) Math.floor(y)) + region.offsetY();
        if (left >= stream.right || top >= stream.bottom || left + region.width() <= stream.left
                || top + region.height() <= stream.top) return true;
        corners(left, top, left + region.width(), top + region.height());
        var page = region.texture();
        float w = page.width(), h = page.height();
        int i = stream.add(lcd ? GLYPH_LCD : GLYPH_QUAD,
                lcd ? GPUBlendState.DUAL_SOURCE_LCD : SRC_OVER_PREMULTIPLIED, page, NEAREST, null);
        stream.put(i, left, top, region.width(), region.height());
        stream.put(i + 4, region.x() / w, region.y() / h, (region.x() + region.width()) / w,
                (region.y() + region.height()) / h);
        color(i + 8, solid.color());
        stream.put(i + 12, 1, size, 0, 0);
        return true;
    }

    /// Tests an analytic box in device coordinates.
    private void checkClip(float x, float y, float w, float h, float stroke) {
        if (depth == 0 || !scopes[depth - 1].pending) return;
        if (!direct()) materialize();
        else corners(x(x - stroke, y), y(x, y - stroke), x(x + w + stroke, y), y(x, y + h + stroke));
    }

    /// Scissoring alone suffices outside the four curved corners.
    private void corners(float l, float t, float r, float b) {
        if (depth == 0) return;
        var s = scopes[depth - 1];
        if (!s.pending) return;
        l = Math.max(l, stream.left);
        t = Math.max(t, stream.top);
        r = Math.min(r, stream.right);
        b = Math.min(b, stream.bottom);
        if (r <= l || b <= t) return;
        if (l < s.l + s.tl && t < s.t + s.tl || r > s.r - s.tr && t < s.t + s.tr
                || l < s.l + s.bl && b > s.b - s.bl || r > s.r - s.br && b > s.b - s.br) materialize();
    }

    /// Copies the current backdrop including any previously emitted interior draws.
    private void materialize() {
        if (depth == 0) return;
        var s = scopes[depth - 1];
        if (!s.pending) return;
        s.pending = false;
        s.backdropBlur = false;
        lines.reset(0, 0, width, height);
        flat.begin(1, 0, 0, 0, 1, 0, 0.003f, true, lines);
        contour(flat, s.l, s.t, s.r - s.l, s.b - s.t, s.tl, s.tr, s.br, s.bl, 0);
        mask(s, finish(FillRule.NON_ZERO));
    }

    /// Interns recent lookup keys without retaining texture references.
    private final @Nullable GlyphCacheKey[] keys = new GlyphCacheKey[4096];

    SubpixelLayout order = SubpixelLayout.NONE;
    GlyphHintingMode hinting = GlyphHintingMode.NONE;
    private float displayScale;
    private @Nullable GPUTexture opaqueTarget;
    private float[] lcdCoverage = new float[0];

    /// Packs either resolved physical apertures or oversampled strips into the atlas.
    private void packLcd(int l, int t, int w, int h, boolean resolved) {
        int stride = w * 3 + 2;
        if (lcdCoverage.length < stride * h) lcdCoverage = new float[stride * h];
        glyphs.copy(0, glyphs.size(), l * 3 - 1, t, stride, h, lcdCoverage);
        int step = order == SubpixelLayout.RGB_HORIZONTAL ? 1 : -1;
        for (int y = 0, out = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int mid = y * stride + x * 3 + 2;
                int red = resolved ? Math.round(lcdCoverage[mid - step] * 255) : SubpixelLayout.filter(lcdCoverage, mid - step);
                int green = resolved ? Math.round(lcdCoverage[mid] * 255) : SubpixelLayout.filter(lcdCoverage, mid);
                int blue = resolved ? Math.round(lcdCoverage[mid + step] * 255) : SubpixelLayout.filter(lcdCoverage, mid + step);
                pixels[out++] = (byte) red;
                pixels[out++] = (byte) green;
                pixels[out++] = (byte) blue;
                pixels[out++] = (byte) Math.max(red, Math.max(green, blue));
            }
        }
    }
}
