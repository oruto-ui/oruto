package org.glavo.oruto.render.gpu;

import org.glavo.oruto.render.gpu.internal.*;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.TriangleMesh;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.spi.gpu.GPUBlendState;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.spi.gpu.GPUBlendState.SRC_OVER_PREMULTIPLIED;
import static org.glavo.oruto.spi.gpu.GPUFilterMode.LINEAR;
import static org.glavo.oruto.spi.gpu.GPUFilterMode.NEAREST;
import static org.glavo.oruto.spi.gpu.GPUPipelineKind.IMAGE_QUAD;
import static org.glavo.oruto.spi.gpu.GPUPipelineKind.OUTPUT_RESOLVE;
import static org.glavo.oruto.spi.gpu.GPUPipelineKind.TRIANGLE_MESH;

/// Encodes image quads, external surface textures, and triangle meshes for {@link SceneBatcher}.
@NotNullByDefault
final class BatcherMediaEmitter {
    /// Utility class.
    private BatcherMediaEmitter() {}

    /// Converts a renderer-agnostic image view into a GPU texel upload descriptor.
    static @Nullable GPUImageData toGPUImage(@Nullable SceneImageView view) {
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
    static void drawTriangleMesh(SceneBatcher batcher, TriangleMesh mesh, GPURenderResources resources) {
        if (batcher.isClipEmpty()) return;
        var atlas = batcher.atlas;
        var stream = batcher.stream;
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
        GPUBlendState blendMode = SceneBatcher.mapBlendMode(mesh.blendMode());
        for (int j = 0; j < mesh.triangleCount(); j++) {
            int a = mesh.index(j * 3), b = mesh.index(j * 3 + 1), c = mesh.index(j * 3 + 2);
            int i = stream.add(TRIANGLE_MESH, blendMode, region == null ? null : region.texture(),
                    mesh.sampling() == ImageSampling.NEAREST ? NEAREST : LINEAR, null);
            stream.straight[i / 16] = region != null && !region.premultiplied();
            stream.put(i, batcher.projectX(mesh.x(a), mesh.y(a)), batcher.projectY(mesh.x(a), mesh.y(a)),
                    batcher.projectX(mesh.x(b), mesh.y(b)), batcher.projectY(mesh.x(b), mesh.y(b)));
            stream.put(i + 4, batcher.projectX(mesh.x(c), mesh.y(c)), batcher.projectY(mesh.x(c), mesh.y(c)),
                    mesh.u(c), mesh.v(c));
            stream.put(i + 8, mesh.u(a), mesh.v(a), mesh.u(b), mesh.v(b));
            stream.put(i + 12, Float.intBitsToFloat(mesh.rgba8(a)), Float.intBitsToFloat(mesh.rgba8(b)),
                    Float.intBitsToFloat(mesh.rgba8(c)), mesh.opacity());
        }
    }

    /// Packs a parallelogram and source texel edges; bicubic requests use linear filtering.
    static void drawImage(SceneBatcher batcher, ImageResourceId id, float x, float y, float w, float h,
                          boolean source, float sx, float sy, float sw, float sh,
                          ImageSampling sampling, float opacity, GPURenderResources resources) {
        if (batcher.isClipEmpty() || w <= 0 || h <= 0 || (source && (sw <= 0 || sh <= 0))) return;
        var atlas = batcher.atlas;
        @Nullable PagedAtlasCache.Region region = atlas.lookup(id);
        if (region == null) {
            @Nullable GPUImageData data = toGPUImage(resources.images().resolve(id));
            if (data == null) return;
            region = atlas.put(id, data);
        }
        GPUTexture page = region.texture();
        ColorSpace space = region.colorSpace();
        if (space.isWideGamut() || space.isHDR() || page.format() == GPUTextureFormat.RGBA16_FLOAT) {
            batcher.markWideOrHdr(space.isHDR() || page.format() == GPUTextureFormat.RGBA16_FLOAT);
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
        var stream = batcher.stream;
        int i = stream.add(IMAGE_QUAD, SRC_OVER_PREMULTIPLIED, page,
                sampling == ImageSampling.NEAREST ? NEAREST : LINEAR, null);
        stream.put(i, batcher.projectX(x, y), batcher.projectY(x, y),
                batcher.scaleX(w), batcher.scaleY(h));
        stream.put(i + 4, u0 / page.width(), v0 / page.height(), u1 / page.width(), v1 / page.height());
        stream.put(i + 8, 1, 1, 1, 1);
        int flags = (region.premultiplied() ? 0 : GPUInstanceLayout.STRAIGHT_ALPHA) | (colorMode << 2);
        stream.put(i + 12, opacity, flags, batcher.skewX(h), batcher.skewY(w));
    }

    /// Samples the entire standalone texture using the image pipeline.
    static void drawExternalSurface(SceneBatcher batcher, ExternalSurfaceId id, Rect dst,
                                    ImageSampling sampling, float opacity, GPURenderResources resources) {
        if (batcher.isClipEmpty() || dst.isEmpty()) return;
        @Nullable var frame = batcher.external.resolve(id, resources.externals().resolve(id));
        if (frame == null) return;
        if (frame.texture().format() == GPUTextureFormat.RGBA16_FLOAT) {
            batcher.markWideOrHdr(true);
        }
        var stream = batcher.stream;
        int i = stream.add(IMAGE_QUAD, SRC_OVER_PREMULTIPLIED, frame.texture(),
                sampling == ImageSampling.NEAREST ? NEAREST : LINEAR, null);
        batcher.writeBox(i, dst.x(), dst.y(), dst.width(), dst.height(), 0, 0, 0, 0);
        stream.put(i + 4, 0, 0, 1, 1);
        stream.put(i + 8, 1, 1, 1, 1);
        // Shared sRGB render targets encode RGB after linear premultiplication: skip both unpremultiply and premultiply.
        int encoding = !frame.premultiplied() ? GPUInstanceLayout.STRAIGHT_ALPHA
                : frame.imported() != null && frame.texture().format() != GPUTextureFormat.RGBA16_FLOAT
                ? (GPUInstanceLayout.STRAIGHT_ALPHA | 2) : 0;
        stream.put(i + 12, opacity, encoding, batcher.skewX(dst.height()), batcher.skewY(dst.width()));
    }

    /// Emits the full-frame color-management resolve pass from an intermediate FP16 target.
    static void emitOutputResolve(BatchStream stream, GPUTexture destination, GPUTexture intermediate,
                                  boolean loadExisting, int width, int height, GPUColorConfig colorConfig,
                                  boolean sawHdrFloatMedia, float scenePeakLuminance) {
        stream.begin(destination, loadExisting ? org.glavo.oruto.spi.gpu.GPULoadOp.load()
                : org.glavo.oruto.spi.gpu.GPULoadOp.dontCare(), 0, 0, width, height);
        int i = stream.add(OUTPUT_RESOLVE, GPUBlendState.SRC, intermediate, NEAREST, null);
        stream.put(i, 0, 0, width, height);
        stream.put(i + 4, 0, 0, (float) width / intermediate.width(), (float) height / intermediate.height());
        int encoding = colorConfig.pqOutput() ? 3
                : (destination.format() == GPUTextureFormat.RGBA16_FLOAT
                        || colorConfig.targetColorSpace() == org.glavo.oruto.spi.host.DisplayColorSpace.EXTENDED_LINEAR_SRGB) ? 2
                : colorConfig.targetColorSpace() == org.glavo.oruto.spi.host.DisplayColorSpace.DISPLAY_P3 ? 1
                : colorConfig.targetColorSpace() == org.glavo.oruto.spi.host.DisplayColorSpace.REC_2020 ? 4 : 0;
        int modeFlags = colorConfig.toneMapping().ordinal()
                | (colorConfig.policy() == org.glavo.oruto.base.color.ColorManagementPolicy.EXACT_BYPASS ? 4 : 0)
                | (encoding << 3);
        float contentPeak = sawHdrFloatMedia ? Float.MAX_VALUE : scenePeakLuminance;
        stream.put(i + 8, colorConfig.targetHeadroom(), contentPeak, colorConfig.sdrWhiteScale(), modeFlags);
        stream.put(i + 12, colorConfig.sdrWhiteNits(), 0f, 0f, 0f);
    }
}
