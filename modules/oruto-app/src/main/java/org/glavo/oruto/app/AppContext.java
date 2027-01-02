package org.glavo.oruto.app;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.SubtreeSnapshotOptions;
import org.glavo.oruto.core.WidgetSnapshot;
import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.host.HostStorage;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.core.style.TransitionSpec;
import org.glavo.oruto.core.toast.ToastController;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.SoftwareRendererProvider;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.spi.gpu.GPUAdapterInfo;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendProvider;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.storage.StorageCapability;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.RemoteGPUCapability;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.theme.StateLayerIndication;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Per-application runtime handle injected via {@link #CURRENT} into every managed window.
@NotNullByDefault
public final class AppContext {
    /// Environment binding exposing the owning {@link AppContext} to mounted widgets.
    public static final EnvironmentKey<@Nullable AppContext> CURRENT = EnvironmentKey.of(() -> null);

    /// Owning platform host.
    private final PlatformHost platformHost;
    /// Shared resource lifecycle tracker surviving secondary window closures.
    private final ResourceLifecycleTracker resourceTracker;
    /// Multi-window manager coordinating top-level windows.
    private final WindowManager windows;
    /// Sealed lifetime handle matching the owning host model.
    private final AppLifetime lifetime;
    /// Unified fonts, images, and SVG asset store.
    private final AppAssets assets;
    /// Shared application toast notification controller.
    private final ToastController toasts = new ToastController();
    /// Virtual-thread executor for non-blocking background work, closed on shutdown.
    private final ExecutorService backgroundExecutor = Executors.newVirtualThreadPerTaskExecutor();
    /// Reactive visual theme signal.
    private final Signal<Theme> theme;
    /// Reactive theme mode signal (`SYSTEM`, `LIGHT`, `DARK`, `HIGH_CONTRAST`).
    private final Signal<AppThemeMode> themeMode;
    /// Reactive active locale signal.
    private final Signal<Locale> locale;
    /// Resolver mapping locales to writing modes.
    private final Function<Locale, WritingMode> writingModeResolver;
    /// Resolver mapping locales to text directions.
    private final Function<Locale, TextDirection> textDirectionResolver;
    /// Whether the application is running interactively (false for smoke/preview/headless runs).
    private final boolean interactive;
    /// Whether OLED dark mode and e-paper automatically select specialized theme presets.
    private final boolean adaptThemeToDisplayMedium;
    /// Last reported primary display medium.
    private DisplayMedium displayMedium = DisplayMedium.STANDARD;
    /// Ordered GPU candidates selected for new native windows.
    private @Unmodifiable List<GPUBackend> gpuCandidates = List.of();
    /// Whether {@link #gpuCandidates} came from an explicit runtime switch (inherited by new windows).
    private boolean explicitGPUSelection;
    /// All currently open managed windows and their presenters (platform thread only).
    private final Map<ManagedWindow, AppPresenter> windowPresenters = new LinkedHashMap<>();
    /// Presenter selected when a windowless session acquires a primary surface.
    private final Signal<@Nullable AppPresenter> primaryPresenter = Signal.of(null);
    /// GPU atlas budget applied to presenters opened for secondary windows.
    private final long atlasBudgetBytes;
    /// Reactive active backend identifier exposed by the primary window's presenter.
    private final Signal<String> activeBackendId = Signal.of("cpu");
    /// Reactive active renderer label exposed by the primary window's presenter.
    private final Signal<String> activeBackendLabel = Signal.of("CPU");
    /// Reactive active physical GPU adapter exposed by the primary window's presenter.
    private final Signal<@Nullable GPUAdapterInfo> activeGPUAdapter = Signal.of(null);
    /// Reactive effect scope keeping theme/locale/window backgrounds synchronized with zero polling.
    private final EffectScope scope = new EffectScope();
    /// Whether system display-locale updates should be applied automatically.
    private boolean followSystemLocale;
    /// Prevents redundant theme-mode updates while resolving system appearance.
    private boolean syncingTheme;
    /// Tracks whether {@link #close()} has already run.
    private boolean closed;

    /// Shared virtual-thread and UI-loop task dispatchers injected into managed windows.
    private final TaskDispatchers taskDispatchers;

    /// Constructs the runtime context for one {@link OrutoApp} invocation.
    AppContext(PlatformHost platformHost,
               ResourceLifecycleTracker resourceTracker,
               WindowManager windows,
               AppLifetime lifetime,
               AppAssets assets,
               Signal<Theme> theme,
               Signal<AppThemeMode> themeMode,
               Signal<Locale> locale,
               boolean followSystemLocale,
               Function<Locale, WritingMode> writingModeResolver,
               Function<Locale, TextDirection> textDirectionResolver,
               boolean interactive,
               boolean adaptThemeToDisplayMedium,
               long atlasBudgetBytes) {
        this.platformHost = Objects.requireNonNull(platformHost);
        this.resourceTracker = Objects.requireNonNull(resourceTracker);
        this.windows = Objects.requireNonNull(windows);
        this.lifetime = Objects.requireNonNull(lifetime);
        this.assets = Objects.requireNonNull(assets);
        this.theme = Objects.requireNonNull(theme);
        this.themeMode = Objects.requireNonNull(themeMode);
        this.locale = Objects.requireNonNull(locale);
        this.followSystemLocale = followSystemLocale;
        this.writingModeResolver = Objects.requireNonNull(writingModeResolver);
        this.textDirectionResolver = Objects.requireNonNull(textDirectionResolver);
        this.interactive = interactive;
        this.adaptThemeToDisplayMedium = adaptThemeToDisplayMedium;
        this.atlasBudgetBytes = atlasBudgetBytes;
        this.taskDispatchers = new TaskDispatchers(backgroundExecutor, this::runOnUI, ProgressDeliveryPolicy.FRAME_PACED);
        bindReactiveSynchronizers();
    }

    /// Returns the default {@link TaskDispatchers} backed by virtual threads and the platform UI loop.
    public TaskDispatchers taskDispatchers() {
        return taskDispatchers;
    }

    /// Follows the primary backend even for subscribers created before the first window.
    void bindPrimary(@Nullable AppPresenter presenter) {
        gpuCandidates = presenter == null ? List.of() : presenter.gpuCandidates();
        explicitGPUSelection = false;
        primaryPresenter.set(presenter);
    }

    /// Registers a live window presenter for multi-window runtime switching.
    void registerWindowPresenter(ManagedWindow window, AppPresenter presenter) {
        windowPresenters.put(Objects.requireNonNull(window), Objects.requireNonNull(presenter));
    }

    /// Removes a closed window presenter so it is never retained.
    void unregisterWindowPresenter(ManagedWindow window) {
        windowPresenters.remove(window);
    }

    /// Subscribes purely reactive, zero-idle-wakeup synchronizers for theme mode, canvas colors, and locale.
    private void bindReactiveSynchronizers() {
        scope.effect(() -> {
            @Nullable var presenter = primaryPresenter.get();
            activeBackendId.set(presenter == null ? "cpu" : presenter.activeBackendId().get());
            activeBackendLabel.set(presenter == null ? "CPU" : presenter.activeBackendLabel().get());
            activeGPUAdapter.set(presenter == null ? null : presenter.activeAdapter().get());
        });

        var lastMode = new @Nullable AppThemeMode[]{themeMode.peek()};
        scope.effect(() -> {
            AppThemeMode next = themeMode.get();
            if (next == lastMode[0]) return;
            lastMode[0] = next;
            applyThemeMode(next);
        });

        var lastTheme = new Theme[]{theme.peek()};
        scope.effect(() -> {
            Theme next = theme.get();
            if (next.equals(lastTheme[0])) return;
            lastTheme[0] = next;
            syncThemeToWindows(next);
        });

        var lastLocale = new Locale[]{locale.peek()};
        scope.effect(() -> {
            Locale next = locale.get();
            if (next.equals(lastLocale[0])) return;
            lastLocale[0] = next;
            broadcastLocale(next);
        });
    }

    /// Cached storage capability resolved lazily from the owning platform host.
    private @Nullable StorageCapability storage;
    /// Returns the host's handle-based {@link StorageCapability}, or {@code null} when unavailable.
    public @Nullable StorageCapability storage() {
        if (storage == null) {
            storage = HostStorage.resolve(platformHost);
        }
        return storage;
    }

    /// Returns the owning platform host.
    public PlatformHost platformHost() {
        return platformHost;
    }

    /// Returns the shared resource lifecycle tracker.
    public ResourceLifecycleTracker resourceTracker() {
        return resourceTracker;
    }

    /// Returns the multi-window manager.
    public WindowManager windows() {
        return windows;
    }

    /// Returns the sealed {@link AppLifetime} representing this application's hosting model.
    public AppLifetime lifetime() {
        return lifetime;
    }

    /// Installs or clears the primary window's system Back action after popup and overlay dismissal.
    public void setBackHandler(@Nullable BooleanSupplier handler) {
        primaryWindow().session().setBackHandler(handler);
    }

    /// Returns the currently open primary managed window.
    public ManagedWindow primaryWindow() {
        @Nullable var primary = windows.primaryWindow();
        if (primary == null) throw new IllegalStateException("Primary window is not open");
        return primary;
    }

    /// Returns the shared font, image, and SVG asset store.
    public AppAssets assets() {
        return assets;
    }

    /// Captures a standalone vector snapshot of a mounted widget belonging to any open window.
    public WidgetSnapshot captureSubtreeScene(Widget target) {
        return captureSubtreeScene(target, SubtreeSnapshotOptions.defaults());
    }

    /// Captures a standalone vector snapshot of a mounted widget belonging to any open window.
    public WidgetSnapshot captureSubtreeScene(Widget target, SubtreeSnapshotOptions options) {
        requirePlatformThread();
        return WidgetSnapshotter.captureScene(findOwningWindow(target), target, options);
    }

    /// Renders a mounted widget subtree into an owned RGBA8 sRGB {@link PixelBuffer}.
    public PixelBuffer snapshotWidget(Widget target) {
        return snapshotWidget(target, SubtreeSnapshotOptions.defaults());
    }

    /// Renders a mounted widget subtree into an owned RGBA8 sRGB {@link PixelBuffer}.
    public PixelBuffer snapshotWidget(Widget target, SubtreeSnapshotOptions options) {
        requirePlatformThread();
        return WidgetSnapshotter.rasterize(findOwningWindow(target), target, options, assets, owner -> {
            @Nullable var presenter = windowPresenters.get(owner);
            return presenter != null ? presenter.cpuProvider() : null;
        });
    }

    /// Renders a mounted widget subtree and encodes the result as PNG bytes.
    public byte[] snapshotWidgetPNG(Widget target) {
        return snapshotWidgetPNG(target, SubtreeSnapshotOptions.defaults());
    }

    /// Renders a mounted widget subtree and encodes the result as PNG bytes.
    public byte[] snapshotWidgetPNG(Widget target, SubtreeSnapshotOptions options) {
        requirePlatformThread();
        return WidgetSnapshotter.encodePNG(findOwningWindow(target), target, options, assets, owner -> {
            @Nullable var presenter = windowPresenters.get(owner);
            return presenter != null ? presenter.cpuProvider() : null;
        });
    }

    /// Renders a mounted widget subtree and pins the bitmap into {@link #assets()} as a reusable image.
    public ImageResourceId snapshotWidgetToImage(Widget target) {
        return snapshotWidgetToImage(target, SubtreeSnapshotOptions.defaults());
    }

    /// Renders a mounted widget subtree and pins the bitmap into {@link #assets()} as a reusable image.
    public ImageResourceId snapshotWidgetToImage(Widget target, SubtreeSnapshotOptions options) {
        requirePlatformThread();
        return WidgetSnapshotter.pinImage(findOwningWindow(target), target, options, assets, owner -> {
            @Nullable var presenter = windowPresenters.get(owner);
            return presenter != null ? presenter.cpuProvider() : null;
        });
    }

    /// Locates the open window whose root widget owns {@code target}.
    private ManagedWindow findOwningWindow(Widget target) {
        if (!target.isMounted()) {
            throw new IllegalArgumentException("Target widget is not mounted");
        }
        Widget root = target;
        while (root.parent() != null) {
            root = Objects.requireNonNull(root.parent());
        }
        for (var window : windows.windows().peek()) {
            if (window.isOpen() && window.session().runtime().root() == root) {
                return window;
            }
        }
        throw new IllegalArgumentException("Target widget does not belong to any open window of this AppContext");
    }

    /// Returns the shared toast controller.
    public ToastController toasts() {
        return toasts;
    }

    /// Returns the Java 25 virtual-thread executor for background work.
    public ExecutorService backgroundExecutor() {
        return backgroundExecutor;
    }

    /// Runs {@code task} immediately on the platform thread or posts it to the host event loop.
    public void runOnUI(Runnable task) {
        Objects.requireNonNull(task, "task");
        if (platformHost.eventLoop().isPlatformThread()) {
            task.run();
        } else {
            platformHost.eventLoop().post(task);
        }
    }

    /// Runs a transaction on the platform thread, preferring the focused window and then the primary.
    /// Before the first window opens, mutations run as a regular reactive batch.
    public void withAnimation(AnimationTransaction transaction, Runnable body) {
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(body);
        runOnUI(() -> {
            @Nullable var window = windows.focusedWindow().peek();
            if (window == null) window = windows.primaryWindow();
            if (window == null && windows.windowCount() > 0) window = windows.windows().peek().getFirst();
            if (window == null) Signal.batch(body);
            else window.runtime().withAnimation(transaction, body);
        });
    }

    /// Applies a transition to eligible mutations on the platform thread.
    public void withAnimation(TransitionSpec transition, Runnable body) {
        withAnimation(AnimationTransaction.of(transition), body);
    }

    /// Applies spring motion to eligible mutations on the platform thread.
    public void withAnimation(SpringSpec spring, Runnable body) {
        withAnimation(AnimationTransaction.spring(spring), body);
    }

    /// Suppresses ambient and configured transitions for these mutations.
    public void withoutAnimation(Runnable body) {
        withAnimation(AnimationTransaction.DISABLED, body);
    }

    /// Returns the writable reactive theme signal.
    public Signal<Theme> theme() {
        return theme;
    }

    /// Returns the writable reactive theme-mode signal (`SYSTEM`, `LIGHT`, `DARK`, `HIGH_CONTRAST`).
    public Signal<AppThemeMode> themeMode() {
        return themeMode;
    }

    /// Returns the writable reactive locale signal.
    public Signal<Locale> locale() {
        return locale;
    }

    /// Switches to {@code nextLocale}, disables automatic system-locale tracking, and broadcasts to all open windows.
    public void setLocale(Locale nextLocale) {
        Objects.requireNonNull(nextLocale, "nextLocale");
        followSystemLocale = false;
        if (locale.peek().equals(nextLocale)) {
            broadcastLocale(nextLocale);
        } else {
            locale.set(nextLocale);
        }
    }

    /// Re-reads the JVM display locale when automatic system-locale tracking is enabled.
    public void refreshSystemLocale() {
        if (!followSystemLocale) return;
        Locale systemLocale = Locale.getDefault(Locale.Category.DISPLAY);
        if (!locale.peek().equals(systemLocale)) {
            locale.set(systemLocale);
        }
    }

    /// Returns the reactive backend identifier of the primary window's active rendering backend.
    public ReadableSignal<String> activeBackendId() {
        return activeBackendId;
    }

    /// Returns the reactive human-readable label of the primary window's active rendering backend.
    public ReadableSignal<String> activeBackendLabel() {
        return activeBackendLabel;
    }

    /// Returns the reactive descriptor of the primary window's active physical GPU adapter.
    public ReadableSignal<@Nullable GPUAdapterInfo> activeGPUAdapter() {
        return activeGPUAdapter;
    }

    /// Enumerates compatible physical GPU adapters using a fresh {@link ServiceLoader} scan.
    public @Unmodifiable List<GPUAdapterInfo> enumerateGPUAdapters() {
        var kind = currentNativeSurfaceKind();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        var adapters = new ArrayList<GPUAdapterInfo>();
        ServiceLoader.load(GPUBackendProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(p -> p.isAvailable(kind))
                .sorted(Comparator.comparingInt(GPUBackendProvider::priority).reversed()
                        .thenComparingInt(p -> OrutoApp.osBackendRank(p.id(), os)))
                .forEach(provider -> adapters.addAll(provider.enumerateAdapters(kind)));
        return List.copyOf(adapters);
    }

    /// Switches all open windows to the specified physical GPU adapter under each window's present barrier.
    /// Must be called on the platform UI thread.
    public GPUSwitchResult switchGPU(GPUAdapterInfo adapter) {
        Objects.requireNonNull(adapter, "adapter");
        requirePlatformThread();
        var kind = currentNativeSurfaceKind();
        @Nullable var provider = ServiceLoader.load(GPUBackendProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(p -> OrutoApp.matchesBackend(p.id(), adapter.backendId()))
                .filter(p -> p.isAvailable(kind))
                .max(Comparator.comparingInt(GPUBackendProvider::priority))
                .orElse(null);
        if (provider == null) {
            return new GPUSwitchResult(false, activeBackendId.peek(), activeBackendLabel.peek(),
                    activeGPUAdapter.peek(), "GPU backend unavailable: " + adapter.backendId());
        }
        GPUBackend factory;
        try {
            factory = provider.create(adapter.adapterIndex());
        } catch (RuntimeException ex) {
            return new GPUSwitchResult(false, activeBackendId.peek(), activeBackendLabel.peek(),
                    activeGPUAdapter.peek(), "GPU adapter unavailable: " + ex.getMessage());
        }
        return switchAllWindows(
                presenter -> presenter.switchGPU(factory, adapter),
                () -> {
                    gpuCandidates = List.of(factory);
                    explicitGPUSelection = true;
                });
    }

    /// Switches all open windows to CPU software rendering (or browser raster on remote hosts).
    /// Must be called on the platform UI thread.
    public GPUSwitchResult switchToCPU() {
        requirePlatformThread();
        return switchAllWindows(AppPresenter::switchToCPU, () -> {
            gpuCandidates = List.of();
            explicitGPUSelection = false;
        });
    }

    /// Switches all open windows to the named backend (`"cpu"`, `"raster"`, `"auto"`, `"d3d11"`, `"vulkan"`, etc.).
    /// Must be called on the platform UI thread.
    public GPUSwitchResult switchBackend(String backendId) {
        Objects.requireNonNull(backendId, "backendId");
        requirePlatformThread();
        String normalized = backendId.trim().toLowerCase(Locale.ROOT);
        @Nullable var primary = leadWindow();
        boolean isRemote = primary != null && primary.surface().queryCapability(RemoteGPUCapability.class) != null;
        if ("cpu".equals(normalized) || "raster".equals(normalized)) {
            return isRemote
                    ? switchAllWindows(p -> p.switchRemoteMode(false), () -> {})
                    : switchToCPU();
        }
        if ("auto".equals(normalized)) {
            if (isRemote) {
                return switchAllWindows(p -> p.switchRemoteMode(true), () -> {});
            }
            var adapters = enumerateGPUAdapters();
            if (adapters.isEmpty()) return switchToCPU();
            var preferred = adapters.stream()
                    .filter(GPUAdapterInfo::defaultAdapter)
                    .findFirst()
                    .orElseGet(adapters::getFirst);
            return switchGPU(preferred);
        }
        if (isRemote && ("webgpu".equals(normalized) || "webgl2".equals(normalized)
                || "webgpu+webgl2".equals(normalized))) {
            return switchAllWindows(p -> p.switchRemoteMode(true), () -> {});
        }
        var adapters = enumerateGPUAdapters();
        @Nullable var match = adapters.stream()
                .filter(a -> OrutoApp.matchesBackend(a.backendId(), normalized) && a.defaultAdapter())
                .findFirst()
                .orElseGet(() -> adapters.stream()
                        .filter(a -> OrutoApp.matchesBackend(a.backendId(), normalized))
                        .findFirst()
                        .orElse(null));
        if (match == null) {
            return new GPUSwitchResult(false, activeBackendId.peek(), activeBackendLabel.peek(),
                    activeGPUAdapter.peek(), "GPU backend unavailable: " + backendId);
        }
        return switchGPU(match);
    }

    /// Executes a coordinated barrier switch on the lead window first, aborting secondary switches on failure.
    private GPUSwitchResult switchAllWindows(Function<AppPresenter, GPUSwitchResult> action, Runnable onPrimaryOk) {
        @Nullable var primary = leadWindow();
        if (primary == null) {
            onPrimaryOk.run();
            return new GPUSwitchResult(false, activeBackendId.peek(), activeBackendLabel.peek(),
                    activeGPUAdapter.peek(), "No open windows");
        }
        var primaryPresenter = Objects.requireNonNull(windowPresenters.get(primary));
        var primaryHolder = new AtomicReference<GPUSwitchResult>();
        primary.session().runOnPresentBarrier(() -> primaryHolder.set(action.apply(primaryPresenter)));
        primaryPresenter.syncSignalsOnOwnerThread();
        var primaryResult = Objects.requireNonNull(primaryHolder.get());
        if (!primaryResult.switched() && primaryResult.message() != null) {
            return primaryResult;
        }
        onPrimaryOk.run();
        boolean anySwitched = primaryResult.switched();
        if (primaryResult.switched()) requestRedraw(primary);
        for (var entry : List.copyOf(windowPresenters.entrySet())) {
            var window = entry.getKey();
            var presenter = entry.getValue();
            if (window == primary || !window.isOpen()) continue;
            var secHolder = new AtomicReference<GPUSwitchResult>();
            window.session().runOnPresentBarrier(() -> secHolder.set(action.apply(presenter)));
            presenter.syncSignalsOnOwnerThread();
            var secResult = Objects.requireNonNull(secHolder.get());
            if (secResult.switched()) {
                anySwitched = true;
                requestRedraw(window);
            }
        }
        if (anySwitched && !primaryResult.switched()) {
            return new GPUSwitchResult(true, primaryResult.activeBackendId(),
                    primaryResult.activeBackendLabel(), primaryResult.activeAdapter(), primaryResult.message());
        }
        return primaryResult;
    }

    /// Resolves the lead window (primary when open, otherwise first live secondary window).
    private @Nullable ManagedWindow leadWindow() {
        @Nullable var primary = windows.primaryWindow();
        if (primary != null && primary.isOpen() && windowPresenters.containsKey(primary)) return primary;
        for (var window : windowPresenters.keySet()) {
            if (window.isOpen()) return window;
        }
        return null;
    }

    /// Determines the native surface kind used for adapter enumeration.
    private NativeSurfaceKind currentNativeSurfaceKind() {
        @Nullable var lead = leadWindow();
        if (lead == null) return NativeSurfaceKind.UNKNOWN;
        @Nullable var handle = lead.surface().queryCapability(NativeHandleCapability.class);
        return handle == null ? NativeSurfaceKind.UNKNOWN : handle.nativeSurfaceKind();
    }

    /// Requests a full paint pass and wakes the window host loop.
    private static void requestRedraw(ManagedWindow window) {
        if (!window.isOpen()) return;
        window.runtime().requestCommit(DirtyDomain.PAINT);
        window.surface().requestWakeup();
    }

    /// Rejects off-thread runtime switching calls immediately.
    private void requirePlatformThread() {
        if (!platformHost.eventLoop().isPlatformThread()) {
            throw new IllegalStateException("Runtime GPU switching must run on the platform UI thread");
        }
    }

    /// Returns true for normal interactive sessions and false for smoke/preview/headless runs.
    public boolean isInteractive() {
        return interactive;
    }

    /// Opens a secondary top-level window inheriting {@link #CURRENT}, dynamic theme, locale, and shared assets.
    public ManagedWindow openWindow(WindowDescriptor descriptor, Function<ManagedWindow, Widget> rootBuilder) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(rootBuilder, "rootBuilder");
        return windows.open(buildWindowSpec(null, descriptor, rootBuilder));
    }

    /// Focuses the existing open window for {@code key}, or opens a new secondary window bound to {@code key}.
    public ManagedWindow openOrFocusWindow(String key, WindowDescriptor descriptor,
                                           Function<ManagedWindow, Widget> rootBuilder) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(rootBuilder, "rootBuilder");
        return windows.openOrGet(key, () -> buildWindowSpec(key, descriptor, rootBuilder));
    }

    /// Requests graceful application exit via the host event loop.
    public void exit() {
        platformHost.eventLoop().requestExit();
    }

    /// Resolves a {@link SystemAppearance} snapshot into a concrete {@link ThemeAppearance}.
    static ThemeAppearance resolveAppearance(SystemAppearance appearance) {
        if (appearance.highContrast()) return ThemeAppearance.HIGH_CONTRAST;
        return appearance.colorScheme() == ColorScheme.DARK ? ThemeAppearance.DARK : ThemeAppearance.LIGHT;
    }

    /// Handles live system appearance changes when {@link #themeMode()} is {@link AppThemeMode#SYSTEM}.
    void onSystemAppearanceChanged(SystemAppearance appearance) {
        if (themeMode.peek() != AppThemeMode.SYSTEM) return;
        Theme next = resolveTheme(theme.peek(), resolveAppearance(appearance));
        if (!next.equals(theme.peek())) theme.set(next);
    }

    /// Re-evaluates theme presets when the primary display medium changes (e.g. moving to OLED or e-paper).
    void onDisplayMediumChanged(DisplayMedium nextMedium) {
        DisplayMedium previous = displayMedium;
        displayMedium = Objects.requireNonNull(nextMedium, "nextMedium");
        if (!adaptThemeToDisplayMedium || previous == nextMedium) return;
        if (syncingTheme) return;
        syncingTheme = true;
        try {
            @Nullable ManagedWindow primary = windows.primaryWindow();
            ThemeAppearance target = switch (themeMode.peek()) {
                case LIGHT -> ThemeAppearance.LIGHT;
                case DARK -> ThemeAppearance.DARK;
                case HIGH_CONTRAST -> ThemeAppearance.HIGH_CONTRAST;
                case SYSTEM -> primary == null
                        ? ThemeAppearance.LIGHT
                        : resolveAppearance(primary.session().systemAppearance());
            };
            Theme current = theme.peek();
            Theme next = resolveTheme(current, target);
            if (!next.equals(current)) {
                theme.set(next);
            } else {
                syncThemeToWindows(next);
            }
        } finally {
            syncingTheme = false;
        }
    }

    /// Resolves the target theme honoring OLED true-black and e-paper adaptations while preserving theme extensions.
    private Theme resolveTheme(Theme current, ThemeAppearance target) {
        if (adaptThemeToDisplayMedium) {
            if (displayMedium == DisplayMedium.E_PAPER) {
                var epaper = Themes.ePaper();
                return epaper.withDensity(current.density())
                        .withSkins(current.skins())
                        .withExtensions(current.extensions())
                        .withPaletteResolver(current.paletteResolver())
                        .withAppearanceResolver(current.appearanceResolver());
            }
            if (displayMedium == DisplayMedium.OLED && target == ThemeAppearance.DARK) {
                var oled = Themes.darkOled();
                return oled.withDensity(current.density())
                        .withSkins(current.skins())
                        .withExtensions(current.extensions())
                        .withPaletteResolver(current.paletteResolver())
                        .withAppearanceResolver(current.appearanceResolver());
            }
        }
        if (displayMedium != DisplayMedium.E_PAPER
                && current.palette().equals(Themes.ePaper().palette())
                && current.motion() == org.glavo.oruto.theme.ThemeMotion.REDUCED) {
            var resolver = current.appearanceResolver();
            if (resolver != null) {
                Theme restored = Objects.requireNonNull(resolver.apply(target));
                return mergeExtraExtensions(restored, current)
                        .withDensity(current.density())
                        .withSkins(current.skins());
            }
            if (current.paletteResolver() != null) {
                var palette = current.paletteResolver().apply(target);
                Theme preset = switch (target) {
                    case LIGHT -> Themes.light();
                    case DARK -> Themes.dark();
                    case HIGH_CONTRAST -> Themes.highContrast();
                };
                return preset.withPalette(palette)
                        .withDensity(current.density())
                        .withSkins(current.skins())
                        .withExtensions(current.extensions())
                        .withPaletteResolver(current.paletteResolver());
            }
            Theme preset = switch (target) {
                case LIGHT -> Themes.light();
                case DARK -> Themes.dark();
                case HIGH_CONTRAST -> Themes.highContrast();
            };
            return preset.withDensity(current.density())
                    .withSkins(current.skins())
                    .withExtensions(current.extensions());
        }
        return mergeExtraExtensions(current.withAppearance(target), current);
    }

    /// Keeps target-appearance extensions authoritative while preserving extra custom extensions from {@code current}.
    private static Theme mergeExtraExtensions(Theme resolved, Theme current) {
        var extra = current.extensions();
        if (extra.isEmpty()) return resolved;
        var merged = new java.util.HashMap<>(extra);
        merged.putAll(resolved.extensions());
        return resolved.withExtensions(merged);
    }

    /// Computes and applies the effective theme for the requested mode.
    private void applyThemeMode(AppThemeMode mode) {
        if (syncingTheme) return;
        syncingTheme = true;
        try {
            @Nullable ManagedWindow primary = windows.primaryWindow();
            ThemeAppearance target = switch (mode) {
                case LIGHT -> ThemeAppearance.LIGHT;
                case DARK -> ThemeAppearance.DARK;
                case HIGH_CONTRAST -> ThemeAppearance.HIGH_CONTRAST;
                case SYSTEM -> primary == null
                        ? ThemeAppearance.LIGHT
                        : resolveAppearance(primary.session().systemAppearance());
            };
            Theme next = resolveTheme(theme.peek(), target);
            if (!next.equals(theme.peek())) {
                theme.set(next);
            } else {
                syncThemeToWindows(next);
            }
        } finally {
            syncingTheme = false;
        }
    }

    /// Synchronizes canvas clear colors, high-contrast, indication, and focus visual style across all open windows.
    private void syncThemeToWindows(Theme next) {
        var canvas = next.palette().canvas();
        boolean highContrast = next.appearance() == ThemeAppearance.HIGH_CONTRAST;
        for (var window : windows.windows().peek()) {
            if (window.isOpen()) window.session().setBackgroundColor(canvas);
        }
        @Nullable Indication themeIndication = next.extension(Indication.class);
        Indication resolvedIndication = themeIndication != null ? themeIndication : StateLayerIndication.INSTANCE;
        var baseEnv = windows.baseEnvironment();
        boolean hcChanged = baseEnv.get(Environment.HIGH_CONTRAST) != highContrast;
        boolean indChanged = !Objects.equals(baseEnv.get(Environment.INDICATION), resolvedIndication);
        @Nullable FocusVisualStyle currentFocus = baseEnv.get(Environment.FOCUS_VISUAL_STYLE);
        @Nullable FocusVisualStyle nextFocus = currentFocus == null ? null : new FocusVisualStyle(
                next.palette().focusRing(),
                canvas,
                currentFocus.primaryWidth(),
                currentFocus.secondaryWidth(),
                currentFocus.outset(),
                currentFocus.defaultRadii());
        boolean focusChanged = currentFocus != null && !Objects.equals(currentFocus, nextFocus);
        if (hcChanged || indChanged || focusChanged) {
            windows.updateBaseEnvironment(env -> {
                var updated = env
                        .with(Environment.HIGH_CONTRAST, highContrast)
                        .with(Environment.INDICATION, resolvedIndication);
                if (nextFocus != null) {
                    updated = updated.with(Environment.FOCUS_VISUAL_STYLE, nextFocus);
                }
                return updated;
            });
        }
    }

    /// Recomputes writing mode, text direction, and font fallback chain, broadcasting to all open windows.
    private void broadcastLocale(Locale next) {
        TextDirection direction = Objects.requireNonNull(textDirectionResolver.apply(next));
        WritingMode writingMode = Objects.requireNonNull(writingModeResolver.apply(next));
        var chain = assets.fontChain(next);
        windows.updateBaseEnvironment(env -> env
                .with(Environment.LOCALE, next)
                .with(Environment.TEXT_DIRECTION, direction)
                .with(Environment.WRITING_MODE, writingMode)
                .with(TextWidget.FONTS, chain));
    }

    /// Builds a secondary window specification with an isolated {@link AppPresenter}.
    private WindowSpec buildWindowSpec(@Nullable String key, WindowDescriptor descriptor,
                                       Function<ManagedWindow, Widget> rootBuilder) {
        var holder = new @Nullable AppPresenter[1];
        var spec = WindowSpec.of(descriptor, rootBuilder)
                .primary(false)
                .background(theme.peek().palette().canvas())
                .presenterFactory(surface -> {
                    boolean inheritGPU = explicitGPUSelection
                            || surface.queryCapability(NativeHandleCapability.class) != null;
                    var selected = inheritGPU ? gpuCandidates : List.<GPUBackend>of();
                    @Nullable RemoteGPUCapability remote = surface.queryCapability(RemoteGPUCapability.class);
                    @Nullable var primary = primaryPresenter.peek();
                    var presenter = primary != null
                            ? new AppPresenter(surface, assets.renderResources(), remote, atlasBudgetBytes,
                                    selected, primary.gpuProvider(), primary.cpuProvider())
                            : new AppPresenter(surface, assets, remote, atlasBudgetBytes, selected);
                    holder[0] = presenter;
                    return presenter;
                })
                .onWindowCreated(managed -> {
                    @Nullable var presenter = holder[0];
                    if (presenter != null) {
                        presenter.attach(managed.session());
                        registerWindowPresenter(managed, presenter);
                        managed.session().addCloseListener(() -> unregisterWindowPresenter(managed));
                    }
                });
        if (key != null) spec.key(key);
        return spec;
    }

    /// Disposes reactive synchronizers, closes the lifetime, and shuts down the background virtual-thread executor.
    void close() {
        if (closed) return;
        closed = true;
        try {
            switch (lifetime) {
                case DesktopLifetime desktop -> desktop.close();
                case SingleViewLifetime single -> single.close();
                case MultiSessionLifetime _ -> {}
            }
            scope.close();
        } finally {
            backgroundExecutor.close();
        }
    }
}
