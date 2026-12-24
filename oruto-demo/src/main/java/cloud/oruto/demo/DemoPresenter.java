package cloud.oruto.demo;

import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.base.resource.VariationCoordinates;
import cloud.oruto.scene.PathSink;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.base.resource.ExternalSurfaceId;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.host.FallbackSurfacePresenter;
import cloud.oruto.core.host.SurfacePresenter;
import cloud.oruto.render.cpu.*;
import cloud.oruto.render.gpu.*;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.surface.FramePacingConfig;
import cloud.oruto.spi.surface.Surface;
import cloud.oruto.spi.surface.RemoteGpuCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Routes the primary window to a GPU on request and keeps popups on the software surface.
@NotNullByDefault
@SuppressWarnings("exports")
public final class DemoPresenter implements SurfacePresenter, AutoCloseable {
    /// Session lookup shared by CPU and GPU rendering threads.
    volatile @Nullable WindowHostSession session;

    /// Borrows an immutable snapshot for the software renderer.
    private @Nullable ImageView externalImage(ExternalSurfaceId id) {
        @Nullable var frame = session == null ? null : session.resolveExternalPixelFrame(id);
        if (frame == null) return null;
        @Nullable var format = switch (frame.format()) {
            case RGBA8_UNORM -> CpuPixelFormat.RGBA8_UNORM;
            case BGRA8_UNORM -> CpuPixelFormat.BGRA8_UNORM;
            default -> null;
        };
        return format == null ? null : new ImageView(frame.pixels(), frame.width(), frame.height(), frame.strideBytes(),
                format, frame.premultipliedAlpha() ? CpuAlphaMode.PREMULTIPLIED : CpuAlphaMode.STRAIGHT, ColorSpace.SRGB);
    }

    /// Resolves imported handles before falling back to pixel rows.
    private @Nullable GpuExternalSurface externalTexture(ExternalSurfaceId id) {
        if (session == null) return null;
        @Nullable var shared = session.resolveExternalSharedFrame(id);
        if (shared != null) return new GpuExternalSurface.SharedSurface(shared);
        @Nullable var frame = session.resolveExternalPixelFrame(id);
        return frame == null ? null : new GpuExternalSurface.PixelSurface(frame);
    }

    /// Primary surface, shared with the UI session.
    private final Surface window;
    /// Optional device factory selected by the application.
    private final @Nullable GpuHal hal;
    /// Negotiated per-surface backend, independent of native provider selection.
    private final @Nullable RemoteGpuCapability remote;
    /// Thread-local software presenters so concurrent popup/window render threads never share scratch buffers.
    private final java.util.concurrent.ConcurrentLinkedQueue<CpuSurfacePresenter> cpus = new java.util.concurrent.ConcurrentLinkedQueue<>();
    /// Per-thread software presenter lookup.
    private final ThreadLocal<CpuSurfacePresenter> cpu;
    /// Optional hardware path.
    private final @Nullable FallbackSurfacePresenter fallback;
    /// Image and outline adapters.
    private final GpuRenderResources resources;
    /// Lazy GPU handles owned by the presentation thread.
    private @Nullable GpuDevice device;
    /// Batch processor.
    private @Nullable GpuRenderer renderer;
    /// Primary window presentation queue.
    private volatile @Nullable GpuSwapchain chain;

    /// Uses sRGB demo images with alpha and the same glyph outlines on both paths.
    public DemoPresenter(Surface window, RenderResources data, @Nullable GpuHal hal) {
        this(window, data, hal, null);
    }

    /// Remote devices can be replaced repeatedly as browser capabilities change.
    DemoPresenter(Surface window, RenderResources data, @Nullable GpuHal hal, @Nullable RemoteGpuCapability remote) {
        this.remote = remote;
        this.hal = hal;
        this.window = window;
        cpu = ThreadLocal.withInitial(() -> {
            var presenter = new CpuSurfacePresenter(new RenderResources(
                    data.images(), data.glyphs(), data.colors(), this::externalImage));
            cpus.add(presenter);
            return presenter;
        });
        resources = new GpuRenderResources(id -> {
            @Nullable var image = data.images().resolve(id);
            if (image == null) return null;
            var format = image.pixelFormat() == CpuPixelFormat.RGBA8_UNORM
                    ? GpuTextureFormat.RGBA8_UNORM : GpuTextureFormat.BGRA8_UNORM;
            return new GpuImageData(image.segment(), image.width(), image.height(), image.strideBytes(),
                    format, image.alphaMode() == CpuAlphaMode.PREMULTIPLIED);
        }, new GpuOutlines(data.glyphs()),
                data.colors(), this::externalTexture);
        fallback = hal != null ? new FallbackSurfacePresenter(this::gpu, this::recover) : null;
    }

    /// Releases the flip chain before painting the replacement DIB.
    private boolean recover(Surface surface, Scene scene, @Nullable Rect damage) {
        close();
        return cpu.get().present(surface, scene, damage);
    }

    /// Submits the latest physical size or skips a minimized window.
    @Override public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
        if (surface != window) return cpu.get().present(surface, scene, damage);
        if (surface.metrics().physicalSize().isEmpty()) return false;
        if (remote != null) return browser(remote, scene, damage);
        if (fallback == null) return cpu.get().present(surface, scene, damage);
        return fallback.present(surface, scene, damage);
    }

    /// A busy remote swapchain retries after acknowledgement. Only device loss changes backend.
    private boolean browser(RemoteGpuCapability capability, Scene scene, @Nullable Rect damage) {
        if (device != null && (device.isLost() || !capability.isRemoteGpuReady())) {
            close();
            damage = null;
            System.out.println("Browser renderer: Raster PNG");
        }
        if (capability.isRemoteGpuReady()) {
            try {
                if (device == null) {
                    @Nullable var factory = capability.createRemoteGpuHal();
                    if (factory == null) return cpu.get().present(window, scene, null);
                    open(factory);
                    damage = null;
                    System.out.println("Browser renderer: WebGPU");
                }
                return submit(scene, damage);
            } catch (GpuDeviceLostException lost) {
                System.out.println("Browser renderer: Raster PNG (" + lost.getMessage() + ")");
                return recover(window, scene, null);
            }
        }
        return cpu.get().present(window, scene, damage);
    }

    /// Allocates a new device generation for the latest surface extent.
    private void open(GpuHal factory) {
        var size = window.metrics().physicalSize();
        device = factory.createDevice();
        renderer = new GpuRenderer(device);
        chain = device.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT);
    }

    /// Creates the adapter and presentation queue on first use.
    private boolean gpu(Surface surface, Scene scene, @Nullable Rect damage) {
        if (chain == null) {
            try {
                open(java.util.Objects.requireNonNull(hal));
            } catch (IllegalStateException | UnsupportedOperationException unavailable) {
                System.err.println("GPU backend unavailable: " + unavailable.getMessage());
                return false;
            }
        }
        return submit(scene, damage);
    }

    /// Resizes between submissions, never while a backbuffer is acquired.
    private boolean submit(Scene scene, @Nullable Rect damage) {
        var size = window.metrics().physicalSize();
        if (size.width() != chain.width() || size.height() != chain.height()) {
            chain.resize(size.width(), size.height());
            damage = null;
        }
        // An unchanged retained surface is already current. Skipping it is not a device failure.
        if (chain.retainsPreviousFrame() && damage != null && damage.intersect(new Rect(0, 0,
                chain.width() / scene.scaleFactor(), chain.height() / scene.scaleFactor())).isEmpty()) return true;
        return renderer.renderToSwapchain(scene, chain, resources, damage) != null;
    }

    /// Smoke runs require real GPU presentation.
    public boolean usingGpu() {
        return chain != null && (remote != null || fallback != null && !fallback.isDegraded());
    }

    /// Releases the entire device generation and software scratch memory.
    @Override public void hibernate() {
        try {
            close();
        } finally {
            for (var presenter : cpus) presenter.hibernate();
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

    /// Keeps the normalized variation instance identical on the CPU and GPU.
    @NotNullByDefault
    private record GpuOutlines(GlyphOutlineResolver source) implements GpuGlyphOutlineResolver {
        /// Emits a default design.
        @Override public boolean emitOutline(FontResourceId id, int glyph, float size, PathSink sink) {
            return source.emitOutline(id, glyph, size, sink);
        }

        /// Emits the design selected during shaping.
        @Override public boolean emitOutline(FontResourceId id, int glyph, float size,
                                             VariationCoordinates coordinates, PathSink sink) {
            return source.emitOutline(id, glyph, size, coordinates, sink);
        }
    }
}
