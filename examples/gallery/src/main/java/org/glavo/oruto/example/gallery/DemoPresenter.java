package org.glavo.oruto.example.gallery;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.app.AppRenderResources;
import org.glavo.oruto.app.SwapchainColorController;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.spi.host.DisplayColorSpace;

import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.PresentationSurfaceResetCapability;
import java.util.function.Consumer;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.host.FallbackSurfacePresenter;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneExternalSurface;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.RemoteGPUCapability;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Routes the primary window to a GPU on request and keeps popups on the software surface.
@NotNullByDefault
public final class DemoPresenter implements SurfacePresenter, AutoCloseable {
    /// Reports whether the selected backend depends on platform dispatch.
    @Override public boolean supportsIndependentPresentation(Surface surface) {
        return surface.supportsIndependentPresentation()
                || (surface != window || fallback == null) && surface.supportsIndependentSoftwarePresentation();
    }

    /// Session lookup shared by CPU and GPU rendering threads.
    volatile @Nullable WindowHostSession session;

    /// Retires detached 3D producers on the presentation thread.
    private @Nullable GPUExternalSurface externalTexture(ExternalSurfaceId id) {
        @Nullable var attached = session;
        if (attached == null) return null;
        if (device != null) attached.drainRetiredExternal3D(device.deviceGeneration());
        return switch (AppRenderResources.externalSurface(attached, id,
                device != null && device.capabilities().supports3DDepthPass())) {
            case null -> null;
            case SceneExternalSurface.PixelSurface px -> new GPUExternalSurface.PixelSurface(px.frame());
            case SceneExternalSurface.SharedSurface sh -> new GPUExternalSurface.SharedSurface(sh.frame());
            case SceneExternalSurface.Rendered3D r3d -> new GPUExternalSurface.Rendered3D(
                    r3d.width(), r3d.height(), r3d.revision(), r3d.producer()::render);
        };
    }

    /// Primary surface, shared with the UI session.
    private final Surface window;
    /// Optional device factory selected by the application.
    private @Nullable GPUBackend hal;
    /// Negotiated per-surface backend, independent of native provider selection.
    private final @Nullable RemoteGPUCapability remote;
    /// Thread-local software presenters so concurrent popup/window render threads never share scratch buffers.
    private final java.util.concurrent.ConcurrentLinkedQueue<CPUSurfacePresenter> cpus = new java.util.concurrent.ConcurrentLinkedQueue<>();
    /// Per-thread software presenter lookup.
    private final ThreadLocal<CPUSurfacePresenter> cpu;
    /// Optional hardware path.
    private volatile @Nullable FallbackSurfacePresenter fallback;
    /// Image and outline adapters.
    private final GPURenderResources resources;
    /// Lazy GPU handles owned by the presentation thread.
    private @Nullable GPUDevice device;
    /// Batch processor.
    private @Nullable GPURenderer renderer;
    /// Primary window presentation queue.
    private volatile @Nullable GPUSwapchain chain;

    /// Uses sRGB demo images with alpha and the same glyph outlines on both paths.
    public DemoPresenter(Surface window, SceneRenderResources data, @Nullable GPUBackend hal) {
        this(window, data, hal, null);
    }

    /// Remote devices can be replaced repeatedly as browser capabilities change.
    public DemoPresenter(Surface window, SceneRenderResources data, @Nullable GPUBackend hal, @Nullable RemoteGPUCapability remote) {
        this.remote = remote;
        active = BackendOption.of(remote != null ? "raster" : hal == null ? "cpu" : hal.backendId());
        this.hal = hal;
        this.window = window;
        // The first flip-model Present permanently disables GDI on its HWND, even after
        // swapchain destruction. Keep the top-level HWND out of the GPU path from frame one.
        if (hal != null && remote == null) resetSurface();
        cpu = ThreadLocal.withInitial(() -> {
            var presenter = new CPUSurfacePresenter(new SceneRenderResources(
                    data.images(), data.glyphs(), data.colors(), id -> AppRenderResources.image(session, id)));
            cpus.add(presenter);
            return presenter;
        });
        resources = new GPURenderResources(data.images(), data.glyphs(), data.colors(), this::externalTexture);
        fallback = hal != null ? new FallbackSurfacePresenter((SurfacePresenter.Sampled) this::gpu, (SurfacePresenter.Sampled) this::recover) : null;
    }

    /// Last effective backend, also readable from the UI thread.
    private volatile BackendOption active;
    /// Retains an explicit raster choice across browser renegotiations.
    private boolean preferRemoteGpu = true;
    /// Invoked on the presenter thread when the effective selection changes.
    private volatile @Nullable Consumer<BackendOption> backendChangeListener;
    /// On-demand swapchain color-space promotion and demotion hysteresis controller.
    private final SwapchainColorController colorController =
            new SwapchainColorController(this::scheduleDemotion, this::publishSwapchainColorMode);
    /// Invoked when the effective swapchain color mode changes.
    private volatile @Nullable Consumer<SwapchainColorMode> swapchainColorModeListener;
    /// Pending UI-thread one-shot deadline for swapchain demotion, or null when unarmed.
    private @Nullable DeadlineHandle demotionHandle;

    /// Returns the backend selected for the next presentation.
    public String activeBackendId() { return active.id(); }

    /// Returns a consistent snapshot of the badge and selection.
    public BackendOption activeBackendOption() { return active; }

    /// Returns the latest effective swapchain presentation color mode.
    public SwapchainColorMode activeSwapchainColorMode() { return colorController.activeMode(); }

    /// Observes both requested transitions and automatic recovery.
    public void setBackendChangeListener(@Nullable Consumer<BackendOption> listener) {
        backendChangeListener = listener;
    }

    /// Observes changes in the active swapchain color mode.
    public void setSwapchainColorModeListener(@Nullable Consumer<SwapchainColorMode> listener) {
        swapchainColorModeListener = listener;
    }

    /// Forwards swapchain mode changes to the optional listener.
    private void publishSwapchainColorMode(SwapchainColorMode mode) {
        @Nullable var listener = swapchainColorModeListener;
        if (listener != null) listener.accept(mode);
    }

    /// Schedules a single UI-thread wakeup when a swapchain demotion deadline expires.
    private void scheduleDemotion(long deadlineNanos) {
        @Nullable var attached = session;
        if (attached == null) return;
        attached.platformHost().eventLoop().post(() -> {
            if (demotionHandle != null) {
                demotionHandle.cancel();
                demotionHandle = null;
            }
            if (attached.runtime().isClosed()) return;
            demotionHandle = attached.runtime().deadlines().scheduleAt(deadlineNanos, () -> {
                demotionHandle = null;
                if (!attached.runtime().isClosed()) {
                    attached.runtime().requestCommit(DirtyDomain.PAINT);
                    window.requestWakeup();
                }
            });
        });
    }

    /// Cancels any armed swapchain demotion deadline on the UI thread.
    private void cancelDemotion() {
        @Nullable var attached = session;
        if (attached == null) return;
        Runnable task = () -> {
            if (demotionHandle != null) {
                demotionHandle.cancel();
                demotionHandle = null;
            }
        };
        if (attached.platformHost().eventLoop().isPlatformThread()) task.run();
        else attached.platformHost().eventLoop().post(task);
    }

    /// Publishes only changes in the effective backend.
    private void activate(String id) {
        if (active.id().equals(id)) return;
        active = BackendOption.of(id);
        var listener = backendChangeListener;
        if (listener != null) listener.accept(active);
    }

    /// Starts a fresh fallback policy for each successful generation.
    private void selectNative(@Nullable GPUBackend factory) {
        hal = factory;
        fallback = factory == null ? null : new FallbackSurfacePresenter((SurfacePresenter.Sampled) this::gpu, (SurfacePresenter.Sampled) this::recover);
        activate(factory == null ? "cpu" : factory.backendId());
    }

    /// Obtains a fresh presentation target for initial GPU use or a backend change.
    private void resetSurface() {
        @Nullable var reset = window.queryCapability(PresentationSurfaceResetCapability.class);
        if (reset != null) reset.resetPresentationSurface();
    }

    /// Maps a negotiated browser remote device to its stable demo backend identifier.
    private static String remoteBackendId(GPUCapabilities caps) {
        if (caps.backendKind() == GPUBackendKind.GLES3) return "webgl2";
        if (caps.adapterName().contains("WebGL2") && caps.adapterName().contains("WebGPU")) return "webgpu+webgl2";
        return "webgpu";
    }

    /// Switches on the presenter thread inside a session barrier. Invalid choices leave the device intact.
    public synchronized BackendSwitchResult switchBackend(String target) {
        if (target.equals(active.id()) && remote == null) return new BackendSwitchResult(false, active, null);
        if (remote != null) {
            boolean isGpuTarget = target.equals("webgpu") || target.equals("webgl2")
                    || target.equals("webgpu+webgl2");
            if (!target.equals("raster") && !isGpuTarget && !target.equals("auto")) {
                return unavailable(target);
            }
            boolean automatic = target.equals("auto");
            boolean ready = remote.isRemoteGPUReady();
            if (isGpuTarget && !ready) return unavailable(target);
            preferRemoteGpu = !target.equals("raster");
            boolean wantGpu = preferRemoteGpu && ready;
            if (wantGpu && active.gpu()) return new BackendSwitchResult(false, active, null);
            if (!wantGpu && active.id().equals("raster")) return new BackendSwitchResult(false, active, null);
            @Nullable var factory = wantGpu ? remote.createRemoteGPUBackend() : null;
            if (wantGpu && factory == null) {
                preferRemoteGpu = automatic;
                return unavailable(target);
            }
            hibernate();
            String id = "raster";
            if (factory != null) {
                try {
                    open(factory);
                    id = remoteBackendId(Objects.requireNonNull(device).capabilities());
                } catch (RuntimeException failure) {
                    closeGPU();
                    preferRemoteGpu = automatic;
                    return new BackendSwitchResult(false, active, "Browser GPU unavailable: " + failure.getMessage());
                }
            }
            activate(id);
            return new BackendSwitchResult(true, active, "Switched to " + active.label());
        }

        @Nullable GPUBackend next;
        try {
            next = OrutoGalleryMain.gpu(target, window.queryCapability(NativeHandleCapability.class));
        } catch (RuntimeException unavailable) {
            return unavailable(target);
        }
        if (active.id().equals(next == null ? "cpu" : next.backendId())) {
            return new BackendSwitchResult(false, active, null);
        }
        var previous = hal;
        try {
            hibernate();
            resetSurface();
            if (next != null) open(next);
        } catch (RuntimeException failure) {
            try {
                closeGPU();
                resetSurface();
                if (previous != null) open(previous);
                selectNative(previous);
            } catch (RuntimeException recovery) {
                closeGPU();
                selectNative(null);
            }
            return new BackendSwitchResult(false, active, "Failed to switch to " + target + ": " + failure.getMessage());
        }
        selectNative(next);
        return new BackendSwitchResult(true, active, "Switched to " + active.label());
    }

    /// Reports rejected selections without altering native resources.
    private BackendSwitchResult unavailable(String target) {
        return new BackendSwitchResult(false, active, "Backend unavailable: " + target);
    }

    /// Releases the flip chain before painting the replacement DIB.
    private boolean recover(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                               @Nullable DamageRegion damage, long presentationId) {
        closeGPU();
        if (remote == null) {
            selectNative(null);
            resetSurface();
        } else {
            activate("raster");
        }
        return presentCPU(surface, scene, pose, null);
    }

    /// Submits the latest physical size or skips a minimized window.
    @Override public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
        return present(surface, scene, damage == null ? null : DamageRegion.of(damage));
    }

    /// Counters belong to the current presentation thread, including popup rendering.
    private final ThreadLocal<@Nullable PresentationMetrics> metrics = new ThreadLocal<>();

    /// Publishes counters only after a successful CPU submission.
    private boolean presentCPU(Surface surface, Scene scene, @Nullable EvaluatedPose pose, @Nullable DamageRegion damage) {
        var presenter = software();
        if (!presenter.present(surface, scene, pose, damage)) return false;
        metrics.set(PresentationMetrics.from(presenter.lastRenderStats()));
        return true;
    }

    /// Reports the most recent work of the selected backend.
    @Override public @Nullable PresentationMetrics lastPresentationMetrics() {
        return metrics.get();
    }

    /// Preserves disjoint damage through the presentation chain.
    @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion damage) {
        return present(surface, scene, null, damage);
    }

    /// Presents sampled values with the default submission identity.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                     @Nullable DamageRegion damage) {
        return present(surface, scene, pose, damage, scene.commitVersion());
    }

    /// Preserves the submission identity across backend boundaries.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                     @Nullable DamageRegion damage, long presentationId) {
        metrics.remove();
        if (surface != window) return presentCPU(surface, scene, pose, damage);
        if (surface.metrics().physicalSize().isEmpty()) return false;
        if (remote != null) return browser(remote, scene, pose, damage, presentationId);
        if (fallback == null) return presentCPU(surface, scene, pose, damage);
        return fallback.present(surface, scene, pose, damage, presentationId);
    }

    /// A busy remote swapchain retries after acknowledgement. Only device loss changes backend.
    private boolean browser(RemoteGPUCapability capability, Scene scene, @Nullable EvaluatedPose pose,
                               @Nullable DamageRegion damage, long presentationId) {
        if (device == null && !capability.isRemoteGPUReady()) activate("raster");
        if (device != null && (device.isLost() || !capability.isRemoteGPUReady())) {
            closeGPU();
            damage = null;
            activate("raster");
            System.out.println("Browser renderer: Raster PNG");
        }
        if (preferRemoteGpu && capability.isRemoteGPUReady()) {
            try {
                if (device == null) {
                    @Nullable var factory = capability.createRemoteGPUBackend();
                    if (factory == null) return presentCPU(window, scene, pose, null);
                    open(factory);
                    var caps = Objects.requireNonNull(device).capabilities();
                    activate(remoteBackendId(caps));
                    damage = null;
                    System.out.println("Browser renderer: " + caps.adapterName());
                }
                return submit(scene, pose, damage, presentationId);
            } catch (GPUDeviceLostException lost) {
                System.out.println("Browser renderer: Raster PNG (" + lost.getMessage() + ")");
                return recover(window, scene, pose, null, presentationId);
            }
        }
        return presentCPU(window, scene, pose, damage);
    }

    /// Allocates a new device generation for the latest surface extent.
    private void open(GPUBackend factory) {
        var size = window.metrics().physicalSize();
        device = factory.createDevice(window);
        renderer = new GPURenderer(device);
        chain = device.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT);
    }

    /// Creates the adapter and presentation queue on first use.
    private boolean gpu(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                               @Nullable DamageRegion damage, long presentationId) {
        if (chain == null) {
            try {
                open(java.util.Objects.requireNonNull(hal));
            } catch (IllegalStateException | UnsupportedOperationException unavailable) {
                System.err.println("GPU backend unavailable: " + unavailable.getMessage());
                return false;
            }
        }
        return submit(scene, pose, damage, presentationId);
    }

    /// Resizes between submissions, never while a backbuffer is acquired.
    private boolean submit(Scene scene, @Nullable EvaluatedPose pose,
                               @Nullable DamageRegion damage, long presentationId) {
        var size = window.metrics().physicalSize();
        if (size.width() != chain.width() || size.height() != chain.height()) {
            chain.resize(size.width(), size.height());
            damage = null;
        }
        // Negotiate color mode before retained-damage skipping so expired demotion deadlines take effect.
        if (colorController.prepareFrame(Objects.requireNonNull(device), Objects.requireNonNull(chain),
                cfg -> Objects.requireNonNull(renderer).configureColor(new GPUColorConfig(
                        cfg.targetColorSpace(), cfg.targetHeadroom(), cfg.sdrWhiteScale(),
                        cfg.toneMapping(), cfg.policy(), cfg.sdrWhiteNits(), cfg.pqOutput())), scene)) {
            damage = null;
        }
        // An unchanged retained surface is already current. Skipping it is not a device failure.
        if (chain.retainsPreviousFrame() && damage != null && damage.intersect(new Rect(0, 0,
                chain.width() / scene.scaleFactor(), chain.height() / scene.scaleFactor())).isEmpty()) return true;
        renderer.configureText(order, hinting);
        return renderer.renderToSwapchain(scene, pose, chain, resources,
                damage == null ? null : damage.bounds(), presentationId) != null;
    }

    /// Smoke runs require real GPU presentation.
    public boolean usingGPU() {
        return chain != null && (remote != null || fallback != null && !fallback.isDegraded());
    }

    /// Releases the entire device generation and software scratch memory.
    @Override public void hibernate() {
        try {
            closeGPU();
        } finally {
            for (var presenter : cpus) presenter.hibernate();
        }
    }

    /// Retires the GPU device generation without tearing down thread-local software presenters.
    private void closeGPU() {
        @Nullable GPUDevice adapter = device;
        @Nullable GPURenderer batches = renderer;
        @Nullable GPUSwapchain queue = chain;
        if (adapter != null && session != null && !adapter.isLost()) {
            try {
                session.releaseExternal3DResources(adapter.deviceGeneration());
            } catch (RuntimeException ignored) {
                // Device loss or teardown race already invalidated cached 3D buffers.
            }
        }
        try (adapter; batches; queue) {
            chain = null;
            renderer = null;
            device = null;
            colorController.reset();
            cancelDemotion();
            if (batches != null) {
                try {
                    batches.collectCompleted();
                } catch (GPUDeviceLostException ignored) {
                    // Device loss already invalidated the pending generation.
                }
            }
        }
    }

    /// Retires the swapchain and thread-local software presenters before the session destroys its HWND.
    @Override public void close() {
        try {
            closeGPU();
        } finally {
            for (var presenter : cpus) presenter.hibernate();
            cpus.clear();
            cpu.remove();
        }
    }

    private volatile SubpixelLayout order = SubpixelLayout.NONE;
    private volatile GlyphHintingMode hinting = GlyphHintingMode.NONE;

    /// Applies the selected text policy to both backends.
    void configureText(boolean lcd, GlyphHintingMode mode) {
        configureText(lcd ? SubpixelLayout.RGB_HORIZONTAL : SubpixelLayout.NONE, mode);
    }

    /// Applies subpixel and hinting policy to both CPU and GPU presenters.
    @Override public void configureText(SubpixelLayout layout, GlyphHintingMode mode) {
        order = layout;
        hinting = mode;
        for (var presenter : cpus) presenter.configureText(layout, mode);
        @Nullable var activeRenderer = renderer;
        if (activeRenderer != null) activeRenderer.configureText(layout, mode);
    }

    /// Updates display color capabilities and color-management policy for CPU and GPU presenters.
    @Override public void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                                         ColorManagementPolicy policy, ToneMappingMode toneMapping) {
        colorController.configure(colorSpace, hdrHeadroom, sdrWhiteNits, policy, toneMapping);
        for (var presenter : cpus) {
            presenter.configureColor(colorController.displayHeadroom(), colorController.sdrWhiteNits(),
                    colorController.toneMapping(), colorController.policy());
        }
    }

    private CPUSurfacePresenter software() {
        var presenter = cpu.get();
        presenter.configureText(order, hinting);
        presenter.configureColor(colorController.displayHeadroom(), colorController.sdrWhiteNits(),
                colorController.toneMapping(), colorController.policy());
        return presenter;
    }
}
