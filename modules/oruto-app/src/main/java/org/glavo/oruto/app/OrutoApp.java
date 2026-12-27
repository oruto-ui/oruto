package org.glavo.oruto.app;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.render.cpu.CpuAlphaMode;
import org.glavo.oruto.render.cpu.CpuPixelFormat;
import org.glavo.oruto.render.cpu.CpuRenderTarget;
import org.glavo.oruto.render.cpu.CpuRenderer;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.gpu.GpuAdapterInfo;
import org.glavo.oruto.spi.gpu.GpuHal;
import org.glavo.oruto.spi.gpu.GpuHalProvider;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.RemoteGpuCapability;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.glavo.oruto.widgets.theme.Themes;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Entry points for launching Oruto desktop, web, and headless applications with minimal boilerplate.
@NotNullByDefault
@SuppressWarnings("exports")
public final class OrutoApp {
    /// Static entry-point container only.
    private OrutoApp() {}

    /// Launches a desktop/web/headless application with default window and backend settings.
    public static void run(String title, Size size, Function<AppContext, Widget> rootBuilder) throws IOException {
        run(AppLaunchConfig.of(title, size), rootBuilder);
    }

    /// Launches an application configured by {@code config}, discovering the best platform host via {@link ServiceLoader}.
    public static void run(AppLaunchConfig config, Function<AppContext, Widget> rootBuilder) throws IOException {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(rootBuilder, "rootBuilder");
        @Nullable var selector = config.platformSelector();
        if (selector == null && config.platform().equals("headless")) {
            try (var host = new VirtualOutputHost()) {
                runWithHost(host, config, rootBuilder);
            }
            return;
        }
        var providers = ServiceLoader.load(PlatformHostProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .toList();
        var env = HostEnvironmentInfo.current();
        var provider = selector == null ? selectPlatform(config.platform(), providers)
                : selector.select(providers.stream().filter(PlatformHostProvider::isAvailable)
                        .sorted(Comparator.comparingInt(PlatformHostProvider::priority).reversed()).toList(), env);
        var settings = new HashMap<>(config.platformOptions());
        if (provider.kind() == PlatformHostKind.WEB) settings.putAll(config.webOptions());
        try (var host = provider.create(Map.copyOf(settings))) {
            runInternal(host, config, rootBuilder, null, env);
        }
    }

    /// Runs an application on a caller-supplied {@link PlatformHost}.
    public static void runWithHost(PlatformHost host, AppLaunchConfig config,
                                   Function<AppContext, Widget> rootBuilder) throws IOException {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(rootBuilder, "rootBuilder");
        runInternal(host, config, rootBuilder, null, HostEnvironmentInfo.current());
    }

    /// Launches an application headlessly on a {@link VirtualOutputHost}, executes {@code driver}, commits,
    /// asserts zero runtime failures, optionally exports {@link AppLaunchConfig#previewOutput()}, and tears down cleanly.
    public static void runHeadless(AppLaunchConfig config,
                                   Function<AppContext, Widget> rootBuilder,
                                   Consumer<AppContext> driver) throws IOException {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(rootBuilder, "rootBuilder");
        Objects.requireNonNull(driver, "driver");
        try (var host = new VirtualOutputHost()) {
            runInternal(host, config, rootBuilder, driver, HostEnvironmentInfo.current());
        }
    }

    /// Selects the optimal platform host provider matching {@code requestedPlatform}.
    public static PlatformHostProvider selectPlatform(String requestedPlatform, List<PlatformHostProvider> providers) {
        String id = Objects.requireNonNull(requestedPlatform, "requestedPlatform").toLowerCase(Locale.ROOT);
        boolean auto = id.equals("auto");
        var available = providers.stream()
                .filter(p -> auto || p.id().equals(id))
                .filter(PlatformHostProvider::isAvailable)
                .sorted(Comparator.comparingInt(PlatformHostProvider::priority).reversed())
                .toList();
        if (!auto && !available.isEmpty()) return available.getFirst();
        if (auto) {
            for (var kind : List.of(PlatformHostKind.NATIVE, PlatformHostKind.WEB)) {
                for (var provider : available) {
                    if (provider.kind() == kind) return provider;
                }
            }
        }
        throw new IllegalStateException("No available platform host for '" + requestedPlatform + "'");
    }

    /// Discovers the preferred GPU HAL respecting explicit backend names and OS priority order.
    public static @Nullable GpuHal selectGpu(String requestedBackend, boolean nativeSurface) {
        String backend = Objects.requireNonNull(requestedBackend, "requestedBackend").toLowerCase(Locale.ROOT);
        var chain = selectGpuChain(backend, null, nativeSurface ? NativeSurfaceKind.UNKNOWN : null,
                HostEnvironmentInfo.current(), true);
        return chain.isEmpty() ? null : chain.getFirst();
    }

    /// Selects compatible factories in presentation order. An empty list requests software rendering.
    public static @Unmodifiable List<GpuHal> selectGpuChain(AppLaunchConfig config, @Nullable NativeSurfaceKind kind,
                                                           HostEnvironmentInfo env) {
        return selectGpuChain(config.backend(), config.gpuSelector(), kind, env, false);
    }

    /// Preserves single-backend selection without creating unused fallback factories.
    private static @Unmodifiable List<GpuHal> selectGpuChain(String backend, @Nullable GpuSelector selector,
                                                            @Nullable NativeSurfaceKind kind, HostEnvironmentInfo env,
                                                            boolean firstOnly) {
        if (backend.equals("cpu")) return List.of();
        boolean auto = backend.equals("auto") || selector != null;
        if (kind != null) {
            String os = env.osName().toLowerCase(Locale.ROOT);
            var providers = ServiceLoader.load(GpuHalProvider.class).stream()
                    .map(ServiceLoader.Provider::get)
                    .filter(p -> auto || matchesBackend(p.id(), backend))
                    .filter(p -> p.isAvailable(kind))
                    .sorted(Comparator.comparingInt(GpuHalProvider::priority).reversed()
                            .thenComparingInt(p -> osBackendRank(p.id(), os)))
                    .toList();
            if (selector != null) {
                var owners = new LinkedHashMap<GpuAdapterInfo, GpuHalProvider>();
                for (var provider : providers) {
                    for (var adapter : provider.enumerateAdapters(kind)) owners.putIfAbsent(adapter, provider);
                }
                return selector.select(List.copyOf(owners.keySet()), kind, env).stream().map(adapter -> {
                    @Nullable var provider = owners.get(adapter);
                    if (provider == null) throw new IllegalArgumentException("Unknown GPU adapter: " + adapter);
                    return provider.create(adapter.adapterIndex());
                }).toList();
            }
            if (auto && !firstOnly) return providers.stream().map(GpuHalProvider::create).toList();
            if (!providers.isEmpty()) return List.of(providers.getFirst().create());
        }
        if (!auto) throw new IllegalStateException("Unavailable renderer backend: " + backend);
        return List.of();
    }

    /// Writes the latest committed scene (or software surface frame) to disk as a PNG file.
    public static void writePreviewPng(WindowSurface surface, WindowHostSession session,
                                       AppAssets assets, Path path) throws IOException {
        Objects.requireNonNull(surface, "surface");
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(assets, "assets");
        Objects.requireNonNull(path, "path");
        @Nullable Path parent = path.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);

        var size = surface.metrics().physicalSize();
        @Nullable var scene = session.runtime().lastScene();
        if (scene != null) {
            int w = Math.max(1, size.width());
            int h = Math.max(1, size.height());
            int stride = w * 4;
            byte[] pixels = new byte[stride * h];
            var segment = MemorySegment.ofArray(pixels);
            var target = CpuRenderTarget.of(segment, w, h, stride,
                    CpuPixelFormat.RGBA8_UNORM, CpuAlphaMode.OPAQUE, ColorSpace.SRGB);
            new CpuRenderer().render(scene, target, assets.renderResources());
            try (var buffer = PixelBuffer.wrapBorrowed(segment, w, h, stride,
                    PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
                 var out = Files.newOutputStream(path)) {
                assets.codecs().encode(ImageFormat.PNG, buffer, EncodeOptions.defaults(), out);
            }
            return;
        }

        @Nullable var software = surface.queryCapability(SoftwarePresentCapability.class);
        if (software == null) throw new IllegalStateException("No committed scene to export");
        try (var frame = Objects.requireNonNull(software.acquireFrame(size.width(), size.height()));
             var buffer = PixelBuffer.wrapBorrowed(frame.pixels(), frame.width(), frame.height(),
                     frame.strideBytes(), frame.bgraOrder() ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM,
                     AlphaMode.OPAQUE, ColorSpace.SRGB);
             var out = Files.newOutputStream(path)) {
            assets.codecs().encode(ImageFormat.PNG, buffer, EncodeOptions.defaults(), out);
        }
    }

    /// Core lifecycle driver shared by interactive, smoke, preview, and headless test launches.
    private static void runInternal(PlatformHost host, AppLaunchConfig config,
                                    Function<AppContext, Widget> rootBuilder,
                                    @Nullable Consumer<AppContext> driver,
                                    HostEnvironmentInfo env) throws IOException {
        boolean interactive = driver == null && !config.smoke() && config.previewOutput() == null;
        var tracker = new ResourceLifecycleTracker();
        @Nullable Runnable shutdownHook = config.onShutdown();
        try {
            @Nullable var configure = config.imageCodecConfigurer();
            var codecs = configure == null ? ImageCodecRegistry.createDefault() : ImageCodecRegistry.createDefault(configure);
            try (var assets = new AppAssets(tracker, host.queryCapability(SystemFontProvider.class), codecs)) {
                var mode = "web".equals(host.name())
                        ? RenderThreadingMode.DEDICATED_RENDER_THREAD : RenderThreadingMode.INLINE;

                var primaryPresenterHolder = new @Nullable AppPresenter[1];
                var themeMode = Signal.of(config.themeMode());
                var theme = Signal.of(switch (config.themeMode()) {
                    case DARK -> Themes.dark();
                    case HIGH_CONTRAST -> Themes.highContrast();
                    default -> Themes.light();
                });
                var initialLocale = config.initialLocale() != null
                        ? config.initialLocale() : Locale.getDefault(Locale.Category.DISPLAY);
                var locale = Signal.of(initialLocale);

                try (var windows = new WindowManager(host, tracker,
                        surface -> new AppPresenter(surface, assets, null, null, config.atlasBudgetBytes()),
                        mode).controllerPolicy(config.controllerPolicy()).closePolicy(config.closePolicy())) {

                    var contextHolder = new @Nullable AppContext[1];
                    var descriptor = config.windowDescriptor();
                    var primarySpec = WindowSpec.of(descriptor, managed -> {
                        var ctx = Objects.requireNonNull(contextHolder[0]);
                        return Objects.requireNonNull(rootBuilder.apply(ctx));
                    }).primary(true)
                      .background(theme.peek().palette().canvas())
                      .presenterFactory(surface -> {
                          @Nullable var titlebar = surface.queryCapability(TitlebarCapability.class);
                          if (titlebar != null) titlebar.setTitlebarMode(config.titlebarMode());
                          @Nullable var handles = surface.queryCapability(NativeHandleCapability.class);
                          var selected = interactive ? selectGpuChain(config,
                                  handles == null ? null : handles.nativeSurfaceKind(), env) : List.<GpuHal>of();
                          @Nullable RemoteGpuCapability remote = surface.queryCapability(RemoteGpuCapability.class);
                          var presenter = new AppPresenter(surface, assets, remote, config.atlasBudgetBytes(), selected);
                          primaryPresenterHolder[0] = presenter;
                          return presenter;
                      })
                      .onWindowCreated(managed -> {
                          var presenter = Objects.requireNonNull(primaryPresenterHolder[0]);
                          presenter.attach(managed.session());
                          SystemAppearance sysAppearance = managed.session().systemAppearance();
                          if (config.themeMode() == AppThemeMode.SYSTEM) {
                              Theme resolved = theme.peek().withAppearance(AppContext.resolveAppearance(sysAppearance));
                              theme.set(resolved);
                              managed.session().setBackgroundColor(resolved.palette().canvas());
                          }
                          var ctx = new AppContext(host, tracker, windows, assets, theme, themeMode, locale,
                                  config.followSystemLocale(), config.writingModeResolver(),
                                  config.textDirectionResolver(), interactive, presenter.gpuCandidates(),
                                  config.atlasBudgetBytes(), presenter.activeBackendLabel());
                          contextHolder[0] = ctx;

                          var baseEnv = Theme.dynamic(theme).environment()
                                  .with(AppContext.CURRENT, ctx)
                                  .with(TextWidget.FONTS, assets.fontChain(initialLocale))
                                  .with(Environment.FONT_MANAGER, assets.fontManager())
                                  .with(Environment.LOCALE, initialLocale)
                                  .with(Environment.TEXT_DIRECTION, config.textDirectionResolver().apply(initialLocale))
                                  .with(Environment.WRITING_MODE, config.writingModeResolver().apply(initialLocale))
                                  .with(Environment.HIGH_CONTRAST,
                                          theme.peek().appearance() == ThemeAppearance.HIGH_CONTRAST);
                          windows.baseEnvironment(baseEnv);
                          managed.session().setAppearanceListener(ctx::onSystemAppearanceChanged);
                      });

                    ManagedWindow primary = windows.open(primarySpec);
                    AppContext context = Objects.requireNonNull(contextHolder[0]);
                    try {
                        // Track window reactivation to refresh system locale when followSystemLocale is enabled.
                        var focused = new boolean[]{primary.session().isWindowFocused()};
                        primary.session().addFocusListener(active -> {
                            if (active && !focused[0]) context.refreshSystemLocale();
                            focused[0] = active;
                        });

                        if (driver != null) {
                            primary.session().commit();
                            driver.accept(context);
                            for (var window : List.copyOf(windows.windows().peek())) {
                                if (window.isOpen()) window.session().commit();
                            }
                            for (var window : List.copyOf(windows.windows().peek())) {
                                if (window.isOpen()) assertHealthy(window.session());
                            }
                            @Nullable Path preview = config.previewOutput();
                            if (preview != null) {
                                writePreviewPng(primary.surface(), primary.session(), assets, preview);
                            }
                            return;
                        }

                        if (config.smoke()) {
                            primary.session().commit();
                            if (config.onSmoke() != null) config.onSmoke().accept(context);
                            primary.session().commit();
                            assertHealthy(primary.session());
                            if (primary.session().presentedCommitVersion() == 0) {
                                throw new IllegalStateException("Application smoke run did not present a frame");
                            }
                            return;
                        }

                        @Nullable Path preview = config.previewOutput();
                        if (preview != null) {
                            primary.session().commit();
                            primary.session().commit();
                            assertHealthy(primary.session());
                            writePreviewPng(primary.surface(), primary.session(), assets, preview);
                            return;
                        }

                        primary.surface().setVisible(true);
                        host.eventLoop().runLoop();
                    } finally {
                        context.close();
                    }
                }
            }
        } finally {
            if (shutdownHook != null) shutdownHook.run();
        }
    }

    /// Throws if the UI runtime recorded an uncaught failure during commit.
    private static void assertHealthy(WindowHostSession session) {
        @Nullable Throwable failure = session.runtime().lastFailure();
        if (failure != null) {
            throw new IllegalStateException("Application runtime failed", failure);
        }
    }

    /// Matches backend aliases (`gl` ↔ `opengl`) cleanly.
    static boolean matchesBackend(String providerId, String requested) {
        if (providerId.equals(requested)) return true;
        return (requested.equals("gl") && providerId.equals("opengl"))
                || (requested.equals("opengl") && providerId.equals("gl"));
    }

    /// Deterministic tie-breaking preference per operating system.
    private static int osBackendRank(String providerId, String os) {
        if (os.startsWith("windows")) {
            return switch (providerId) {
                case "d3d11" -> 0;
                case "vulkan" -> 1;
                case "opengl", "gl" -> 2;
                default -> 10;
            };
        }
        if (os.contains("mac")) {
            return "metal".equals(providerId) ? 0 : 10;
        }
        return switch (providerId) {
            case "vulkan" -> 0;
            case "opengl", "gl" -> 1;
            case "gles" -> 2;
            default -> 10;
        };
    }
}
