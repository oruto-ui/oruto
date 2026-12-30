package org.glavo.oruto.render.cpu;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.scene.SceneSurfacePresenter;
import org.glavo.oruto.scene.SoftwareRendererProvider;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;

/// ServiceLoader provider exposing the pure-Java CPU tile rasterizer through {@link SoftwareRendererProvider}.
@NotNullByDefault
public final class CPUSoftwareRendererProvider implements SoftwareRendererProvider {
    /// Public no-arg constructor for {@link java.util.ServiceLoader}.
    public CPUSoftwareRendererProvider() {}

    /// Creates a new software surface presenter backed by {@code resources}.
    @Override
    public SceneSurfacePresenter createSurfacePresenter(SceneRenderResources resources) {
        return new CPUSurfacePresenter(resources);
    }

    /// Renders {@code scene} into an opaque RGBA8 sRGB buffer.
    @Override
    public void renderToBuffer(Scene scene, SceneRenderResources resources,
                               MemorySegment rgbaBuffer, int width, int height, int strideBytes) {
        renderToBuffer(scene, resources, rgbaBuffer, width, height, strideBytes, SceneAlphaMode.OPAQUE);
    }

    /// Renders {@code scene} into an RGBA8 sRGB buffer using the requested alpha mode.
    @Override
    public void renderToBuffer(Scene scene, SceneRenderResources resources,
                               MemorySegment rgbaBuffer, int width, int height, int strideBytes,
                               SceneAlphaMode alphaMode) {
        var target = CPURenderTarget.of(rgbaBuffer, width, height, strideBytes,
                ScenePixelFormat.RGBA8_UNORM, alphaMode, ColorSpace.SRGB);
        new CPURenderer().render(scene, target, resources);
    }
}
