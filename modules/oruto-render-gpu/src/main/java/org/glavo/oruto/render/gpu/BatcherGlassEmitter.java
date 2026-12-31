package org.glavo.oruto.render.gpu;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.spi.gpu.GPUBlendState;
import org.glavo.oruto.spi.gpu.GPULoadOp;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.spi.gpu.GPUBlendState.SRC_OVER_PREMULTIPLIED;
import static org.glavo.oruto.spi.gpu.GPUFilterMode.LINEAR;
import static org.glavo.oruto.spi.gpu.GPUPipelineKind.OPTICAL_GLASS;

/// Captures optical glass backdrops, submits multi-pass Gaussian tent blur schedules,
/// and batches refractive glass primitives.
@NotNullByDefault
final class BatcherGlassEmitter {
    /// Transparent clear operation reused for backdrop snapshots.
    private static final GPULoadOp CLEAR = GPULoadOp.clear(Color.TRANSPARENT);

    /// Utility class only.
    private BatcherGlassEmitter() {}

    /// Captures a halo around the lens with multi-pass tent blurring in attachment-relative coordinates.
    static void draw(SceneBatcher batcher, BatcherIsolationPool isolation,
                     RoundedRect bounds, OpticalGlassSpec spec,
                     float scale, GPUTextureFormat activeLayerFormat) {
        isolation.materialize(batcher);
        if (batcher.isClipEmpty()) return;
        var stream = batcher.stream;
        var pool = batcher.pool;
        var r = bounds.bounds();
        var radii = bounds.normalizedRadii();
        var parent = Objects.requireNonNull(isolation.target());
        int ox = isolation.ox(), oy = isolation.oy(), validW = isolation.validW(), validH = isolation.validH();
        isolation.save(batcher);
        stream.left = ox;
        stream.top = oy;
        stream.right = ox + validW;
        stream.bottom = oy + validH;
        float pad = spec.halo() + 2 / Math.max(0.001f, scale);
        batcher.intersectClip(r.x() - pad, r.y() - pad, r.width() + 2 * pad, r.height() + 2 * pad);
        if (batcher.isClipEmpty()) {
            isolation.popClip(batcher);
            return;
        }
        float blurPx = spec.blurRadius() * scale;
        GPUTexture snapshot;
        if (blurPx <= 0.05f) {
            snapshot = pool.acquire(validW, validH, activeLayerFormat);
            stream.begin(snapshot, CLEAR, ox, oy, validW, validH);
            BatcherIsolationPool.composite(stream, parent, null, ox, oy, validW, validH, 1, 0, GPUBlendState.SRC);
        } else {
            float[] weights = OpticalGlassSpec.glassBlurSchedule(blurPx);
            GPUTexture dst = pool.acquire(validW, validH, activeLayerFormat);
            @Nullable GPUTexture alt = weights.length > 1 ? pool.acquire(validW, validH, activeLayerFormat) : null;
            stream.begin(dst, CLEAR, ox, oy, validW, validH);
            BatcherIsolationPool.composite(stream, parent, null, ox, oy, validW, validH, 1,
                    blurPx * weights[0], GPUBlendState.SRC);
            GPUTexture src = dst;
            float scMinX = stream.left - ox, scMinY = stream.top - oy;
            float scMaxX = stream.right - ox, scMaxY = stream.bottom - oy;
            for (int p = 1; p < weights.length; p++) {
                dst = Objects.requireNonNull(alt);
                alt = src;
                stream.begin(dst, CLEAR, ox, oy, validW, validH);
                BatcherIsolationPool.compositeClamped(stream, src, ox, oy, scMinX, scMinY, scMaxX, scMaxY,
                        blurPx * weights[p]);
                src = dst;
            }
            if (alt != null) pool.release(alt);
            snapshot = src;
        }
        isolation.popClip(batcher);
        stream.begin(parent, GPULoadOp.load(), ox, oy, validW, validH);
        int i = stream.add(OPTICAL_GLASS, SRC_OVER_PREMULTIPLIED, snapshot, LINEAR, null);
        batcher.writeBox(i, r.x(), r.y(), r.width(), r.height(),
                radii.topLeft(), radii.topRight(), radii.bottomRight(), radii.bottomLeft());
        batcher.writeColor(i + 8, spec.tint());
        stream.put(i + 12, spec.refractionStrength() * scale, spec.dispersion() * scale, spec.rimHighlight(),
                Math.max(6 * scale, Math.min(stream.data[i + 2], stream.data[i + 3]) * 0.30f));
        pool.release(snapshot);
    }
}
