package org.glavo.oruto.render.gpu;

import org.glavo.oruto.render.gpu.internal.*;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.strips.GlyphOutlineStrategy;
import org.glavo.oruto.scene.strips.LineBuffer;
import org.glavo.oruto.scene.strips.StripRasterizer;
import org.glavo.oruto.spi.gpu.GPUBlendState;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.spi.gpu.GPUBlendState.SRC_OVER_PREMULTIPLIED;
import static org.glavo.oruto.spi.gpu.GPUFilterMode.NEAREST;
import static org.glavo.oruto.spi.gpu.GPUPipelineKind.GLYPH_LCD;
import static org.glavo.oruto.spi.gpu.GPUPipelineKind.GLYPH_QUAD;

/// Handles glyph atlas lookup, lazy outline rasterization, LCD subpixel packing, and quad batching.
@NotNullByDefault
final class BatcherGlyphEmitter {
    /// Independent coverage workspace so atlas misses never disturb queued strip draws.
    private final StripRasterizer glyphs = new StripRasterizer();
    /// Direct-mapped recent lookup keys avoiding per-glyph allocations.
    private final @Nullable GlyphCacheKey[] keys = new GlyphCacheKey[4096];
    /// Coverage scratch allocated lazily on first atlas miss.
    private float[] coverage = new float[0];
    /// Shared upload buffer allocated lazily on first atlas miss.
    private byte[] pixels = new byte[0];
    /// LCD oversampled coverage scratch buffer.
    private float[] lcdCoverage = new float[0];

    /// Releases lazily grown scratch arrays on purge.
    void purge() {
        coverage = new float[0];
        pixels = new byte[0];
        lcdCoverage = new float[0];
    }

    /// Streams glyph outlines with per-run orientation, atlas caching, and raster fallback.
    void drawRun(SceneBatcher batcher, GlyphRun run, float x, float y, org.glavo.oruto.scene.Brush brush,
                 LineBuffer lines, PathFlattener flat, GPURenderResources resources) {
        if (batcher.isClipEmpty()) return;
        boolean upright = run.orientation() == GlyphOrientation.HORIZONTAL_0;
        boolean uniform = batcher.isUniformDirect();
        boolean eligible = uniform && run.syntheticObliqueSkew() == 0;
        float size = batcher.computeGlyphSize(run);
        @Nullable GlyphOutlineStrategy strategy = null;
        for (int j = 0; j < run.glyphCount(); j++) {
            double px = (double) x + run.xOffset(j), py = (double) y + run.yOffset(j);
            if (batcher.paintGlyphRunItem(run, j, brush, px, py)) continue;
            if (strategy == null) {
                // The direct path is grayscale. Only the atlas may request LCD coverage.
                strategy = upright && batcher.isDirect()
                        ? GlyphOutlineStrategy.resolve(batcher.hinting, SubpixelLayout.NONE, batcher.displayScale(), size)
                                .forFace(resources.glyphs(), run, size, uniform, uniform)
                        : GlyphOutlineStrategy.DESIGN;
            }
            batcher.pushGlyphTransform(run, px, py);
            if (brush instanceof SolidBrush solid && eligible && size <= 128) {
                float cacheSize = strategy.deviceFit() ? size : Math.round(size * 4) * 0.25f;
                boolean lcd = upright
                        && GlyphOutlineStrategy.supportsLCD(run, batcher.order, batcher.displayScale(), cacheSize)
                        && batcher.isOpaqueActiveTarget() && !batcher.hasPendingRoundedClip();
                var layout = lcd ? batcher.order : SubpixelLayout.NONE;
                if (emitCached(batcher, run, j, solid, strategy.forLayout(layout),
                        batcher.translateX(), batcher.translateY(), cacheSize, layout, lines, flat, resources)) {
                    batcher.popTransform();
                    continue;
                }
            }
            batcher.materializeClip();
            if (strategy.physical()) {
                lines.reset(0, 0, batcher.frameWidth(), batcher.frameHeight());
                double baseline = strategy.deviceFit() ? Math.round(batcher.translateY()) : batcher.translateY();
                flat.begin(1, 0, batcher.translateX(), 0, 1, baseline, 0.003f, true, lines);
            } else {
                batcher.beginOutline(lines);
                if (strategy == GlyphOutlineStrategy.AUTO) {
                    resources.glyphs().beginHinting(run.fontId(), size, (float) batcher.translateY(), lines);
                }
            }
            boolean found = strategy.emit(resources.glyphs(), run, j, size, flat, false);
            batcher.popTransform();
            if (found) {
                batcher.emitOutline(strategy.physical(), brush, size);
            } else {
                flat.finish();
            }
        }
    }

    /// Emits one device-aligned instance per resident monochrome or LCD glyph, returning {@code false} on fallback.
    private boolean emitCached(SceneBatcher batcher, GlyphRun run, int j, SolidBrush solid,
                               GlyphOutlineStrategy strategy, double x, double y, float size, SubpixelLayout layout,
                               LineBuffer lines, PathFlattener flat, GPURenderResources resources) {
        if (size <= 0) return false;
        boolean upright = run.orientation() == GlyphOrientation.HORIZONTAL_0;
        double inline = upright ? x : y;
        int phase = Math.clamp((int) ((inline - Math.floor(inline)) * 4), 0, 3);
        boolean lcd = layout != SubpixelLayout.NONE;
        int index = ((run.glyphId(j) * 31 + (int) (size * 4)) * 4 + phase) & 4095;
        @Nullable var key = keys[index];
        if (key == null || !key.fontId().equals(run.fontId()) || key.glyphId() != run.glyphId(j)
                || key.orientation() != run.orientation() || key.layout() != layout || key.strategy() != strategy
                || key.pixelSize() != size || key.subpixelPhase() != phase
                || !key.variations().equals(run.variations())) {
            keys[index] = key = new GlyphCacheKey(run.fontId(), run.glyphId(j), size, phase,
                    run.variations(), layout, strategy, run.orientation());
        }
        var atlas = batcher.atlas;
        @Nullable var region = atlas.lookup(key);
        if (region == null) {
            lines.reset(0, 0, 512, 512);
            if (strategy == GlyphOutlineStrategy.AUTO) {
                resources.glyphs().beginHinting(run.fontId(), size, 256, lines);
            }
            float scale = strategy.physical() ? 1 : size / run.fontSize();
            if (upright) flat.begin(scale, 0, 256 + phase * 0.25f, 0, scale, 256, 0.003f, true, lines);
            else flat.begin(0, -scale, 256, scale, 0, 256 + phase * 0.25f, 0.003f, true, lines);
            boolean found = strategy.emit(resources.glyphs(), run, j, size, flat, lcd);
            flat.finish();
            glyphs.reset();
            boolean resolved = found && strategy.physical()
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
                packLcd(l - 1, t - 1, w, h, resolved, layout);
            } else {
                int needed = w * h;
                if (coverage.length < needed) coverage = new float[needed];
                if (pixels.length < needed) pixels = new byte[needed];
                glyphs.copy(0, glyphs.size(), l - 1, t - 1, w, h, coverage);
                for (int k = 0; k < needed; k++) pixels[k] = (byte) Math.round(coverage[k] * 255);
            }
            region = atlas.put(key, new GPUImageData(MemorySegment.ofArray(pixels),
                    w, h, lcd ? w * 4 : w, lcd ? GPUTextureFormat.RGBA8_UNORM : GPUTextureFormat.R8_UNORM,
                    true, org.glavo.oruto.base.color.ColorSpace.SRGB), l - 257, t - 257);
        }
        if (region.width() == 1) return true;
        var stream = batcher.stream;
        float left = (upright ? (float) Math.floor(x) : Math.round(x)) + region.offsetX();
        float top = (upright ? Math.round(y) : (float) Math.floor(y)) + region.offsetY();
        if (left >= stream.right || top >= stream.bottom || left + region.width() <= stream.left
                || top + region.height() <= stream.top) return true;
        batcher.checkCorners(left, top, left + region.width(), top + region.height());
        var page = region.texture();
        float w = page.width(), h = page.height();
        int i = stream.add(lcd ? GLYPH_LCD : GLYPH_QUAD,
                lcd ? GPUBlendState.DUAL_SOURCE_LCD : SRC_OVER_PREMULTIPLIED, page, NEAREST, null);
        stream.put(i, left, top, region.width(), region.height());
        stream.put(i + 4, region.x() / w, region.y() / h,
                (region.x() + region.width()) / w, (region.y() + region.height()) / h);
        batcher.writeColor(i + 8, solid.color());
        stream.put(i + 12, 1, size, 0, 0);
        return true;
    }

    /// Packs either resolved physical apertures or oversampled strips into the atlas upload buffer.
    private void packLcd(int l, int t, int w, int h, boolean resolved, SubpixelLayout order) {
        int stride = w * 3 + 2;
        if (lcdCoverage.length < stride * h) lcdCoverage = new float[stride * h];
        glyphs.copy(0, glyphs.size(), l * 3 - 1, t, stride, h, lcdCoverage);
        int step = order == SubpixelLayout.RGB_HORIZONTAL ? 1 : -1;
        for (int y = 0, out = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int mid = y * stride + x * 3 + 2;
                int red = resolved ? Math.round(lcdCoverage[mid - step] * 255)
                        : SubpixelLayout.filter(lcdCoverage, mid - step);
                int green = resolved ? Math.round(lcdCoverage[mid] * 255)
                        : SubpixelLayout.filter(lcdCoverage, mid);
                int blue = resolved ? Math.round(lcdCoverage[mid + step] * 255)
                        : SubpixelLayout.filter(lcdCoverage, mid + step);
                pixels[out++] = (byte) red;
                pixels[out++] = (byte) green;
                pixels[out++] = (byte) blue;
                pixels[out++] = (byte) Math.max(red, Math.max(green, blue));
            }
        }
    }
}
