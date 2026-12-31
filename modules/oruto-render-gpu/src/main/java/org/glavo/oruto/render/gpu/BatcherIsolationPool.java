package org.glavo.oruto.render.gpu;

import org.glavo.oruto.render.gpu.internal.GPUInstanceLayout;

import java.util.Arrays;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.spi.gpu.GPUBlendState;
import org.glavo.oruto.spi.gpu.GPULoadOp;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.spi.gpu.GPUBlendState.SRC_OVER_PREMULTIPLIED;
import static org.glavo.oruto.spi.gpu.GPUFilterMode.LINEAR;
import static org.glavo.oruto.spi.gpu.GPUFilterMode.NEAREST;
import static org.glavo.oruto.spi.gpu.GPUPipelineKind.KAWASE_BLUR;
import static org.glavo.oruto.spi.gpu.GPUPipelineKind.LAYER_COMPOSITE;
import static org.glavo.oruto.spi.gpu.GPUPipelineKind.SDF_BOX;

/// Manages nested clip/layer scopes, offscreen attachment leasing, deferred rounded clips,
/// and composite passes for {@link SceneBatcher}.
@NotNullByDefault
final class BatcherIsolationPool {
    /// Transparent attachment initialization.
    private static final GPULoadOp CLEAR = GPULoadOp.clear(Color.TRANSPARENT);
    /// Coverage brush for isolation masks.
    private static final Brush WHITE = Brush.solid(Color.WHITE);

    /// One saved scissor with optional isolated target.
    @NotNullByDefault
    static final class Scope {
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

    /// Current attachment.
    private @Nullable GPUTexture target;
    /// Attachment origin and full frame bounds.
    private int ox, oy, validW, validH;
    /// Nested clip and layer stack.
    private @Nullable Scope[] scopes = new Scope[16];
    /// Current stack depth.
    private int depth;

    /// Resets per-frame attachment state to the destination surface.
    void beginFrame(GPUTexture root, int width, int height) {
        target = root;
        ox = oy = depth = 0;
        validW = width;
        validH = height;
    }

    /// Clears borrowed attachment references without disposing pooled textures.
    void clearReferences() {
        target = null;
        for (int i = 0; i < depth; i++) {
            scopes[i].parent = scopes[i].mask = null;
        }
        depth = 0;
    }

    /// Current target attachment.
    @Nullable GPUTexture target() { return target; }
    /// Current attachment X origin.
    int ox() { return ox; }
    /// Current attachment Y origin.
    int oy() { return oy; }
    /// Current attachment valid width.
    int validW() { return validW; }
    /// Current attachment valid height.
    int validH() { return validH; }
    /// Current scope stack depth.
    int depth() { return depth; }

    /// Reports whether the top scope holds a deferred rounded clip.
    boolean hasPendingRoundedClip() {
        return depth > 0 && scopes[depth - 1].pending;
    }

    /// Saves scissor and attachment coordinates onto the scope stack.
    Scope save(SceneBatcher batcher) {
        materialize(batcher);
        if (depth == scopes.length) scopes = Arrays.copyOf(scopes, depth * 2);
        if (scopes[depth] == null) scopes[depth] = new Scope();
        Scope s = scopes[depth++];
        s.pending = false;
        s.backdropBlur = false;
        s.x = ox;
        s.y = oy;
        s.w = validW;
        s.h = validH;
        s.left = batcher.stream.left;
        s.top = batcher.stream.top;
        s.right = batcher.stream.right;
        s.bottom = batcher.stream.bottom;
        return s;
    }

    /// Allocates an attachment matching the current clipped scissor region.
    void attachment(SceneBatcher batcher, GPUTextureFormat format) {
        var stream = batcher.stream;
        ox = stream.left;
        oy = stream.top;
        validW = stream.right - ox;
        validH = stream.bottom - oy;
        target = batcher.pool.acquire(validW, validH, format);
        stream.begin(target, CLEAR, ox, oy, validW, validH);
    }

    /// Starts a group with an independent color attachment.
    void isolate(SceneBatcher batcher, Scope s, float opacity, GPUBlendState blend, GPUTextureFormat format) {
        s.parent = target;
        s.opacity = opacity;
        s.blend = blend;
        attachment(batcher, format);
    }

    /// Starts a masked group whose mask and color attachment share identical bounds.
    void mask(SceneBatcher batcher, Scope scope, int first, int stripSize, GPUTextureFormat format) {
        var stream = batcher.stream;
        if (first == stripSize) stream.right = stream.left;
        if (batcher.isClipEmpty()) return;
        isolate(batcher, scope, 1, SRC_OVER_PREMULTIPLIED, format);
        batcher.emitStrips(first, WHITE);
        scope.mask = target;
        attachment(batcher, format);
        composite(stream, scope.parent, null, scope.x, scope.y, scope.w, scope.h, 1, 0, GPUBlendState.SRC);
    }

    /// Materializes a deferred rounded clip into an isolated mask pass.
    void materialize(SceneBatcher batcher) {
        if (depth == 0) return;
        var s = scopes[depth - 1];
        if (!s.pending) return;
        s.pending = false;
        s.backdropBlur = false;
        batcher.materializeRoundedMask(s);
    }

    /// Materializes a deferred rounded clip only when a primitive intersects its curved corners.
    void corners(SceneBatcher batcher, float l, float t, float r, float b) {
        if (depth == 0) return;
        var s = scopes[depth - 1];
        if (!s.pending) return;
        var stream = batcher.stream;
        l = Math.max(l, stream.left);
        t = Math.max(t, stream.top);
        r = Math.min(r, stream.right);
        b = Math.min(b, stream.bottom);
        if (r <= l || b <= t) return;
        if (l < s.l + s.tl && t < s.t + s.tl || r > s.r - s.tr && t < s.t + s.tr
                || l < s.l + s.bl && b > s.b - s.bl || r > s.r - s.br && b > s.b - s.br) {
            materialize(batcher);
        }
    }

    /// Restores the enclosing attachment and scissor.
    void popClip(SceneBatcher batcher) {
        var stream = batcher.stream;
        var pool = batcher.pool;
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
                composite(stream, s.mask, null, stream.left, stream.top, srcW, srcH, 1, 0, GPUBlendState.DST_OUT);
                s.blend = GPUBlendState.PLUS;
            } else if (s.backdropBlur && s.blend == SRC_OVER_PREMULTIPLIED) {
                if (s.opacity >= 1f) {
                    s.blend = GPUBlendState.SRC;
                } else {
                    int fade = stream.add(SDF_BOX, GPUBlendState.DST_OUT, null, NEAREST, null);
                    stream.put(fade, stream.left, stream.top, stream.right - stream.left, stream.bottom - stream.top);
                    stream.put(fade + 8, 0, 0, 0, s.opacity);
                    s.blend = GPUBlendState.PLUS;
                }
            }
            composite(stream, src, s.mask, stream.left, stream.top, srcW, srcH, s.opacity, 0, s.blend);
            pool.release(src);
            if (s.mask != null) pool.release(s.mask);
            s.parent = s.mask = null;
        }
        stream.left = s.left;
        stream.top = s.top;
        stream.right = s.right;
        stream.bottom = s.bottom;
    }

    /// Blurs transformed shadow coverage and subtracts either the original silhouette or its inverse.
    void drawTransformedShadow(SceneBatcher batcher, float x, float y, float w, float h,
                               float tl, float tr, float br, float bl,
                               float dx, float dy, float blur, float spread, Color tint,
                               boolean inset, float scale, GPUTextureFormat activeLayerFormat) {
        Scope scope = save(batcher);
        float pad = inset ? 0 : Math.max(0, spread) + 3 * blur;
        batcher.intersectClip(inset ? x : x + dx - pad, inset ? y : y + dy - pad, w + pad * 2, h + pad * 2);
        if (!batcher.isClipEmpty()) {
            isolate(batcher, scope, 1, SRC_OVER_PREMULTIPLIED, activeLayerFormat);
            batcher.emitContour(x + dx, y + dy, w, h, tl, tr, br, bl, inset ? -spread : spread,
                    FillRule.NON_ZERO, WHITE, SRC_OVER_PREMULTIPLIED);
            if (blur > 0) {
                GPUTexture src = target;
                int srcW = validW, srcH = validH;
                attachment(batcher, activeLayerFormat);
                composite(batcher.stream, src, null, ox, oy, srcW, srcH, 1, blur * scale / 2, GPUBlendState.SRC);
                batcher.pool.release(src);
            }
            GPUTexture blurred = target;
            int blurW = validW, blurH = validH;
            attachment(batcher, activeLayerFormat);
            if (inset) {
                batcher.emitContour(x, y, w, h, tl, tr, br, bl, 0,
                        FillRule.NON_ZERO, WHITE, SRC_OVER_PREMULTIPLIED);
                composite(batcher.stream, blurred, null, ox, oy, blurW, blurH, 1, 0, GPUBlendState.DST_OUT);
            } else {
                composite(batcher.stream, blurred, null, ox, oy, blurW, blurH, 1, 0, GPUBlendState.SRC);
                batcher.emitContour(x, y, w, h, tl, tr, br, bl, 0,
                        FillRule.NON_ZERO, WHITE, GPUBlendState.DST_OUT);
            }
            batcher.pool.release(blurred);
            int i = batcher.stream.add(SDF_BOX, GPUBlendState.SRC_IN, null, NEAREST, null);
            batcher.stream.put(i, ox, oy, batcher.stream.right - ox, batcher.stream.bottom - oy);
            batcher.writeColor(i + 8, tint);
        }
        popClip(batcher);
    }

    /// Samples a completed attachment in its own coordinate system, clamping blur taps to valid content.
    static void composite(BatchStream stream, GPUTexture src, @Nullable GPUTexture mask,
                          int x, int y, int srcValidW, int srcValidH,
                          float opacity, float blur, GPUBlendState mode) {
        int i = stream.add(blur > 0 ? KAWASE_BLUR : LAYER_COMPOSITE, mode, src, LINEAR, mask);
        stream.put(i, stream.left, stream.top, stream.right - stream.left, stream.bottom - stream.top);
        stream.put(i + 4, (float) (stream.left - x) / src.width(), (float) (stream.top - y) / src.height(),
                (float) (stream.right - x) / src.width(), (float) (stream.bottom - y) / src.height());
        stream.put(i + 8, opacity, blur / src.width(), blur / src.height(),
                mask == null ? 0 : GPUInstanceLayout.MASKED);
        if (blur > 0) {
            stream.put(i + 12, 0f, 0f, (float) srcValidW / src.width(), (float) srcValidH / src.height());
        }
    }

    /// Blurs a populated sub-rectangle of an intermediate attachment while clamping taps to its edges.
    static void compositeClamped(BatchStream stream, GPUTexture src, int x, int y,
                                 float minX, float minY, float maxX, float maxY, float blur) {
        int i = stream.add(KAWASE_BLUR, GPUBlendState.SRC, src, LINEAR, null);
        stream.put(i, stream.left, stream.top, stream.right - stream.left, stream.bottom - stream.top);
        stream.put(i + 4, (float) (stream.left - x) / src.width(), (float) (stream.top - y) / src.height(),
                (float) (stream.right - x) / src.width(), (float) (stream.bottom - y) / src.height());
        stream.put(i + 8, 1f, blur / src.width(), blur / src.height(), 0f);
        stream.put(i + 12, minX / src.width(), minY / src.height(), maxX / src.width(), maxY / src.height());
    }
}
