package org.glavo.oruto.app;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneExternalSurface;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shares image and external frame resolution between software and GPU presenters without hard renderer couplings.
@NotNullByDefault
public final class AppRenderResources {
    /// Static adapters only.
    private AppRenderResources() {}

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

    /// Resolves depth-tested 3D passes, planar YUV frames, and shared textures before falling back to pixel frames.
    public static @Nullable SceneExternalSurface externalSurface(@Nullable WindowHostSession session,
                                                                 ExternalSurfaceId id, boolean depthPass) {
        if (session == null) return null;
        if (depthPass) {
            @Nullable var scene = session.resolveExternal3DFrame(id);
            if (scene != null) {
                return new SceneExternalSurface.Rendered3D(scene.width(), scene.height(), scene.revision(),
                        scene.producer());
            }
        }
        @Nullable var yuv = session.resolveExternalPlanarYUVFrame(id);
        if (yuv != null) return new SceneExternalSurface.PlanarYUVSurface(yuv);
        @Nullable var shared = session.resolveExternalSharedFrame(id);
        if (shared != null) return new SceneExternalSurface.SharedSurface(shared);
        @Nullable var pixels = session.resolveExternalPixelFrame(id);
        return pixels == null ? null : new SceneExternalSurface.PixelSurface(pixels);
    }
}
