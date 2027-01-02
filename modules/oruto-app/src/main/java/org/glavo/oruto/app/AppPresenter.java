package org.glavo.oruto.app;

import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.host.FallbackSurfacePresenter;
import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.core.host.SharedRenderPool;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.GPUSceneRendererProvider;
import org.glavo.oruto.scene.GPUSceneSession;
import org.glavo.oruto.scene.PlaneAssignmentPlanner;
import org.glavo.oruto.scene.SceneSurfacePresenter;
import org.glavo.oruto.scene.SoftwareRendererProvider;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.resource.SceneExternalSurface;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUAdapterInfo;
import org.glavo.oruto.spi.gpu.GPUAdapterKind;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUCapabilities;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUDeviceLostException;
import org.glavo.oruto.spi.gpu.SwapchainColorMode;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.PlaneCompositionCapability;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.glavo.oruto.spi.surface.PresentationSurfaceResetCapability;
import org.glavo.oruto.spi.surface.RemoteGPUCapability;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Universal per-window presenter discovering GPU and software scene renderers via {@link ServiceLoader}.
@NotNullByDefault
public final class AppPresenter implements SurfacePresenter, AutoCloseable {
    /// Reports whether the selected backend depends on platform dispatch.
    @Override
    public boolean supportsIndependentPresentation(Surface surface) {
        return surface.supportsIndependentPresentation()
                || (surface != window || fallback == null) && surface.supportsIndependentSoftwarePresentation();
    }

    /// Discovered software renderer for scratch-only worker pool threads.
    private static final ThreadLocal<@Nullable SceneSurfacePresenter> POOLED_CPU = ThreadLocal.withInitial(() ->
            ServiceLoader.load(SoftwareRendererProvider.class).findFirst()
                    .map(SoftwareRendererProvider::createSurfacePresenter)
                    .orElse(null));

    /// UI thread that owns the exposed reactive backend signals.
    private final Thread ownerThread = Thread.currentThread();
    /// Primary surface eligible for GPU swapchain presentation.
    private final Surface window;
    /// Native device factories in selection order (replaced atomically under monitor on runtime switches).
    private volatile @Unmodifiable List<GPUBackend> candidates;
    /// Optional discovered GPU scene renderer provider.
    private final @Nullable GPUSceneRendererProvider gpuProvider;
    /// Optional discovered software scene renderer provider.
    private final @Nullable SoftwareRendererProvider cpuProvider;
    /// Hardware candidate cursor, remote GPU negotiation, and recovery helper.
    private final AppBackendSwitcher backendSwitcher;
    /// Optional browser remote GPU capability for WebGPU/WebGL2 negotiation.
    private final @Nullable RemoteGPUCapability remote;
    /// Retains an explicit browser raster choice across remote renegotiations.
    private boolean preferRemoteGPU = true;
    /// GPU atlas cache budget in bytes (clamped to {@link AppLaunchConfig#MIN_ATLAS_BUDGET_BYTES}).
    private final long atlasBudgetBytes;
    /// Borrowed only for the duration of a software submission.
    private final SceneRenderResources cpuResources;
    /// Shared resource bundle passed to GPU sessions.
    private final SceneRenderResources gpuResources;
    /// Thread-local software presenters so concurrent popup/window threads never share scratch buffers.
    private final ConcurrentLinkedQueue<SceneSurfacePresenter> cpus = new ConcurrentLinkedQueue<>();
    /// Per-thread software presenter lookup.
    private final ThreadLocal<@Nullable SceneSurfacePresenter> cpu;
    /// Reactive identifier of the currently active renderer backend.
    private final Signal<String> backendIdSignal;
    /// Reactive human-readable label of the currently active renderer backend.
    private final Signal<String> backendLabelSignal;
    /// Reactive active physical GPU adapter descriptor, or null when using software rendering.
    private final Signal<@Nullable GPUAdapterInfo> activeAdapterSignal = Signal.of(null);
    /// Reactive active swapchain color mode updated on UI thread.
    private final Signal<SwapchainColorMode> swapchainColorModeSignal = Signal.of(SwapchainColorMode.SDR_SRGB);
    /// On-demand swapchain color-space promotion and demotion hysteresis controller.
    private final SwapchainColorController colorController;
    /// Opt-in lazy CPU-to-GPU hybrid promotion/demotion policy controller.
    private final HybridPresentationController hybridController;
    /// Deferred GPU candidate supplier invoked only when hybrid mode first promotes off CPU.
    private final @Nullable Supplier<@Unmodifiable List<GPUBackend>> lazyGPUCandidates;
    /// Whether {@link #lazyGPUCandidates} has already been evaluated.
    private boolean lazyCandidatesResolved;
    /// Pending UI-thread one-shot deadline for swapchain demotion, or null when unarmed.
    /// Shared demotion deadline and external-3D lifecycle helper.
    private final SwapchainColorLifecycle colorLifecycle = new SwapchainColorLifecycle();
    /// Latest effective backend identifier readable from any thread.
    private volatile String activeId;
    /// Latest effective backend label readable from any thread.
    private volatile String activeLabel;
    /// Latest active physical GPU adapter descriptor readable from any thread.
    private volatile @Nullable GPUAdapterInfo activeAdapter;
    /// Explicit adapter descriptor requested by the most recent targeted switch.
    private @Nullable GPUAdapterInfo targetAdapter;
    /// Publishes the frame source and its render-thread cleanup handle as one attachment.
    @NotNullByDefault
    private record Attachment(WindowHostSession session, WindowHostSession.External3DResources resources) {}

    /// Window providing external pixel, shared, and 3D frames to the current presenter.
    private volatile @Nullable Attachment attachment;
    /// Optional automatic CPU fallback handler for native GPU surfaces.
    private volatile @Nullable FallbackSurfacePresenter fallback;
    /// Active GPU session encapsulating device, paged atlas, renderer, and swapchain.
    private @Nullable GPUSceneSession gpuSession;
    /// Latest subpixel order applied to CPU and GPU text rasterizers.
    private volatile SubpixelLayout textSubpixel = SubpixelLayout.NONE;
    /// Latest hinting mode applied to CPU and GPU text rasterizers.
    private volatile GlyphHintingMode textHinting = GlyphHintingMode.NONE;
    /// Counters belong to the current presentation thread, including popup rendering.
    private final ThreadLocal<@Nullable PresentationMetrics> metrics = new ThreadLocal<>();
    /// Reusable hardware-plane planner per presentation thread for zero steady-state allocations.
    private final ThreadLocal<PlaneAssignmentPlanner> planePlanners = ThreadLocal.withInitial(PlaneAssignmentPlanner::new);

    /// Creates a presenter over an {@link AppAssets} store.
    public AppPresenter(Surface window, AppAssets assets, @Nullable GPUBackend hal,
                        @Nullable RemoteGPUCapability remote, long atlasBudgetBytes) {
        this(window, Objects.requireNonNull(assets, "assets").renderResources(), hal, remote, atlasBudgetBytes);
    }

    /// Creates a presenter over explicit {@link SceneRenderResources}.
    public AppPresenter(Surface window, SceneRenderResources resources, @Nullable GPUBackend hal,
                        @Nullable RemoteGPUCapability remote, long atlasBudgetBytes) {
        this(window, resources, remote, atlasBudgetBytes, hal == null ? List.of() : List.of(hal));
    }

    /// Tries the supplied device factories before software presentation.
    public AppPresenter(Surface window, AppAssets assets, @Nullable RemoteGPUCapability remote,
                        long atlasBudgetBytes, @Unmodifiable List<GPUBackend> gpuCandidates) {
        this(window, assets.renderResources(), remote, atlasBudgetBytes, gpuCandidates);
    }

    /// Uses {@link ServiceLoader} to discover optional GPU and software scene renderer modules.
    public AppPresenter(Surface window, SceneRenderResources resources, @Nullable RemoteGPUCapability remote,
                        long atlasBudgetBytes, @Unmodifiable List<GPUBackend> gpuCandidates) {
        this(window, resources, remote, atlasBudgetBytes, gpuCandidates,
                ServiceLoader.load(GPUSceneRendererProvider.class).findFirst().orElse(null),
                ServiceLoader.load(SoftwareRendererProvider.class).findFirst().orElse(null));
    }

    /// Creates a presenter with explicit GPU and software renderer providers (pass {@code null} to omit either).
    public AppPresenter(Surface window, SceneRenderResources resources, @Nullable RemoteGPUCapability remote,
                        long atlasBudgetBytes, @Unmodifiable List<GPUBackend> gpuCandidates,
                        @Nullable GPUSceneRendererProvider gpuProvider,
                        @Nullable SoftwareRendererProvider cpuProvider) {
        this(window, resources, remote, atlasBudgetBytes, gpuCandidates, gpuProvider, cpuProvider,
                HybridPresentationPolicy.DISABLED, null, null);
    }

    /// Creates a hybrid presenter that cold-starts on CPU and resolves GPU candidates lazily upon promotion.
    public AppPresenter(Surface window, AppAssets assets, long atlasBudgetBytes,
                        HybridPresentationPolicy hybridPolicy,
                        Supplier<@Unmodifiable List<GPUBackend>> lazyGPUCandidates) {
        this(window, Objects.requireNonNull(assets, "assets").renderResources(), null, atlasBudgetBytes,
                List.of(),
                ServiceLoader.load(GPUSceneRendererProvider.class).findFirst().orElse(null),
                ServiceLoader.load(SoftwareRendererProvider.class).findFirst().orElse(null),
                hybridPolicy, Objects.requireNonNull(lazyGPUCandidates, "lazyGPUCandidates"), null);
    }

    /// Creates a hybrid presenter with explicit providers and controller (for deterministic testing).
    public AppPresenter(Surface window, SceneRenderResources resources, long atlasBudgetBytes,
                        HybridPresentationController hybridController,
                        Supplier<@Unmodifiable List<GPUBackend>> lazyGPUCandidates,
                        @Nullable GPUSceneRendererProvider gpuProvider,
                        @Nullable SoftwareRendererProvider cpuProvider) {
        this(window, resources, null, atlasBudgetBytes, List.of(), gpuProvider, cpuProvider,
                Objects.requireNonNull(hybridController, "hybridController").policy(),
                Objects.requireNonNull(lazyGPUCandidates, "lazyGPUCandidates"),
                hybridController);
    }

    /// Full internal constructor supporting both eager GPU selection and opt-in lazy hybrid mode.
    private AppPresenter(Surface window, SceneRenderResources resources, @Nullable RemoteGPUCapability remote,
                         long atlasBudgetBytes, @Unmodifiable List<GPUBackend> gpuCandidates,
                         @Nullable GPUSceneRendererProvider gpuProvider,
                         @Nullable SoftwareRendererProvider cpuProvider,
                         HybridPresentationPolicy hybridPolicy,
                         @Nullable Supplier<@Unmodifiable List<GPUBackend>> lazyGPUCandidates,
                         @Nullable HybridPresentationController explicitHybridController) {
        this.window = Objects.requireNonNull(window, "window");
        Objects.requireNonNull(resources, "resources");
        Objects.requireNonNull(hybridPolicy, "hybridPolicy");
        if (gpuProvider == null && cpuProvider == null) {
            throw new IllegalStateException(
                    "No scene renderer module found on module path; add oruto-render-cpu or oruto-render-gpu");
        }
        boolean hybridEnabled = hybridPolicy != HybridPresentationPolicy.DISABLED;
        this.gpuProvider = gpuProvider;
        this.cpuProvider = cpuProvider;
        this.hybridController = explicitHybridController != null
                ? explicitHybridController
                : new HybridPresentationController(hybridPolicy);
        this.lazyGPUCandidates = hybridEnabled ? lazyGPUCandidates : null;
        this.lazyCandidatesResolved = !hybridEnabled;
        this.candidates = (gpuProvider == null || hybridEnabled) ? List.of() : List.copyOf(gpuCandidates);
        this.backendSwitcher = new AppBackendSwitcher(this.candidates);
        @Nullable var hal = this.candidates.isEmpty() ? null : this.candidates.getFirst();
        this.remote = (gpuProvider == null || hybridEnabled) ? null : remote;
        this.atlasBudgetBytes = Math.max(AppLaunchConfig.MIN_ATLAS_BUDGET_BYTES, atlasBudgetBytes);
        if (this.remote == null && hal == null && cpuProvider == null) {
            throw new IllegalStateException(
                    "No software scene renderer module (oruto-render-cpu) on module path");
        }
        String initialId = this.remote != null ? "raster" : hal == null ? "cpu" : hal.backendId();
        this.activeId = initialId;
        this.activeLabel = displayLabel(initialId);
        this.backendIdSignal = Signal.of(initialId);
        this.backendLabelSignal = Signal.of(this.activeLabel);
        this.colorController = new SwapchainColorController(this::scheduleDemotion, this::publishSwapchainColorMode);
        // Reserve non-GPU presentation before the first flip-model Present so CPU fallback stays valid.
        if (hal != null && this.remote == null) resetSurface();
        this.cpuResources = new SceneRenderResources(resources.images(), resources.glyphs(), resources.colors(),
                id -> AppRenderResources.image(session(), id));
        this.gpuResources = resources;
        this.cpu = ThreadLocal.withInitial(() -> {
            if (cpuProvider == null) return null;
            var presenter = cpuProvider.createSurfacePresenter(cpuResources);
            presenter.configureText(textSubpixel, textHinting);
            presenter.configureColor(colorController.displayHeadroom(), colorController.sdrWhiteNits(),
                    colorController.toneMapping(), colorController.policy());
            cpus.add(presenter);
            return presenter;
        });
        this.fallback = hal != null && this.remote == null
                ? new FallbackSurfacePresenter(this::presentGPU, this::recover)
                : null;
    }

    /// Attaches an open session on its UI thread, or detaches it when passed null.
    public void attach(@Nullable WindowHostSession session) {
        attachment = session == null ? null : new Attachment(session, session.external3DResources());
    }

    /// Returns the current frame source, or null when detached.
    private @Nullable WindowHostSession session() {
        @Nullable var current = attachment;
        return current == null ? null : current.session();
    }

    /// Reactive identifier of the active backend (`d3d11`, `vulkan`, `metal`, `opengl`, `gles`, `webgpu`, `webgl2`, `raster`, `cpu`).
    public ReadableSignal<String> activeBackendId() {
        return backendIdSignal;
    }

    /// Reactive human-readable label for UI diagnostics.
    public ReadableSignal<String> activeBackendLabel() {
        return backendLabelSignal;
    }

    /// Reactive active swapchain presentation color mode.
    public ReadableSignal<SwapchainColorMode> activeSwapchainColorMode() {
        return swapchainColorModeSignal;
    }

    /// Reactive descriptor of the active physical GPU adapter, or {@code null} for software rendering.
    public ReadableSignal<@Nullable GPUAdapterInfo> activeAdapter() {
        return activeAdapterSignal;
    }

    /// Returns the latest backend identifier without requiring reactive subscription.
    public String currentBackendId() {
        return activeId;
    }

    /// Returns the latest human-readable backend label without requiring reactive subscription.
    public String currentBackendLabel() {
        return activeLabel;
    }

    /// Returns the latest active physical GPU adapter descriptor, or {@code null} for software rendering.
    public @Nullable GPUAdapterInfo currentAdapter() {
        return activeAdapter;
    }

    /// Returns the latest effective swapchain color mode safely from any thread.
    public SwapchainColorMode currentSwapchainColorMode() {
        return colorController.activeMode();
    }

    /// Returns the active hybrid presentation policy.
    public HybridPresentationPolicy hybridPolicy() {
        return hybridController.policy();
    }

    /// Returns the latest hybrid presentation decision reason safe to read from any thread.
    public HybridPresentationController.Reason currentBackendReason() {
        return hybridController.lastReason();
    }

    /// Returns the concise active backend mode and transition reason for DevTools HUD telemetry.
    @Override
    public @Nullable String activeBackendSummary() {
        var policy = hybridController.policy();
        if (policy == HybridPresentationPolicy.DISABLED) {
            return activeLabel;
        }
        return "hybrid:" + activeId + " (" + hybridController.lastReason() + ")";
    }

    /// Returns true when frames are currently presented through a live GPU swapchain.
    public boolean isUsingGPU() {
        return gpuSession != null && (remote != null || (fallback != null && !fallback.isDegraded()));
    }

    /// Returns the GPU scene renderer provider used by this presenter, if any.
    @Nullable GPUSceneRendererProvider gpuProvider() {
        return gpuProvider;
    }

    /// Returns the software scene renderer provider used by this presenter, if any.
    @Nullable SoftwareRendererProvider cpuProvider() {
        return cpuProvider;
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

    /// Formats a backend label qualified with the physical adapter name when informative.
    public static String displayLabel(String backendId, @Nullable GPUAdapterInfo adapter) {
        String base = displayLabel(backendId);
        if (adapter == null) return base;
        String name = adapter.name().trim();
        if (name.isEmpty() || name.equalsIgnoreCase(backendId) || name.equalsIgnoreCase(base)) {
            return base;
        }
        return base + " \u00B7 " + name;
    }

    /// Maps negotiated browser remote GPU capabilities to a stable backend identifier.
    private static String remoteBackendId(GPUCapabilities caps) {
        if (caps.backendKind() == GPUBackendKind.GLES3) return "webgl2";
        if (caps.adapterName().contains("WebGL2") && caps.adapterName().contains("WebGPU")) return "webgpu+webgl2";
        return "webgpu";
    }

    /// Resolves the active {@link GPUAdapterInfo} from the explicit request or device capabilities.
    private @Nullable GPUAdapterInfo resolveActiveAdapter(GPUBackend factory, GPUDevice device) {
        var caps = device.capabilities();
        @Nullable var requested = targetAdapter;
        if (requested != null
                && OrutoApp.matchesBackend(requested.backendId(), factory.backendId())
                && (factory.adapterIndex() < 0 || requested.adapterIndex() == factory.adapterIndex())) {
            return requested;
        }
        return synthesizeAdapter(remote != null ? remoteBackendId(caps) : factory.backendId(),
                factory.adapterIndex(), caps);
    }

    /// Synthesizes a minimal adapter descriptor from live device capabilities.
    private static GPUAdapterInfo synthesizeAdapter(String backendId, int factoryIndex, GPUCapabilities caps) {
        int index = Math.max(0, factoryIndex);
        String name = caps.adapterName().isBlank() ? backendId : caps.adapterName();
        return new GPUAdapterInfo(backendId, caps.backendKind(), index, name,
                0, 0, GPUAdapterKind.UNKNOWN, 0L, null, factoryIndex < 0);
    }

    /// Updates volatile snapshots and notifies UI-thread signals safely.
    private void publishBackend(String id, @Nullable GPUAdapterInfo adapter) {
        if (activeId.equals(id) && Objects.equals(activeAdapter, adapter)) return;
        String label = displayLabel(id);
        activeId = id;
        activeLabel = label;
        activeAdapter = adapter;
        if (Thread.currentThread() == ownerThread) {
            backendIdSignal.set(id);
            backendLabelSignal.set(label);
            activeAdapterSignal.set(adapter);
        } else {
            @Nullable var attached = session();
            if (attached != null) {
                attached.platformHost().eventLoop().post(() -> {
                    if (!attached.runtime().isClosed()) {
                        syncSignalsOnOwnerThread();
                    }
                });
            }
        }
    }

    /// Flushes volatile backend snapshots into UI-thread signals immediately after a barrier switch.
    void syncSignalsOnOwnerThread() {
        if (Thread.currentThread() != ownerThread) return;
        String id = activeId;
        String label = activeLabel;
        @Nullable var adapter = activeAdapter;
        if (!Objects.equals(backendIdSignal.peek(), id)) backendIdSignal.set(id);
        if (!Objects.equals(backendLabelSignal.peek(), label)) backendLabelSignal.set(label);
        if (!Objects.equals(activeAdapterSignal.peek(), adapter)) activeAdapterSignal.set(adapter);
    }

    /// Checks whether {@code target} and {@code adapterInfo} identify the currently active GPU device.
    private boolean isSameActiveTarget(GPUBackend target, @Nullable GPUAdapterInfo adapterInfo) {
        if (gpuSession == null || !isUsingGPU()) return false;
        if (!OrutoApp.matchesBackend(activeId, target.backendId())) return false;
        int requestedIndex = adapterInfo != null ? adapterInfo.adapterIndex() : target.adapterIndex();
        @Nullable var current = activeAdapter;
        if (requestedIndex >= 0) {
            return current != null && current.adapterIndex() == requestedIndex;
        }
        return current == null || current.defaultAdapter();
    }

    /// Atomically switches this presenter to {@code target} (and optional physical {@code adapterInfo}).
    /// Callers presenting on a live {@link WindowHostSession} must invoke this inside
    /// {@link WindowHostSession#runOnPresentBarrier(Runnable)}.
    public synchronized GPUSwitchResult switchGPU(GPUBackend target, @Nullable GPUAdapterInfo adapterInfo) {
        Objects.requireNonNull(target, "target");
        if (gpuProvider == null) {
            return new GPUSwitchResult(false, activeId, activeLabel, activeAdapter,
                    "GPU scene renderer (oruto-render-gpu) is not on the module path");
        }
        if (isSameActiveTarget(target, adapterInfo)) {
            return new GPUSwitchResult(false, activeId, activeLabel, activeAdapter, null);
        }
        var prevCandidates = this.candidates;
        int prevIndex = backendSwitcher.candidateIndex();
        boolean wasUsingGPU = isUsingGPU();
        @Nullable var prevAdapter = this.activeAdapter;
        @Nullable var prevTargetAdapter = this.targetAdapter;
        String prevId = this.activeId;
        @Nullable GPUBackend prevFactory = wasUsingGPU && prevIndex >= 0 && prevIndex < prevCandidates.size()
                ? prevCandidates.get(prevIndex) : null;
        try {
            closeGPU();
            resetSurface();
            targetAdapter = adapterInfo;
            openGPU(target);
            var resolved = resolveActiveAdapter(target, Objects.requireNonNull(gpuSession).device());
            candidates = List.of(target);
            backendSwitcher.setCandidates(candidates);
            backendSwitcher.setCandidateIndex(0);
            fallback = new FallbackSurfacePresenter(this::presentGPU, this::recover);
            publishBackend(target.backendId(), resolved);
            return new GPUSwitchResult(true, activeId, activeLabel, activeAdapter,
                    "Switched to " + displayLabel(activeId, activeAdapter));
        } catch (RuntimeException ex) {
            closeGPU();
            resetSurface();
            if (wasUsingGPU && prevFactory != null) {
                try {
                    targetAdapter = prevTargetAdapter;
                    openGPU(prevFactory);
                    candidates = prevCandidates;
                    backendSwitcher.setCandidates(candidates);
                    backendSwitcher.setCandidateIndex(prevIndex);
                    fallback = new FallbackSurfacePresenter(this::presentGPU, this::recover);
                    publishBackend(prevId, prevAdapter);
                } catch (RuntimeException recoveryFailure) {
                    closeGPU();
                    resetSurface();
                    targetAdapter = null;
                    candidates = List.of();
                    backendSwitcher.setCandidates(candidates);
                    backendSwitcher.setCandidateIndex(0);
                    fallback = null;
                    if (cpuProvider != null) {
                        publishBackend("cpu", null);
                    }
                }
            } else {
                targetAdapter = null;
                candidates = prevCandidates;
                backendSwitcher.setCandidates(candidates);
                backendSwitcher.setCandidateIndex(prevIndex);
                fallback = null;
                publishBackend(prevId, prevAdapter);
            }
            String reason = ex.getMessage();
            return new GPUSwitchResult(false, activeId, activeLabel, activeAdapter,
                    "GPU switch failed" + (reason == null || reason.isBlank() ? "" : ": " + reason));
        }
    }

    /// Atomically switches this presenter to CPU software rendering (or browser raster on remote hosts).
    /// Callers presenting on a live {@link WindowHostSession} must invoke this inside
    /// {@link WindowHostSession#runOnPresentBarrier(Runnable)}.
    public synchronized GPUSwitchResult switchToCPU() {
        if (remote != null) {
            return switchRemoteMode(false);
        }
        if (cpuProvider == null) {
            return new GPUSwitchResult(false, activeId, activeLabel, activeAdapter,
                    "Software CPU renderer (oruto-render-cpu) is not on the module path");
        }
        if (!isUsingGPU() && "cpu".equals(activeId)) {
            return new GPUSwitchResult(false, activeId, activeLabel, null, null);
        }
        closeGPU();
        resetSurface();
        candidates = List.of();
        backendSwitcher.setCandidates(candidates);
        backendSwitcher.setCandidateIndex(0);
        fallback = null;
        targetAdapter = null;
        publishBackend("cpu", null);
        return new GPUSwitchResult(true, "cpu", displayLabel("cpu"), null, "Switched to CPU");
    }

    /// Toggles between browser remote WebGPU/WebGL2 presentation and browser raster PNG fallback.
    /// Callers presenting on a live {@link WindowHostSession} must invoke this inside
    /// {@link WindowHostSession#runOnPresentBarrier(Runnable)}.
    public synchronized GPUSwitchResult switchRemoteMode(boolean preferGPU) {
        if (remote == null) {
            return new GPUSwitchResult(false, activeId, activeLabel, activeAdapter,
                    "Remote GPU capability is not available on this host");
        }
        if (!preferGPU && cpuProvider == null) {
            return new GPUSwitchResult(false, activeId, activeLabel, activeAdapter,
                    "Software CPU renderer (oruto-render-cpu) is not on the module path");
        }
        boolean ready = remote.isRemoteGPUReady();
        if (preferGPU && !ready) {
            return new GPUSwitchResult(false, activeId, activeLabel, activeAdapter,
                    "Browser GPU unavailable");
        }
        preferRemoteGPU = preferGPU;
        boolean wantGPU = preferGPU && ready;
        if (wantGPU && isUsingGPU()) {
            return new GPUSwitchResult(false, activeId, activeLabel, activeAdapter, null);
        }
        if (!wantGPU && !isUsingGPU() && "raster".equals(activeId)) {
            return new GPUSwitchResult(false, activeId, activeLabel, null, null);
        }
        boolean previousPref = !preferGPU;
        closeGPU();
        if (wantGPU) {
            @Nullable var factory = remote.createRemoteGPUBackend();
            if (factory == null) {
                preferRemoteGPU = previousPref;
                publishBackend("raster", null);
                return new GPUSwitchResult(false, activeId, activeLabel, null, "Browser GPU unavailable");
            }
            try {
                openGPU(factory);
                var caps = Objects.requireNonNull(gpuSession).device().capabilities();
                String id = remoteBackendId(caps);
                var adapter = synthesizeAdapter(id, factory.adapterIndex(), caps);
                publishBackend(id, adapter);
                return new GPUSwitchResult(true, activeId, activeLabel, activeAdapter,
                        "Switched to " + activeLabel);
            } catch (RuntimeException ex) {
                closeGPU();
                preferRemoteGPU = previousPref;
                publishBackend("raster", null);
                String reason = ex.getMessage();
                return new GPUSwitchResult(false, activeId, activeLabel, null,
                        "Browser GPU switch failed" + (reason == null || reason.isBlank() ? "" : ": " + reason));
            }
        }
        publishBackend("raster", null);
        return new GPUSwitchResult(true, "raster", displayLabel("raster"), null, "Switched to " + activeLabel);
    }

    /// Updates {@link #swapchainColorModeSignal} safely on the owning UI thread.
    private void publishSwapchainColorMode(SwapchainColorMode mode) {
        if (Thread.currentThread() == ownerThread) {
            swapchainColorModeSignal.set(mode);
        } else {
            @Nullable var attached = session();
            if (attached != null) {
                attached.platformHost().eventLoop().post(() -> {
                    if (Thread.currentThread() == ownerThread && !attached.runtime().isClosed()) {
                        swapchainColorModeSignal.set(colorController.activeMode());
                    }
                });
            }
        }
    }

    /// Schedules a single UI-thread wakeup when a swapchain demotion deadline expires.
    private void scheduleDemotion(long deadlineNanos) {
        @Nullable var attached = session();
        if (attached == null) return;
        attached.platformHost().eventLoop().post(() ->
                colorLifecycle.scheduleDemotion(attached, deadlineNanos, window::requestWakeup));
    }

    /// Cancels any armed swapchain demotion deadline on the owning UI thread.
    private void cancelDemotion() {
        @Nullable var attached = session();
        if (attached == null) return;
        Runnable task = colorLifecycle::cancelDemotion;
        if (attached.platformHost().eventLoop().isPlatformThread()) task.run();
        else attached.platformHost().eventLoop().post(task);
    }

    /// Retires hardware producers before resolving the next external frame.
    private @Nullable SceneExternalSurface externalTexture(ExternalSurfaceId id) {
        @Nullable var attached = attachment;
        @Nullable var current = gpuSession;
        @Nullable GPUDevice adapter = current == null ? null : current.device();
        SwapchainColorLifecycle.drainRetiredExternal3D(attached == null ? null : attached.resources(), adapter);
        return AppRenderResources.externalSurface(attached == null ? null : attached.session(), id,
                adapter != null && adapter.capabilities().supports3DDepthPass());
    }

    /// Requests a fresh native presentation surface before switching into or out of flip-model ownership.
    private void resetSurface() {
        @Nullable var reset = window.queryCapability(PresentationSurfaceResetCapability.class);
        if (reset != null) reset.resetPresentationSurface();
    }

    /// Updates text subpixel and hinting policy for all active and future CPU/GPU renderers.
    @Override
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(hinting, "hinting");
        textSubpixel = layout;
        textHinting = hinting;
        for (var presenter : cpus) presenter.configureText(layout, hinting);
        @Nullable var current = gpuSession;
        if (current != null) current.configureText(layout, hinting);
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

    /// Publishes counters only after a successful CPU submission, coordinating optional hardware planes.
    private boolean presentCPU(Surface surface, Scene scene, @Nullable EvaluatedPose pose, @Nullable DamageRegion damage) {
        if (cpuProvider == null) {
            throw new IllegalStateException("No software scene renderer module (oruto-render-cpu) on module path");
        }
        @Nullable var presenter = SharedRenderPool.isWorkerThread() ? POOLED_CPU.get() : cpu.get();
        if (presenter == null) {
            throw new IllegalStateException("No software scene renderer module (oruto-render-cpu) on module path");
        }
        presenter.configureText(textSubpixel, textHinting);
        presenter.configureColor(colorController.displayHeadroom(), colorController.sdrWhiteNits(),
                colorController.toneMapping(), colorController.policy());
        @Nullable var planeCap = surface.queryCapability(PlaneCompositionCapability.class);
        @Nullable PlaneAssignmentPlanner.Plan plan = null;
        if (planeCap != null && planeCap.capabilities().supportsAuxiliaryPlanes()) {
            @Nullable var attached = session();
            plan = planePlanners.get().evaluate(scene, pose, planeCap.capabilities(), planeCap, (id, rev) -> {
                @Nullable var yuv = attached == null ? null : attached.resolveExternalPlanarYUVFrame(id);
                if (yuv == null) return null;
                var buf = yuv.buffer();
                return new PlaneAssignmentPlanner.ExternalCandidate(
                        PlaneRole.UNDERLAY,
                        new Rect(0, 0, buf.width(), buf.height()),
                        60f,
                        buf);
            });
            presenter.setUnderlayHolePunchRects(plan.holePunchRects());
        } else {
            presenter.setUnderlayHolePunchRects(List.of());
        }
        boolean presented = presenter.present(surface, scene, pose, damage);
        if (!presented) {
            if (planeCap != null) planeCap.clearAuxPlanes();
            return false;
        }
        if (planeCap != null) {
            if (plan == null || plan.isEmpty()) {
                planeCap.clearAuxPlanes();
            } else if (!planeCap.commitPlanes(plan.planes())) {
                // Driver rejected the plane commit after dry-run; repaint once with standard composition.
                planeCap.clearAuxPlanes();
                presenter.setUnderlayHolePunchRects(List.of());
                if (!presenter.present(surface, scene, pose, null)) return false;
            }
        }
        metrics.set(PresentationMetrics.from(presenter.lastRenderStats()));
        return true;
    }

    /// Reports the most recent work of the selected backend.
    @Override
    public @Nullable PresentationMetrics lastPresentationMetrics() {
        return metrics.get();
    }

    /// Preserves pose, disjoint damage, and submission identity across backend boundaries.
    @Override
    public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                           @Nullable DamageRegion logicalDamage, long presentationId) {
        metrics.remove();
        if (surface != window) return presentCPU(surface, scene, pose, logicalDamage);
        if (surface.metrics().physicalSize().isEmpty()) return false;
        if (remote != null) return presentRemote(remote, scene, pose, logicalDamage, presentationId);
        if (fallback == null) {
            boolean presented = presentCPU(surface, scene, pose, logicalDamage);
            if (presented && hybridController.policy() != HybridPresentationPolicy.DISABLED) {
                var decision = hybridController.evaluateCPUFrame(scene, metrics.get());
                if (decision.kind() == HybridPresentationController.DecisionKind.PROMOTE_TO_GPU) {
                    promoteHybridToGPU(decision.reason());
                }
            }
            return presented;
        }
        boolean presented = fallback.present(surface, scene, pose, logicalDamage, presentationId);
        if (presented && hybridController.policy() == HybridPresentationPolicy.ADAPTIVE_HYBRID && isUsingGPU()) {
            hybridController.evaluateGPUFrame(scene, false);
        }
        return presented;
    }

    /// Resolves deferred GPU candidates once and promotes atomically at a frame boundary.
    private synchronized boolean promoteHybridToGPU(HybridPresentationController.Reason reason) {
        if (isUsingGPU()) return true;
        if (gpuProvider == null) {
            hybridController.onPromotionFailed();
            return false;
        }
        if (!lazyCandidatesResolved) {
            lazyCandidatesResolved = true;
            @Nullable var supplier = lazyGPUCandidates;
            if (supplier != null) {
                this.candidates = List.copyOf(supplier.get());
                this.backendSwitcher.setCandidates(this.candidates);
                this.backendSwitcher.setCandidateIndex(0);
            }
        }
        for (var candidate : this.candidates) {
            var result = switchGPU(candidate, null);
            if (result.switched()) {
                hybridController.onPromoted(reason);
                return true;
            }
        }
        hybridController.onPromotionFailed();
        return false;
    }

    /// Evaluates idle demotion under {@link HybridPresentationPolicy#ADAPTIVE_HYBRID}.
    /// Returns {@code true} if the presenter demoted from GPU back to pure CPU.
    public synchronized boolean evaluateHybridIdleDemotion(Scene lastScene) {
        Objects.requireNonNull(lastScene, "lastScene");
        if (hybridController.policy() != HybridPresentationPolicy.ADAPTIVE_HYBRID || !isUsingGPU()) {
            return false;
        }
        var decision = hybridController.evaluateGPUFrame(lastScene, true);
        if (decision.kind() != HybridPresentationController.DecisionKind.DEMOTE_TO_CPU) {
            return false;
        }
        closeGPU();
        resetSurface();
        fallback = null;
        targetAdapter = null;
        publishBackend("cpu", null);
        hybridController.onDemoted(decision.reason());
        return true;
    }

    /// Presents through negotiated browser remote WebGPU/WebGL2, falling back to raster PNG on loss.
    private boolean presentRemote(RemoteGPUCapability capability, Scene scene, @Nullable EvaluatedPose pose,
                                  @Nullable DamageRegion damage, long presentationId) {
        return backendSwitcher.presentRemote(
                capability, preferRemoteGPU, window, scene, pose, damage, presentationId, switcherCallbacks());
    }

    /// Exhausts GPU candidates before the fallback presenter commits to software.
    private boolean presentGPU(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                               @Nullable DamageRegion damage, long presentationId) {
        return backendSwitcher.presentGPU(scene, pose, damage, presentationId, switcherCallbacks());
    }

    /// Builds callbacks bridging {@link AppBackendSwitcher} to this presenter's GPU/CPU resources.
    private AppBackendSwitcher.Callbacks switcherCallbacks() {
        return new AppBackendSwitcher.Callbacks() {
            @Override public void openGPU(GPUBackend factory) { AppPresenter.this.openGPU(factory); }
            @Override public void closeGPU() { AppPresenter.this.closeGPU(); }
            @Override public boolean hasGPUSession() { return gpuSession != null; }
            @Override public boolean isGPUDeviceLost() { return gpuSession != null && gpuSession.device().isLost(); }
            @Override public boolean submitGPU(Scene scene, @Nullable EvaluatedPose pose,
                                               @Nullable DamageRegion damage, long presentationId) {
                return AppPresenter.this.submitGPU(scene, pose, damage, presentationId);
            }
            @Override public boolean presentCPU(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                                @Nullable DamageRegion damage) {
                return AppPresenter.this.presentCPU(surface, scene, pose, damage);
            }
            @Override public void publishRemoteReady(GPUBackend factory) {
                var caps = Objects.requireNonNull(gpuSession).device().capabilities();
                String id = remoteBackendId(caps);
                AppPresenter.this.publishBackend(id, synthesizeAdapter(id, factory.adapterIndex(), caps));
            }
            @Override public void publishCandidateReady(GPUBackend factory) {
                var resolved = resolveActiveAdapter(factory, Objects.requireNonNull(gpuSession).device());
                AppPresenter.this.publishBackend(factory.backendId(), resolved);
            }
            @Override public void publishBackend(String id) { AppPresenter.this.publishBackend(id, null); }
            @Override public void resetSurface() { AppPresenter.this.resetSurface(); }
            @Override public void disableFallback() {
                targetAdapter = null;
                fallback = null;
            }
            @Override public boolean hasCPUProvider() { return cpuProvider != null; }
        };
    }

    /// Device factories shared with secondary windows, each with its own fallback cursor.
    @Unmodifiable List<GPUBackend> gpuCandidates() { return backendSwitcher.candidates(); }

    /// Allocates a device generation via the discovered {@link GPUSceneRendererProvider}.
    private void openGPU(GPUBackend factory) {
        var provider = Objects.requireNonNull(gpuProvider, "GPU scene renderer provider unavailable");
        gpuSession = provider.openSession(window, factory, atlasBudgetBytes, textSubpixel, textHinting);
    }

    /// Submits the latest scene to the active swapchain, resizing between frames when necessary.
    private boolean submitGPU(Scene scene, @Nullable EvaluatedPose pose,
                              @Nullable DamageRegion damage, long presentationId) {
        var current = Objects.requireNonNull(gpuSession);
        var swapchain = current.swapchain();
        var size = window.metrics().physicalSize();
        if (size.width() != swapchain.width() || size.height() != swapchain.height()) {
            swapchain.resize(size.width(), size.height());
            damage = null;
        }
        if (colorController.prepareFrame(current.device(), swapchain, current::configureColor, scene)) {
            damage = null;
        }
        if (swapchain.retainsPreviousFrame() && damage != null && damage.intersect(new Rect(0, 0,
                swapchain.width() / scene.scaleFactor(), swapchain.height() / scene.scaleFactor())).isEmpty()) {
            return true;
        }
        return current.renderToSwapchain(scene, pose, damage == null ? null : damage.bounds(),
                presentationId, gpuResources, this::externalTexture);
    }

    /// Releases failed GPU state and paints the replacement software frame cleanly.
    private boolean recover(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                            @Nullable DamageRegion damage, long presentationId) {
        closeGPU();
        targetAdapter = null;
        if (remote == null) {
            fallback = null;
            publishBackend("cpu", null);
            resetSurface();
        } else {
            publishBackend("raster", null);
        }
        if (cpuProvider == null) return false;
        return presentCPU(surface, scene, pose, null);
    }

    /// Releases GPU resources and trims software scratch buffers on hibernation.
    @Override
    public void hibernate() {
        try {
            var decision = hybridController.onHibernated();
            closeGPU();
            if (decision.kind() == HybridPresentationController.DecisionKind.DEMOTE_TO_CPU) {
                resetSurface();
                fallback = null;
                targetAdapter = null;
                publishBackend("cpu", null);
                hybridController.onDemoted(decision.reason());
            }
        } finally {
            for (var presenter : cpus) presenter.hibernate();
        }
    }

    /// Retires the GPU device generation and thread-local CPU presenters.
    @Override
    public void close() {
        try {
            closeGPU();
        } finally {
            for (var presenter : cpus) presenter.hibernate();
            cpus.clear();
            cpu.remove();
        }
    }

    /// Safely releases the active GPU generation without disturbing thread-local software presenters.
    private void closeGPU() {
        @Nullable GPUSceneSession current = gpuSession;
        if (current == null) return;
        gpuSession = null;
        @Nullable var attached = attachment;
        var adapter = current.device();
        if (attached != null && !adapter.isLost()) {
            try {
                attached.resources().releaseExternal3DResources(adapter.deviceGeneration());
            } catch (RuntimeException ignored) {
                // Device loss or teardown race already invalidated cached 3D buffers.
            }
        }
        try {
            current.close();
        } finally {
            colorController.reset();
            cancelDemotion();
        }
    }
}
