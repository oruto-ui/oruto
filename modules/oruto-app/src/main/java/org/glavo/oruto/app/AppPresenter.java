package org.glavo.oruto.app;

import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.core.host.FallbackSurfacePresenter;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.SharedRenderPool;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.render.gpu.GpuExternalSurface;
import org.glavo.oruto.render.gpu.GpuRenderResources;
import org.glavo.oruto.render.gpu.GpuRenderer;
import org.glavo.oruto.render.gpu.PagedAtlasCache;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GpuBackendKind;
import org.glavo.oruto.spi.gpu.GpuCapabilities;
import org.glavo.oruto.spi.gpu.GpuDevice;
import org.glavo.oruto.spi.gpu.GpuDeviceLostException;
import org.glavo.oruto.spi.gpu.GpuHal;
import org.glavo.oruto.spi.gpu.GpuSwapchain;
import org.glavo.oruto.spi.gpu.SwapchainColorMode;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PresentationSurfaceResetCapability;
import org.glavo.oruto.spi.surface.RemoteGpuCapability;
import org.glavo.oruto.spi.surface.Surface;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Universal per-window presenter supporting native GPU backends, browser remote WebGPU/WebGL2,
/// offscreen 3D/shared/pixel external surfaces, thread-local CPU popups, and zero-crash CPU fallback.
@NotNullByDefault
public final class AppPresenter implements SurfacePresenter, AutoCloseable {
    /// Reports whether the selected backend depends on platform dispatch.
    @Override public boolean supportsIndependentPresentation(Surface surface) {
        return surface.supportsIndependentPresentation()
                || (surface != window || fallback == null) && surface.supportsIndependentSoftwarePresentation();
    }

    /// UI thread that owns the exposed reactive backend signals.
    private final Thread ownerThread = Thread.currentThread();
    /// Primary surface eligible for GPU swapchain presentation.
    private final Surface window;
    /// Native device factories in selection order.
    private final @Unmodifiable List<GpuHal> candidates;
    /// Current factory, retained across hibernation.
    private int candidateIndex;
    /// Optional browser remote GPU capability for WebGPU/WebGL2 negotiation.
    private final @Nullable RemoteGpuCapability remote;
    /// GPU atlas cache budget in bytes (clamped to {@link AppLaunchConfig#MIN_ATLAS_BUDGET_BYTES}).
    private final long atlasBudgetBytes;
    /// Pool workers retain scratch only, never session-specific resolvers.
    private static final ThreadLocal<CpuSurfacePresenter> POOLED_CPU = ThreadLocal.withInitial(CpuSurfacePresenter::new);
    /// Borrowed only for the duration of a software submission.
    private final SceneRenderResources cpuResources;
    /// Thread-local software presenters so concurrent popup/window threads never share scratch buffers.
    private final ConcurrentLinkedQueue<CpuSurfacePresenter> cpus = new ConcurrentLinkedQueue<>();
    /// Per-thread software presenter lookup.
    private final ThreadLocal<CpuSurfacePresenter> cpu;
    /// GPU resource bridge adapting images, glyph outlines, color glyphs, and external surfaces.
    private final GpuRenderResources gpuResources;
    /// Reactive identifier of the currently active renderer backend.
    private final Signal<String> backendIdSignal;
    /// Reactive human-readable label of the currently active renderer backend.
    private final Signal<String> backendLabelSignal;
    /// Reactive active swapchain color mode updated on UI thread.
    private final Signal<SwapchainColorMode> swapchainColorModeSignal = Signal.of(SwapchainColorMode.SDR_SRGB);
    /// On-demand swapchain color-space promotion and demotion hysteresis controller.
    private final SwapchainColorController colorController;
    /// Pending UI-thread one-shot deadline for swapchain demotion, or null when unarmed.
    private @Nullable DeadlineHandle demotionHandle;
    /// Latest effective backend identifier readable from any thread.
    private volatile String activeId;
    /// Latest effective backend label readable from any thread.
    private volatile String activeLabel;
    /// Attached window session used to resolve external pixel, shared, and 3D frames.
    private volatile @Nullable WindowHostSession session;
    /// Optional automatic CPU fallback handler for native GPU surfaces.
    private volatile @Nullable FallbackSurfacePresenter fallback;
    /// Shared GPU atlas cache owned while a GPU device generation is open.
    private @Nullable PagedAtlasCache atlas;
    /// Lazily opened GPU device generation.
    private @Nullable GpuDevice device;
    /// Active GPU scene renderer.
    private @Nullable GpuRenderer renderer;
    /// Latest subpixel order applied to CPU and GPU text rasterizers.
    private volatile SubpixelLayout textSubpixel = SubpixelLayout.NONE;
    /// Latest hinting mode applied to CPU and GPU text rasterizers.
    private volatile GlyphHintingMode textHinting = GlyphHintingMode.NONE;
    /// Active window swapchain.
    private volatile @Nullable GpuSwapchain chain;

    /// Creates a presenter over an {@link AppAssets} store.
    public AppPresenter(Surface window, AppAssets assets, @Nullable GpuHal hal,
                        @Nullable RemoteGpuCapability remote, long atlasBudgetBytes) {
        this(window, Objects.requireNonNull(assets, "assets").renderResources(), hal, remote, atlasBudgetBytes);
    }

    /// Creates a presenter over explicit {@link SceneRenderResources}.
    public AppPresenter(Surface window, SceneRenderResources resources, @Nullable GpuHal hal,
                        @Nullable RemoteGpuCapability remote, long atlasBudgetBytes) {
        this(window, resources, remote, atlasBudgetBytes, hal == null ? List.of() : List.of(hal));
    }

    /// Tries the supplied device factories before software presentation.
    public AppPresenter(Surface window, AppAssets assets, @Nullable RemoteGpuCapability remote,
                        long atlasBudgetBytes, @Unmodifiable List<GpuHal> gpuCandidates) {
        this(window, assets.renderResources(), remote, atlasBudgetBytes, gpuCandidates);
    }

    /// Uses a separate device generation for each candidate, in order.
    public AppPresenter(Surface window, SceneRenderResources resources, @Nullable RemoteGpuCapability remote,
                        long atlasBudgetBytes, @Unmodifiable List<GpuHal> gpuCandidates) {
        this.window = Objects.requireNonNull(window, "window");
        Objects.requireNonNull(resources, "resources");
        candidates = List.copyOf(gpuCandidates);
        @Nullable var hal = candidates.isEmpty() ? null : candidates.getFirst();
        this.remote = remote;
        this.atlasBudgetBytes = Math.max(AppLaunchConfig.MIN_ATLAS_BUDGET_BYTES, atlasBudgetBytes);
        String initialId = remote != null ? "raster" : hal == null ? "cpu" : hal.backendId();
        this.activeId = initialId;
        this.activeLabel = displayLabel(initialId);
        this.backendIdSignal = Signal.of(initialId);
        this.backendLabelSignal = Signal.of(this.activeLabel);
        this.colorController = new SwapchainColorController(this::scheduleDemotion, this::publishSwapchainColorMode);
        // Reserve non-GPU presentation before the first flip-model Present so CPU fallback stays valid.
        if (hal != null && remote == null) resetSurface();
        cpuResources = new SceneRenderResources(resources.images(), resources.glyphs(), resources.colors(),
                id -> AppRenderResources.image(session, id));
        this.cpu = ThreadLocal.withInitial(() -> {
            var presenter = new CpuSurfacePresenter();
            presenter.configureText(textSubpixel, textHinting);
            presenter.configureColor(colorController.displayHeadroom(), colorController.sdrWhiteNits(),
                    colorController.toneMapping(), colorController.policy());
            cpus.add(presenter);
            return presenter;
        });
        this.gpuResources = AppRenderResources.gpu(resources, this::externalTexture);
        this.fallback = hal != null && remote == null
                ? new FallbackSurfacePresenter((SurfacePresenter.Sampled) this::presentGpu, (SurfacePresenter.Sampled) this::recover) : null;
    }

    /// Attaches the owning {@link WindowHostSession} so external pixel, shared, and 3D surfaces resolve cleanly.
    public void attach(@Nullable WindowHostSession session) {
        this.session = session;
    }

    /// Reactive identifier of the active backend (`d3d11`, `vulkan`, `metal`, `opengl`, `gles`, `webgpu`, `webgl2`, `raster`, `cpu`).
    public ReadableSignal<String> activeBackendId() {
        return backendIdSignal;
    }

    /// Reactive human-readable label for UI diagnostics (`D3D11`, `Vulkan`, `Metal`, `OpenGL`, `GLES`, `WebGPU`, `WebGL2`, `Browser Raster`, `CPU`).
    public ReadableSignal<String> activeBackendLabel() {
        return backendLabelSignal;
    }

    /// Reactive active swapchain presentation color mode.
    public ReadableSignal<SwapchainColorMode> activeSwapchainColorMode() {
        return swapchainColorModeSignal;
    }

    /// Returns the latest backend identifier without requiring reactive subscription.
    public String currentBackendId() {
        return activeId;
    }

    /// Returns the latest human-readable backend label without requiring reactive subscription.
    public String currentBackendLabel() {
        return activeLabel;
    }

    /// Returns true when frames are currently presented through a live GPU swapchain.
    public boolean isUsingGpu() {
        return chain != null && (remote != null || (fallback != null && !fallback.isDegraded()));
    }

    /// Converts a backend identifier into a compact user-facing label.
    public static String displayLabel(String backendId) {
        return switch (backendId) {
            case "d3d11" -> "D3D11";
            case "vulkan" -> "Vulkan";
            case "metal" -> "Metal";
            case "opengl", "gl" -> "OpenGL";
            case "gles" -> "GLES";
            case "webgpu" -> "WebGPU";
            case "webgl2" -> "WebGL2";
            case "webgpu+webgl2" -> "WebGPU + WebGL2";
            case "raster" -> "Browser Raster";
            default -> "CPU";
        };
    }

    /// Maps negotiated browser remote GPU capabilities to a stable backend identifier.
    private static String remoteBackendId(GpuCapabilities caps) {
        if (caps.backendKind() == GpuBackendKind.GLES3) return "webgl2";
        if (caps.adapterName().contains("WebGL2") && caps.adapterName().contains("WebGPU")) return "webgpu+webgl2";
        return "webgpu";
    }

    /// Updates volatile snapshots and notifies UI-thread signals safely.
    private void publishBackend(String id) {
        if (activeId.equals(id)) return;
        String label = displayLabel(id);
        activeId = id;
        activeLabel = label;
        if (Thread.currentThread() == ownerThread) {
            backendIdSignal.set(id);
            backendLabelSignal.set(label);
        } else {
            @Nullable var attached = session;
            if (attached != null) {
                attached.runtime().scheduleAfterCommit(() -> {
                    if (Thread.currentThread() == ownerThread) {
                        backendIdSignal.set(activeId);
                        backendLabelSignal.set(activeLabel);
                    }
                });
            }
        }
    }

    /// Updates {@link #swapchainColorModeSignal} safely on the owning UI thread.
    private void publishSwapchainColorMode(SwapchainColorMode mode) {
        if (Thread.currentThread() == ownerThread) {
            swapchainColorModeSignal.set(mode);
        } else {
            @Nullable var attached = session;
            if (attached != null) {
                attached.runtime().scheduleAfterCommit(() -> {
                    if (Thread.currentThread() == ownerThread) {
                        swapchainColorModeSignal.set(colorController.activeMode());
                    }
                });
            }
        }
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

    /// Cancels any armed swapchain demotion deadline on the owning UI thread.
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

    /// Retires hardware producers before resolving the next external frame.
    private @Nullable GpuExternalSurface externalTexture(ExternalSurfaceId id) {
        @Nullable var attached = session;
        @Nullable var adapter = device;
        if (attached != null && adapter != null) attached.drainRetiredExternal3d(adapter.deviceGeneration());
        return AppRenderResources.texture(attached, id, adapter != null && adapter.capabilities().supports3dDepthPass());
    }

    /// Requests a fresh native presentation surface before switching into or out of flip-model ownership.
    private void resetSurface() {
        @Nullable var reset = window.queryCapability(PresentationSurfaceResetCapability.class);
        if (reset != null) reset.resetPresentationSurface();
    }

    /// Presents one frame for the primary window or an anchored popup surface.
    @Override
    public boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage) {
        return present(surface, scene, logicalDamage == null ? null : DamageRegion.of(logicalDamage));
    }

    /// Counters belong to the current presentation thread, including popup rendering.
    private final ThreadLocal<@Nullable PresentationMetrics> metrics = new ThreadLocal<>();

    /// Updates text subpixel and hinting policy for all active and future CPU/GPU renderers.
    @Override
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(hinting, "hinting");
        textSubpixel = layout;
        textHinting = hinting;
        for (var presenter : cpus) presenter.configureText(layout, hinting);
        @Nullable var activeRenderer = renderer;
        if (activeRenderer != null) activeRenderer.configureText(layout, hinting);
    }

    /// Updates display color capabilities and color-management policy for CPU and GPU presenters.
    @Override
    public void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                               ColorManagementPolicy policy, ToneMappingMode toneMapping) {
        colorController.configure(colorSpace, hdrHeadroom, sdrWhiteNits, policy, toneMapping);
        for (var presenter : cpus) {
            presenter.configureColor(colorController.displayHeadroom(), colorController.sdrWhiteNits(),
                    colorController.toneMapping(), colorController.policy());
        }
    }

    /// Publishes counters only after a successful CPU submission.
    private boolean presentCpu(Surface surface, Scene scene, @Nullable EvaluatedPose pose, @Nullable DamageRegion damage) {
        var presenter = SharedRenderPool.isWorkerThread() ? POOLED_CPU.get() : cpu.get();
        presenter.configureText(textSubpixel, textHinting);
        presenter.configureColor(colorController.displayHeadroom(), colorController.sdrWhiteNits(),
                colorController.toneMapping(), colorController.policy());
        if (!presenter.present(surface, scene, pose, damage, cpuResources)) return false;
        metrics.set(PresentationMetrics.from(presenter.lastRenderStats()));
        return true;
    }

    /// Reports the most recent work of the selected backend.
    @Override public @Nullable PresentationMetrics lastPresentationMetrics() {
        return metrics.get();
    }

    /// Preserves disjoint damage through the presentation chain.
    @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, null, logicalDamage);
    }

    /// Presents sampled values with the default submission identity.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                     @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, pose, logicalDamage, scene.commitVersion());
    }

    /// Preserves the submission identity across backend boundaries.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                     @Nullable DamageRegion logicalDamage, long presentationId) {
        metrics.remove();
        if (surface != window) return presentCpu(surface, scene, pose, logicalDamage);
        if (surface.metrics().physicalSize().isEmpty()) return false;
        if (remote != null) return presentRemote(remote, scene, pose, logicalDamage, presentationId);
        if (fallback == null) return presentCpu(surface, scene, pose, logicalDamage);
        return fallback.present(surface, scene, pose, logicalDamage, presentationId);
    }

    /// Presents through negotiated browser remote WebGPU/WebGL2, falling back to raster PNG on loss.
    private boolean presentRemote(RemoteGpuCapability capability, Scene scene, @Nullable EvaluatedPose pose,
                               @Nullable DamageRegion damage, long presentationId) {
        if (device == null && !capability.isRemoteGpuReady()) publishBackend("raster");
        if (device != null && (device.isLost() || !capability.isRemoteGpuReady())) {
            closeGpu();
            damage = null;
            publishBackend("raster");
        }
        if (capability.isRemoteGpuReady()) {
            try {
                if (device == null) {
                    @Nullable var factory = capability.createRemoteGpuHal();
                    if (factory == null) return presentCpu(window, scene, pose, null);
                    openGpu(factory);
                    var caps = Objects.requireNonNull(device).capabilities();
                    publishBackend(remoteBackendId(caps));
                    damage = null;
                }
                return submitGpu(scene, pose, damage, presentationId);
            } catch (GpuDeviceLostException lost) {
                return recover(window, scene, pose, null, presentationId);
            }
        }
        return presentCpu(window, scene, pose, damage);
    }

    /// Exhausts GPU candidates before the fallback presenter commits to software.
    private boolean presentGpu(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                               @Nullable DamageRegion damage, long presentationId) {
        while (candidateIndex < candidates.size()) {
            if (chain == null) {
                var next = candidates.get(candidateIndex);
                try {
                    openGpu(next);
                } catch (IllegalStateException | UnsupportedOperationException | GpuDeviceLostException unavailable) {
                    advanceCandidate();
                    continue;
                }
                publishBackend(next.backendId());
                damage = null;
            }
            try {
                if (submitGpu(scene, pose, damage, presentationId)) return true;
            } catch (GpuDeviceLostException lost) {
                // Retry the same submission against a fresh surface.
            }
            closeGpu();
            advanceCandidate();
        }
        return false;
    }

    /// Releases flip-model ownership before the next hardware attempt.
    private void advanceCandidate() {
        if (++candidateIndex < candidates.size()) resetSurface();
    }

    /// Device factories shared with secondary windows, each with its own fallback cursor.
    @Unmodifiable List<GpuHal> gpuCandidates() { return candidates; }

    /// Allocates a device, atlas cache, renderer, and swapchain for the current physical size.
    private void openGpu(GpuHal factory) {
        var size = window.metrics().physicalSize();
        var adapter = factory.createDevice(window);
        @Nullable PagedAtlasCache cache = null;
        @Nullable GpuRenderer batches = null;
        @Nullable GpuSwapchain swapchain = null;
        try {
            cache = new PagedAtlasCache(adapter, new ResourceLifecycleTracker(), atlasBudgetBytes);
            batches = new GpuRenderer(cache);
            batches.configureText(textSubpixel, textHinting);
            swapchain = adapter.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT);
            device = adapter;
            atlas = cache;
            renderer = batches;
            chain = swapchain;
        } catch (RuntimeException | Error ex) {
            @Nullable PagedAtlasCache toCloseCache = cache;
            @Nullable GpuRenderer toCloseBatches = batches;
            @Nullable GpuSwapchain toCloseSwapchain = swapchain;
            try (adapter; toCloseCache; toCloseBatches; toCloseSwapchain) {
                throw ex;
            }
        }
    }

    /// Submits the latest scene to the active swapchain, resizing between frames when necessary.
    private boolean submitGpu(Scene scene, @Nullable EvaluatedPose pose,
                               @Nullable DamageRegion damage, long presentationId) {
        var swapchain = Objects.requireNonNull(chain);
        var size = window.metrics().physicalSize();
        if (size.width() != swapchain.width() || size.height() != swapchain.height()) {
            swapchain.resize(size.width(), size.height());
            damage = null;
        }
        // Negotiate color mode before retained-damage skipping so expired demotion deadlines take effect.
        if (colorController.prepareFrame(Objects.requireNonNull(device), swapchain,
                Objects.requireNonNull(renderer), scene)) {
            damage = null;
        }
        if (swapchain.retainsPreviousFrame() && damage != null && damage.intersect(new Rect(0, 0,
                swapchain.width() / scene.scaleFactor(), swapchain.height() / scene.scaleFactor())).isEmpty()) {
            return true;
        }
        return Objects.requireNonNull(renderer).renderToSwapchain(scene, pose, swapchain, gpuResources,
                damage == null ? null : damage.bounds(), presentationId) != null;
    }

    /// Releases failed GPU state and paints the replacement software frame cleanly.
    private boolean recover(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                               @Nullable DamageRegion damage, long presentationId) {
        closeGpu();
        if (remote == null) {
            fallback = null;
            publishBackend("cpu");
            resetSurface();
        } else {
            publishBackend("raster");
        }
        return presentCpu(surface, scene, pose, null);
    }

    /// Releases GPU resources and trims software scratch buffers on hibernation.
    @Override
    public void hibernate() {
        try {
            closeGpu();
        } finally {
            for (var presenter : cpus) presenter.hibernate();
        }
    }

    /// Retires the GPU device generation and thread-local CPU presenters.
    @Override
    public void close() {
        try {
            closeGpu();
        } finally {
            for (var presenter : cpus) presenter.hibernate();
            cpus.clear();
            cpu.remove();
        }
    }

    /// Safely releases the active GPU generation without disturbing thread-local software presenters.
    private void closeGpu() {
        @Nullable GpuDevice adapter = device;
        @Nullable PagedAtlasCache cache = atlas;
        @Nullable GpuRenderer batches = renderer;
        @Nullable GpuSwapchain queue = chain;
        @Nullable WindowHostSession attached = session;
        if (adapter != null && attached != null && !adapter.isLost()) {
            try {
                attached.releaseExternal3dResources(adapter.deviceGeneration());
            } catch (RuntimeException ignored) {
                // Device loss or teardown race already invalidated cached 3D buffers.
            }
        }
        try (adapter; cache; batches; queue) {
            chain = null;
            renderer = null;
            atlas = null;
            device = null;
            colorController.reset();
            cancelDemotion();
            if (cache != null) cache.purgeAll();
            if (batches != null) {
                try {
                    batches.collectCompleted();
                } catch (GpuDeviceLostException ignored) {
                    // Device loss already retired pending frames.
                }
            }
        }
    }
}
