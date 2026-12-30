package org.glavo.oruto.scene;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.resource.SceneColorConfig;
import org.glavo.oruto.scene.resource.SceneExternalSurfaceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUSwapchain;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Live GPU device generation encapsulating atlas storage, scene batching, and swapchain ownership.
@NotNullByDefault
public interface GPUSceneSession extends AutoCloseable {
    /// Returns the active GPU device for this generation.
    GPUDevice device();

    /// Returns the swapchain bound to this session's window surface.
    GPUSwapchain swapchain();

    /// Updates text subpixel layout and hinting policy for subsequent frames.
    void configureText(SubpixelLayout layout, GlyphHintingMode hinting);

    /// Updates output color-management settings before rendering the next frame.
    void configureColor(SceneColorConfig config);

    /// Submits one scene frame to {@link #swapchain()}. Returns {@code true} when submitted.
    boolean renderToSwapchain(Scene scene, @Nullable EvaluatedPose pose, @Nullable Rect logicalDamage,
                              long presentationId, SceneRenderResources resources,
                              SceneExternalSurfaceResolver externals);

    /// Releases the swapchain, atlas cache, renderer, and device generation.
    @Override
    void close();
}
