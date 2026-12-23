package cloud.oruto.demo;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.host.FallbackSurfacePresenter;
import cloud.oruto.core.host.SurfacePresenter;
import cloud.oruto.render.cpu.*;
import cloud.oruto.render.gpu.*;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.surface.FramePacingConfig;
import cloud.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Routes the primary window to a GPU on request and keeps popups on the software surface.
@NotNullByDefault
@SuppressWarnings("exports")
public final class DemoPresenter implements SurfacePresenter, AutoCloseable {
    /// Primary surface, shared with the UI session.
    private final Surface window;
    /// Optional device factory selected by the application.
    private final @Nullable GpuHal hal;
    /// Software presenter for popups and recovery.
    private final CpuSurfacePresenter cpu;
    /// Optional hardware path.
    private final @Nullable FallbackSurfacePresenter fallback;
    /// Image and outline adapters.
    private final GpuRenderResources resources;
    /// Lazy GPU handles, owned by the inline presentation thread.
    private @Nullable GpuDevice device;
    /// Batch processor.
    private @Nullable GpuRenderer renderer;
    /// Primary window presentation queue.
    private @Nullable GpuSwapchain chain;

    /// Uses sRGB demo images with alpha and the same glyph outlines on both paths.
    public DemoPresenter(Surface window, RenderResources data, @Nullable GpuHal hal) {
        this.hal = hal;
        this.window = window;
        cpu = new CpuSurfacePresenter(data);
        resources = new GpuRenderResources(id -> {
            @Nullable var image = data.images().resolve(id);
            if (image == null) return null;
            var format = image.pixelFormat() == CpuPixelFormat.RGBA8_UNORM
                    ? GpuTextureFormat.RGBA8_UNORM : GpuTextureFormat.BGRA8_UNORM;
            return new GpuImageData(image.segment(), image.width(), image.height(), image.strideBytes(),
                    format, image.alphaMode() == CpuAlphaMode.PREMULTIPLIED);
        }, data.glyphs()::emitOutline, data.colors());
        fallback = hal != null ? new FallbackSurfacePresenter(this::gpu, this::recover) : null;
    }

    /// Releases the flip chain before painting the replacement DIB.
    private boolean recover(Surface surface, Scene scene, @Nullable Rect damage) {
        close();
        return cpu.present(surface, scene, damage);
    }

    /// Submits the latest physical size or skips a minimized window.
    @Override public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
        if (surface != window || fallback == null) return cpu.present(surface, scene, damage);
        if (surface.metrics().physicalSize().isEmpty()) return false;
        return fallback.present(surface, scene, damage);
    }

    /// Creates the adapter and presentation queue on first use.
    private boolean gpu(Surface surface, Scene scene, @Nullable Rect damage) {
        var size = surface.metrics().physicalSize();
        if (chain == null) {
            try {
                device = java.util.Objects.requireNonNull(hal).createDevice();
                renderer = new GpuRenderer(device);
                chain = device.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT);
            } catch (IllegalStateException | UnsupportedOperationException unavailable) {
                System.err.println("GPU backend unavailable: " + unavailable.getMessage());
                return false;
            }
        } else if (size.width() != chain.width() || size.height() != chain.height()) {
            chain.resize(size.width(), size.height());
        }
        return renderer.renderToSwapchain(scene, chain, resources, damage) != null;
    }

    /// Smoke runs require real GPU presentation.
    public boolean usingGpu() {
        return chain != null && fallback != null && !fallback.isDegraded();
    }

    /// Releases the entire device generation and software scratch memory.
    @Override public void hibernate() {
        try {
            close();
        } finally {
            cpu.hibernate();
        }
    }

    /// Retires the swapchain before the session destroys its HWND.
    @Override public void close() {
        @Nullable GpuDevice adapter = device;
        @Nullable GpuRenderer batches = renderer;
        @Nullable GpuSwapchain queue = chain;
        try (adapter; batches; queue) {
            chain = null;
            renderer = null;
            device = null;
        }
    }
}
