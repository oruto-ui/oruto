package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.render.gpu.GpuImageResolver;
import org.glavo.oruto.render.gpu.GpuRenderer;
import org.glavo.oruto.render.gpu.GpuRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GpuDevice;
import org.glavo.oruto.spi.gpu.GpuDeviceLostException;
import org.glavo.oruto.spi.gpu.GpuSwapchain;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Inline presentation with a single transition to a full software repaint on device loss.
@NotNullByDefault
final class WasmPresenter implements SurfacePresenter, AutoCloseable {
    /// Software path also used when the browser declines the adapter request.
    private final CpuSurfacePresenter cpu;
    /// Same glyph outlines as software presentation.
    private final GpuRenderResources resources;
    /// Owns the external surfaces mounted by this window.
    private @Nullable WindowHostSession session;
    /// Browser device, if negotiated.
    private @Nullable GpuDevice device;
    /// Scene encoder for this device generation.
    private @Nullable GpuRenderer renderer;
    /// Allocated lazily when the canvas is visible and has a nonzero size.
    private @Nullable GpuSwapchain chain;

    /// Shares the application's retirement tracker with the GPU atlas.
    WasmPresenter(RenderResources fonts, ResourceLifecycleTracker tracker, @Nullable GpuDevice device) {
        cpu = new CpuSurfacePresenter(new RenderResources(fonts.images(), fonts.glyphs(), fonts.colors(),
                id -> GallerySurfaces.image(session, id)), 1);
        resources = new GpuRenderResources(GpuImageResolver.EMPTY, fonts.glyphs()::emitOutline, fonts.colors(),
                id -> GallerySurfaces.texture(session, id, true));
        this.device = device;
        if (device != null) renderer = new GpuRenderer(device, tracker);
    }

    /// Attaches the window before its first presentation.
    void attach(WindowHostSession session) {
        this.session = session;
        session.addCloseListener(this::close);
    }

    /// Forwards rectangular repaint requests.
    @Override public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
        return present(surface, scene, damage == null ? null : DamageRegion.of(damage));
    }

    /// WebGPU canvas textures are transient. The software backend retains disjoint dirty regions.
    @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion damage) {
        if (device == null || renderer == null) return cpu.present(surface, scene, damage);
        try {
            if (device.isLost()) throw new GpuDeviceLostException("Canvas device lost");
            if (session != null) session.drainRetiredExternal3d(device.deviceGeneration());
            var size = surface.metrics().physicalSize();
            if (chain == null) {
                chain = device.createSwapchain(surface, size.width(), size.height(), FramePacingConfig.DEFAULT);
            } else if (chain.width() != size.width() || chain.height() != size.height()) {
                chain.resize(size.width(), size.height());
            } else if (damage != null && damage.isEmpty()) {
                return true;
            }
            return renderer.renderToSwapchain(scene, chain, resources, null) != null;
        } catch (GpuDeviceLostException lost) {
            closeGpu();
            return cpu.present(surface, scene, (DamageRegion) null);
        }
    }

    /// Drops GPU resources after retiring the device so no pending fence can block collection.
    private void closeGpu() {
        @Nullable var swapchain = chain;
        @Nullable var batches = renderer;
        @Nullable var adapter = device;
        chain = null;
        renderer = null;
        device = null;
        try (batches; swapchain; adapter) {
            if (session != null && adapter != null) session.releaseExternal3dResources(adapter.deviceGeneration());
        }
    }

    /// Trims cached workspaces without retiring an active device.
    @Override public void hibernate() {
        if (renderer != null) renderer.hibernate();
        cpu.hibernate();
    }

    /// Releases all presentation resources with the window.
    @Override public void close() {
        closeGpu();
        session = null;
        cpu.hibernate();
    }
}
