package org.glavo.oruto.scene;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;

/// Service-provider interface supplying an optional software scene rasterizer (for example {@code oruto-render-cpu}).
@NotNullByDefault
public interface SoftwareRendererProvider {
    /// Creates a stateful surface presenter bound to {@code resources}.
    SceneSurfacePresenter createSurfacePresenter(SceneRenderResources resources);

    /// Creates a surface presenter with empty resources for scratch-only worker pools.
    default SceneSurfacePresenter createSurfacePresenter() {
        return createSurfacePresenter(SceneRenderResources.EMPTY);
    }

    /// Renders {@code scene} into an opaque RGBA8 sRGB memory buffer using the given byte stride.
    void renderToBuffer(Scene scene, SceneRenderResources resources,
                        MemorySegment rgbaBuffer, int width, int height, int strideBytes);

    /// Renders {@code scene} into an RGBA8 sRGB memory buffer using the requested alpha mode.
    default void renderToBuffer(Scene scene, SceneRenderResources resources,
                                MemorySegment rgbaBuffer, int width, int height, int strideBytes,
                                SceneAlphaMode alphaMode) {
        renderToBuffer(scene, resources, rgbaBuffer, width, height, strideBytes);
    }
}
