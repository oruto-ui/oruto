package org.glavo.oruto.app;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.render.cpu.CpuAlphaMode;
import org.glavo.oruto.render.cpu.CpuPixelFormat;
import org.glavo.oruto.render.cpu.GlyphOutlineResolver;
import org.glavo.oruto.render.cpu.ImageView;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.render.gpu.GpuExternalSurface;
import org.glavo.oruto.render.gpu.GpuExternalSurfaceResolver;
import org.glavo.oruto.render.gpu.GpuGlyphOutlineResolver;
import org.glavo.oruto.render.gpu.GpuImageData;
import org.glavo.oruto.render.gpu.GpuRenderResources;
import org.glavo.oruto.scene.GlyphBlueZones;
import org.glavo.oruto.scene.PathSink;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shares image, font and external frame resolution between software and GPU presenters.
@NotNullByDefault
public final class AppRenderResources {
    /// Static adapters only.
    private AppRenderResources() {}

    /// Preserves glyph variations, hinting and image alpha mode across backends.
    public static GpuRenderResources gpu(RenderResources resources, GpuExternalSurfaceResolver externals) {
        return new GpuRenderResources(
                id -> {
                    @Nullable var image = resources.images().resolve(id);
                    if (image == null) return null;
                    var format = switch (image.pixelFormat()) {
                        case RGBA8_UNORM -> GpuTextureFormat.RGBA8_UNORM;
                        case BGRA8_UNORM -> GpuTextureFormat.BGRA8_UNORM;
                        case RGBA16_FLOAT -> GpuTextureFormat.RGBA16_FLOAT;
                        default -> null;
                    };
                    if (format == null) return null;
                    return new GpuImageData(image.segment(), image.width(), image.height(),
                            image.strideBytes(), format, image.alphaMode() == CpuAlphaMode.PREMULTIPLIED,
                            image.colorSpace());
                },
                new OutlinesAdapter(resources.glyphs()),
                resources.colors(),
                externals);
    }

    /// Borrows an immutable snapshot for the software renderer.
    public static @Nullable ImageView image(@Nullable WindowHostSession session, ExternalSurfaceId id) {
        @Nullable var frame = session == null ? null : session.resolveExternalPixelFrame(id);
        if (frame == null) return null;
        @Nullable var format = switch (frame.format()) {
            case RGBA8_UNORM -> CpuPixelFormat.RGBA8_UNORM;
            case BGRA8_UNORM -> CpuPixelFormat.BGRA8_UNORM;
            default -> null;
        };
        return format == null ? null : new ImageView(frame.pixels(), frame.width(), frame.height(), frame.strideBytes(),
                format, frame.premultipliedAlpha() ? CpuAlphaMode.PREMULTIPLIED : CpuAlphaMode.STRAIGHT, ColorSpace.SRGB);
    }

    /// Resolves depth-tested passes and shared textures before requesting software pixels.
    public static @Nullable GpuExternalSurface texture(@Nullable WindowHostSession session, ExternalSurfaceId id,
                                                boolean depthPass) {
        if (session == null) return null;
        if (depthPass) {
            @Nullable var scene = session.resolveExternal3dFrame(id);
            if (scene != null) {
                return new GpuExternalSurface.Rendered3d(scene.width(), scene.height(), scene.revision(),
                        scene.producer()::render);
            }
        }
        @Nullable var shared = session.resolveExternalSharedFrame(id);
        if (shared != null) return new GpuExternalSurface.SharedSurface(shared);
        @Nullable var pixels = session.resolveExternalPixelFrame(id);
        return pixels == null ? null : new GpuExternalSurface.PixelSurface(pixels);
    }

    /// Bridges CPU glyph outline lookup into the GPU renderer contract.
    @NotNullByDefault
    private record OutlinesAdapter(GlyphOutlineResolver source) implements GpuGlyphOutlineResolver {
        /// Shares the CPU resolver's choice of light outline.
        @Override public boolean supportsNativeLightHinting(FontResourceId id) {
            return source.supportsNativeLightHinting(id);
        }

        /// Reports support for pre-flattening light hinting.
        @Override public boolean supportsAutoLightHinting(FontResourceId id) {
            return source.supportsAutoLightHinting(id);
        }

        /// Emits a fitted outline at the requested physical size.
        @Override public boolean emitAutoLightOutline(FontResourceId id, int gid, float ppem,
                                                      VariationCoordinates coords, PathSink sink) {
            return source.emitAutoLightOutline(id, gid, ppem, coords, sink);
        }

        /// Preserves the CPU provider's unhinted mask capability.
        @Override public boolean supportsUnhintedRasterOutlines() {
            return source.supportsUnhintedRasterOutlines();
        }

        /// Forwards unhinted device outlines without snapping the pen.
        @Override public boolean emitUnhintedRasterOutline(FontResourceId id, int gid, float ppem,
                                                           VariationCoordinates coords, PathSink sink) {
            return source.emitUnhintedRasterOutline(id, gid, ppem, coords, sink);
        }

        /// Preserves the face-specific device policy.
        @Override public boolean supportsNativeHinting(FontResourceId id, float ppem) {
            return source.supportsNativeHinting(id, ppem);
        }

        /// Forwards physical-pixel outlines unchanged.
        @Override public boolean emitHintedOutline(FontResourceId id, int gid, float ppem,
                                                   VariationCoordinates coords, PathSink sink) {
            return source.emitHintedOutline(id, gid, ppem, coords, sink);
        }

        /// Prepares vertical hinting metrics for the active glyph batch.
        @Override
        public void beginHinting(FontResourceId id, float ppem, float baseline, GlyphBlueZones lines) {
            source.beginHinting(id, ppem, baseline, lines);
        }

        /// Emits default glyph outlines.
        @Override
        public boolean emitOutline(FontResourceId id, int glyph, float size, PathSink sink) {
            return source.emitOutline(id, glyph, size, sink);
        }

        /// Emits variable-axis glyph outlines.
        @Override
        public boolean emitOutline(FontResourceId id, int glyph, float size,
                                   VariationCoordinates coordinates, PathSink sink) {
            return source.emitOutline(id, glyph, size, coordinates, sink);
        }
    }
}
