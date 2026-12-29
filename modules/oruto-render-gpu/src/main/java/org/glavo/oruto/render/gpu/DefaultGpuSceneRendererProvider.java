package org.glavo.oruto.render.gpu;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.GpuSceneRendererProvider;
import org.glavo.oruto.scene.GpuSceneSession;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.resource.SceneColorConfig;
import org.glavo.oruto.scene.resource.SceneExternalSurface;
import org.glavo.oruto.scene.resource.SceneExternalSurfaceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GpuDevice;
import org.glavo.oruto.spi.gpu.GpuDeviceLostException;
import org.glavo.oruto.spi.gpu.GpuHal;
import org.glavo.oruto.spi.gpu.GpuSwapchain;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// ServiceLoader provider exposing the hardware GPU scene batcher through {@link GpuSceneRendererProvider}.
@NotNullByDefault
public final class DefaultGpuSceneRendererProvider implements GpuSceneRendererProvider {
    /// Public no-arg constructor for {@link java.util.ServiceLoader}.
    public DefaultGpuSceneRendererProvider() {}

    /// Opens a GPU device generation, paged atlas cache, scene renderer, and swapchain for {@code window}.
    @Override
    public GpuSceneSession openSession(Surface window, GpuHal factory, long atlasBudgetBytes,
                                       SubpixelLayout subpixel, GlyphHintingMode hinting) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(factory, "factory");
        Objects.requireNonNull(subpixel, "subpixel");
        Objects.requireNonNull(hinting, "hinting");
        var size = window.metrics().physicalSize();
        var device = factory.createDevice(window);
        @Nullable PagedAtlasCache atlas = null;
        @Nullable GpuRenderer renderer = null;
        @Nullable GpuSwapchain swapchain = null;
        try {
            atlas = new PagedAtlasCache(device, new ResourceLifecycleTracker(), atlasBudgetBytes);
            renderer = new GpuRenderer(atlas);
            renderer.configureText(subpixel, hinting);
            swapchain = device.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT);
            return new Session(device, atlas, renderer, swapchain);
        } catch (RuntimeException | Error ex) {
            @Nullable PagedAtlasCache toCloseAtlas = atlas;
            @Nullable GpuRenderer toCloseRenderer = renderer;
            @Nullable GpuSwapchain toCloseSwapchain = swapchain;
            try (device; toCloseAtlas; toCloseRenderer; toCloseSwapchain) {
                throw ex;
            }
        }
    }

    /// Adapts a renderer-agnostic external surface frame into {@link GpuExternalSurface}.
    private static @Nullable GpuExternalSurface adaptExternal(@Nullable SceneExternalSurface surface) {
        return switch (surface) {
            case null -> null;
            case SceneExternalSurface.PixelSurface px -> new GpuExternalSurface.PixelSurface(px.frame());
            case SceneExternalSurface.SharedSurface sh -> new GpuExternalSurface.SharedSurface(sh.frame());
            case SceneExternalSurface.Rendered3d r3d ->
                    new GpuExternalSurface.Rendered3d(r3d.width(), r3d.height(), r3d.revision(), r3d.producer()::render);
        };
    }

    /// Active GPU generation owned by one window presenter.
    @NotNullByDefault
    private static final class Session implements GpuSceneSession {
        /// Active GPU device.
        private final GpuDevice device;
        /// Shared paged atlas cache for this generation.
        private final PagedAtlasCache atlas;
        /// Scene batcher and encoder.
        private final GpuRenderer renderer;
        /// Bound window swapchain.
        private final GpuSwapchain swapchain;

        /// Wraps allocated GPU resources.
        Session(GpuDevice device, PagedAtlasCache atlas, GpuRenderer renderer, GpuSwapchain swapchain) {
            this.device = device;
            this.atlas = atlas;
            this.renderer = renderer;
            this.swapchain = swapchain;
        }

        @Override public GpuDevice device() { return device; }
        @Override public GpuSwapchain swapchain() { return swapchain; }

        @Override public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
            renderer.configureText(layout, hinting);
        }

        @Override public void configureColor(SceneColorConfig config) {
            renderer.configureColor(new GpuColorConfig(
                    config.targetColorSpace(), config.targetHeadroom(), config.sdrWhiteScale(),
                    config.toneMapping(), config.policy(), config.sdrWhiteNits(), config.pqOutput()));
        }

        @Override
        public boolean renderToSwapchain(Scene scene, @Nullable EvaluatedPose pose, @Nullable Rect logicalDamage,
                                         long presentationId, SceneRenderResources resources,
                                         SceneExternalSurfaceResolver externals) {
            var gpuResources = new GpuRenderResources(
                    resources.images(),
                    resources.glyphs(),
                    resources.colors(),
                    (ExternalSurfaceId id) -> adaptExternal(externals.resolve(id)));
            return renderer.renderToSwapchain(scene, pose, swapchain, gpuResources,
                    logicalDamage, presentationId) != null;
        }

        @Override public void close() {
            try (device; atlas; renderer; swapchain) {
                atlas.purgeAll();
                try {
                    renderer.collectCompleted();
                } catch (GpuDeviceLostException ignored) {
                    // Device loss already retired pending frames.
                }
            }
        }
    }
}
