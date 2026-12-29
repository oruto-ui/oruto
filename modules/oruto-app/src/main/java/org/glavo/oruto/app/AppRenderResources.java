package org.glavo.oruto.app;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.render.gpu.GpuExternalSurface;
import org.glavo.oruto.render.gpu.GpuExternalSurfaceResolver;
import org.glavo.oruto.render.gpu.GpuRenderResources;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shares image, font, and external frame resolution between software and GPU presenters.
@NotNullByDefault
public final class AppRenderResources {
    /// Static adapters only.
    private AppRenderResources() {}

    /// Bridges scene resource lookup into the GPU presenter contract.
    public static GpuRenderResources gpu(SceneRenderResources resources, GpuExternalSurfaceResolver externals) {
        return new GpuRenderResources(resources.images(), resources.glyphs(), resources.colors(), externals);
    }

    /// Borrows an immutable snapshot for the software renderer.
    public static @Nullable SceneImageView image(@Nullable WindowHostSession session, ExternalSurfaceId id) {
        @Nullable var frame = session == null ? null : session.resolveExternalPixelFrame(id);
        if (frame == null) return null;
        @Nullable var format = switch (frame.format()) {
            case RGBA8_UNORM -> ScenePixelFormat.RGBA8_UNORM;
            case BGRA8_UNORM -> ScenePixelFormat.BGRA8_UNORM;
            default -> null;
        };
        return format == null ? null : new SceneImageView(frame.pixels(), frame.width(), frame.height(),
                frame.strideBytes(), format,
                frame.premultipliedAlpha() ? SceneAlphaMode.PREMULTIPLIED : SceneAlphaMode.STRAIGHT,
                ColorSpace.SRGB);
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
}
