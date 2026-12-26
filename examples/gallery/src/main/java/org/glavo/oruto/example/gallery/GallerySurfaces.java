package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.render.cpu.CpuAlphaMode;
import org.glavo.oruto.render.cpu.CpuPixelFormat;
import org.glavo.oruto.render.cpu.ImageView;
import org.glavo.oruto.render.gpu.GpuExternalSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// External chart and widget surfaces shared by desktop and browser presenters.
@NotNullByDefault
final class GallerySurfaces {
    /// No instances.
    private GallerySurfaces() {}

    /// Borrows an immutable snapshot for the software renderer.
    static @Nullable ImageView image(@Nullable WindowHostSession session, ExternalSurfaceId id) {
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
    static @Nullable GpuExternalSurface texture(@Nullable WindowHostSession session, ExternalSurfaceId id,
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
