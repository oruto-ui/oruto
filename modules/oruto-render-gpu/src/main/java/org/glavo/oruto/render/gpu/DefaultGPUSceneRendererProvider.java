package org.glavo.oruto.render.gpu;

import org.glavo.oruto.render.gpu.internal.PagedAtlasCache;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.GPUSceneRendererProvider;
import org.glavo.oruto.scene.GPUSceneSession;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.resource.SceneColorConfig;
import org.glavo.oruto.scene.resource.SceneExternalSurface;
import org.glavo.oruto.scene.resource.SceneExternalSurfaceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUDeviceLostException;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUSwapchain;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// ServiceLoader provider exposing the hardware GPU scene batcher through {@link GPUSceneRendererProvider}.
@NotNullByDefault
public final class DefaultGPUSceneRendererProvider implements GPUSceneRendererProvider {
    /// Public no-arg constructor for {@link java.util.ServiceLoader}.
    public DefaultGPUSceneRendererProvider() {}

    /// Opens a GPU device generation, paged atlas cache, scene renderer, and swapchain for {@code window}.
    @Override
    public GPUSceneSession openSession(Surface window, GPUBackend factory, long atlasBudgetBytes,
                                       SubpixelLayout subpixel, GlyphHintingMode hinting) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(factory, "factory");
        Objects.requireNonNull(subpixel, "subpixel");
        Objects.requireNonNull(hinting, "hinting");
        var size = window.metrics().physicalSize();
        var device = factory.createDevice(window);
        @Nullable PagedAtlasCache atlas = null;
        @Nullable GPURenderer renderer = null;
        @Nullable GPUSwapchain swapchain = null;
        try {
            atlas = new PagedAtlasCache(device, new ResourceLifecycleTracker(), atlasBudgetBytes);
            renderer = new GPURenderer(atlas);
            renderer.configureText(subpixel, hinting);
            swapchain = device.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT);
            return new Session(device, atlas, renderer, swapchain);
        } catch (RuntimeException | Error ex) {
            @Nullable PagedAtlasCache toCloseAtlas = atlas;
            @Nullable GPURenderer toCloseRenderer = renderer;
            @Nullable GPUSwapchain toCloseSwapchain = swapchain;
            try (device; toCloseAtlas; toCloseRenderer; toCloseSwapchain) {
                throw ex;
            }
        }
    }

    /// Adapts a renderer-agnostic external surface frame into {@link GPUExternalSurface}.
    private static @Nullable GPUExternalSurface adaptExternal(@Nullable SceneExternalSurface surface) {
        return switch (surface) {
            case null -> null;
            case SceneExternalSurface.PixelSurface px -> new GPUExternalSurface.PixelSurface(px.frame());
            case SceneExternalSurface.PlanarYUVSurface yuv -> {
                @Nullable var fallback = yuv.frame().pixelFallback();
                @Nullable var frame = fallback == null ? null : fallback.get();
                yield frame == null ? null : new GPUExternalSurface.PixelSurface(frame);
            }
            case SceneExternalSurface.SharedSurface sh -> new GPUExternalSurface.SharedSurface(sh.frame());
            case SceneExternalSurface.Rendered3D r3d ->
                    new GPUExternalSurface.Rendered3D(r3d.width(), r3d.height(), r3d.revision(), r3d.producer()::render);
        };
    }

    /// Active GPU generation owned by one window presenter.
    @NotNullByDefault
    private static final class Session implements GPUSceneSession {
        /// Active GPU device.
        private final GPUDevice device;
        /// Shared paged atlas cache for this generation.
        private final PagedAtlasCache atlas;
        /// Scene batcher and encoder.
        private final GPURenderer renderer;
        /// Bound window swapchain.
        private final GPUSwapchain swapchain;

        /// Wraps allocated GPU resources.
        Session(GPUDevice device, PagedAtlasCache atlas, GPURenderer renderer, GPUSwapchain swapchain) {
            this.device = device;
            this.atlas = atlas;
            this.renderer = renderer;
            this.swapchain = swapchain;
        }

        @Override public GPUDevice device() { return device; }
        @Override public GPUSwapchain swapchain() { return swapchain; }

        @Override public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
            renderer.configureText(layout, hinting);
        }

        @Override public void configureColor(SceneColorConfig config) {
            renderer.configureColor(new GPUColorConfig(
                    config.targetColorSpace(), config.targetHeadroom(), config.sdrWhiteScale(),
                    config.toneMapping(), config.policy(), config.sdrWhiteNits(), config.pqOutput()));
        }

        @Override
        public boolean renderToSwapchain(Scene scene, @Nullable EvaluatedPose pose, @Nullable Rect logicalDamage,
                                         long presentationId, SceneRenderResources resources,
                                         SceneExternalSurfaceResolver externals) {
            var gpuResources = new GPURenderResources(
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
                } catch (GPUDeviceLostException ignored) {
                    // Device loss already retired pending frames.
                }
            }
        }
    }
}
