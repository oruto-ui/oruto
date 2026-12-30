package org.glavo.oruto.scene;

import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;

/// Service-provider interface supplying an optional GPU scene batcher and renderer (for example {@code oruto-render-gpu}).
@FunctionalInterface
@NotNullByDefault
public interface GPUSceneRendererProvider {
    /// Opens a GPU device, paged atlas cache, scene renderer, and swapchain bound to {@code window}.
    GPUSceneSession openSession(Surface window, GPUBackend factory, long atlasBudgetBytes,
                                SubpixelLayout subpixel, GlyphHintingMode hinting);
}
