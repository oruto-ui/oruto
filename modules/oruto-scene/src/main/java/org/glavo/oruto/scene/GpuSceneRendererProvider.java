package org.glavo.oruto.scene;

import org.glavo.oruto.spi.gpu.GpuHal;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;

/// Service-provider interface supplying an optional GPU scene batcher and renderer (for example {@code oruto-render-gpu}).
@FunctionalInterface
@NotNullByDefault
public interface GpuSceneRendererProvider {
    /// Opens a GPU device, paged atlas cache, scene renderer, and swapchain bound to {@code window}.
    GpuSceneSession openSession(Surface window, GpuHal factory, long atlasBudgetBytes,
                                SubpixelLayout subpixel, GlyphHintingMode hinting);
}
