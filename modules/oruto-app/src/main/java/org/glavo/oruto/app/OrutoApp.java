package org.glavo.oruto.app;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.RenderExecutor;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.GPUSceneRendererProvider;
import org.glavo.oruto.scene.SoftwareRendererProvider;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.gpu.GPUAdapterInfo;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendProvider;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.host.MultiSessionHostCapability;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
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
        var env = HostEnvironmentInfo.current();
        try (var host = createHost(config, env, false)) {
            runInternal(host, config, rootBuilder, null, env);
        }
    }

    /// Launches independent browser sessions by default, sharing assets and a bounded render pool.
    public static void runMultiSession(AppLaunchConfig config, Function<AppContext, Widget> rootBuilder) throws IOException {
        Objects.requireNonNull(rootBuilder);
        try (var host = createHost(config, HostEnvironmentInfo.current(), true)) {
            runMultiSessionWithHost(host, config, rootBuilder);
        }
    }

    /// Launches an application configured through the sealed {@link AppLifetime} contract,
    /// allowing exhaustive Java 25 pattern matching over desktop, single-view, and multi-session hosts.
    public static void runLifetime(AppLaunchConfig config, Consumer<AppLifetime> configure) throws IOException {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(configure, "configure");
        @Nullable var selector = config.platformSelector();
        if (selector == null && config.platform().equals("headless")) {
            try (var host = new VirtualOutputHost()) {
                runLifetimeWithHost(host, config, configure);
            }
            return;
        }
        var env = HostEnvironmentInfo.current();
        try (var host = createHost(config, env, false)) {
            runLifetimeWithHost(host, config, configure);
        }
    }

    /// Runs an application configured through {@link AppLifetime} on a caller-supplied {@link PlatformHost}.
    public static void runLifetimeWithHost(PlatformHost host, AppLaunchConfig config,
                                           Consumer<AppLifetime> configure) throws IOException {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(configure, "configure");
        var env = HostEnvironmentInfo.current();
        @Nullable var multi = host.queryCapability(MultiSessionHostCapability.class);
        if (multi != null) {
            try (@Nullable var catalog = config.sharedAssets() == null
                         ? new SharedAppAssets(host.queryCapability(SystemFontProvider.class), OrutoSession.codecs(config))
                         : null;
                 @Nullable var pool = config.renderExecutor() == null
                         ? RenderExecutor.sharedPool(Math.max(2, Runtime.getRuntime().availableProcessors())) : null) {
                var shared = catalog != null ? catalog : Objects.requireNonNull(config.sharedAssets());
                var executor = pool != null ? pool : Objects.requireNonNull(config.renderExecutor());
                var lifetime = new MultiSessionLifetime(host, shared);
                try {
                    configure.accept(lifetime);
                    multi.setSessionHandler((tabHost, surface) -> {
                        var session = OrutoSession.create(tabHost, config, env, true, shared, executor, lifetime)
                                .mount(surface, _ -> org.glavo.oruto.core.widgets.BoxWidget.create());
                        lifetime.notifySessionCreated(session.context());
                        return session;
                    });
                    host.eventLoop().runLoop();
                } finally {
                    lifetime.close();
                }
            }
            return;
        }

        boolean interactive = !config.smoke() && config.previewOutput() == null;
        try (var session = OrutoSession.create(host, config, env, interactive,
                config.sharedAssets(), config.renderExecutor())) {
            var lifetime = session.context().lifetime();
            configure.accept(lifetime);
            if (lifetime instanceof SingleViewLifetime single) {
                @Nullable var builder = single.pendingRootBuilder();
                if (builder != null) {
                    session.mount(null, builder);
                } else if (session.primaryWindow() == null) {
                    session.mount(null, _ -> org.glavo.oruto.core.widgets.BoxWidget.create());
                }
            }
            @Nullable var primary = session.primaryWindow();
            if (primary != null && primary.isOpen()) {
                primary.surface().setVisible(true);
            }
            if (!host.eventLoop().isPlatformThread()) {
                throw new IllegalStateException("Expected platform thread");
            }
            if (config.smoke()) {
                session.commitAll();
                if (config.onSmoke() != null) config.onSmoke().accept(session.context());
                session.commitAll();
                if (primary != null && primary.isOpen()) {
                    assertHealthy(primary.session());
                    primary.session().runOnPresentBarrier(() -> {});
                }
                return;
            }
            @Nullable Path preview = config.previewOutput();
            if (preview != null && primary != null && primary.isOpen()) {
                session.commitAll();
                session.commitAll();
                assertHealthy(primary.session());
                writePreviewPNG(primary.surface(), primary.session(), session.context().assets(), preview);
                return;
            }
            host.eventLoop().runLoop();
        }
    }

    /// Applies the same provider selection and option precedence to both launch styles.
    private static PlatformHost createHost(AppLaunchConfig config, HostEnvironmentInfo env, boolean multiSession) {
        @Nullable var selector = config.platformSelector();
        var providers = ServiceLoader.load(PlatformHostProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .toList();
        String platform = multiSession && config.platform().equals("auto") ? "web" : config.platform();
        var provider = selector == null ? selectPlatform(platform, providers)
                : selector.select(providers.stream().filter(PlatformHostProvider::isAvailable)
                        .sorted(Comparator.comparingInt(PlatformHostProvider::priority).reversed()).toList(), env);
        var settings = new HashMap<>(config.platformOptions());
        if (provider.kind() == PlatformHostKind.WEB) {
            settings.putAll(config.webOptions());
            if (multiSession) settings.putIfAbsent("web.sessionMode", "per_tab_isolated");
        }
        return provider.create(Map.copyOf(settings));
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

    /// Selects the optimal platform host provider matching {@code requestedPlatform} (supports {@code "auto"} and {@code "native-only"}).
    public static PlatformHostProvider selectPlatform(String requestedPlatform, List<PlatformHostProvider> providers) {
        String id = Objects.requireNonNull(requestedPlatform, "requestedPlatform").toLowerCase(Locale.ROOT);
        boolean auto = id.equals("auto");
        boolean nativeOnly = id.equals("native-only");
        var available = providers.stream()
                .filter(p -> auto || (nativeOnly ? p.kind() == PlatformHostKind.NATIVE : p.id().equals(id)))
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
    public static @Nullable GPUBackend selectGPU(String requestedBackend, boolean nativeSurface) {
        String backend = Objects.requireNonNull(requestedBackend, "requestedBackend").toLowerCase(Locale.ROOT);
        var chain = selectGPUChain(backend, null, nativeSurface ? NativeSurfaceKind.UNKNOWN : null,
                HostEnvironmentInfo.current(), true);
        return chain.isEmpty() ? null : chain.getFirst();
    }

    /// Selects compatible factories in presentation order. An empty list requests software rendering.
    public static @Unmodifiable List<GPUBackend> selectGPUChain(AppLaunchConfig config, @Nullable NativeSurfaceKind kind,
                                                           HostEnvironmentInfo env) {
        return selectGPUChain(config.backend(), config.gpuSelector(), kind, env, false);
    }

    /// Preserves single-backend selection without creating unused fallback factories.
    private static @Unmodifiable List<GPUBackend> selectGPUChain(String backend, @Nullable GPUSelector selector,
                                                            @Nullable NativeSurfaceKind kind, HostEnvironmentInfo env,
                                                            boolean firstOnly) {
        if (backend.equals("cpu")) return List.of();
        boolean auto = backend.equals("auto") || backend.equals("hybrid") || selector != null;
        if (ServiceLoader.load(GPUSceneRendererProvider.class).findFirst().isEmpty()) {
            if (!auto) {
                throw new IllegalStateException(
                        "No GPU scene renderer module (oruto-render-gpu) on module path");
            }
            return List.of();
        }
        if (kind != null) {
            String os = env.osName().toLowerCase(Locale.ROOT);
            var providers = ServiceLoader.load(GPUBackendProvider.class).stream()
                    .map(ServiceLoader.Provider::get)
                    .filter(p -> auto || matchesBackend(p.id(), backend))
                    .filter(p -> p.isAvailable(kind))
                    .sorted(Comparator.comparingInt(GPUBackendProvider::priority).reversed()
                            .thenComparingInt(p -> osBackendRank(p.id(), os)))
                    .toList();
            if (selector != null) {
                var owners = new LinkedHashMap<GPUAdapterInfo, GPUBackendProvider>();
                for (var provider : providers) {
                    for (var adapter : provider.enumerateAdapters(kind)) owners.putIfAbsent(adapter, provider);
                }
                return selector.select(List.copyOf(owners.keySet()), kind, env).stream().map(adapter -> {
                    @Nullable var provider = owners.get(adapter);
                    if (provider == null) throw new IllegalArgumentException("Unknown GPU adapter: " + adapter);
                    return provider.create(adapter.adapterIndex());
                }).toList();
            }
            if (auto && !firstOnly) return providers.stream().map(GPUBackendProvider::create).toList();
            if (!providers.isEmpty()) return List.of(providers.getFirst().create());
        }
        if (!auto) throw new IllegalStateException("Unavailable renderer backend: " + backend);
        return List.of();
    }

    /// Writes the latest committed scene (or software surface frame) to disk as a PNG file.
    public static void writePreviewPNG(WindowSurface surface, WindowHostSession session,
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
            var renderer = ServiceLoader.load(SoftwareRendererProvider.class).findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "No software scene renderer module (oruto-render-cpu) on module path"));
            var resources = assets.renderResources(id -> AppRenderResources.image(session, id));
            renderer.renderToBuffer(scene, resources, segment, w, h, stride);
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

    /// Opens and mounts a window on the caller's platform thread without entering the event loop.
    public static OrutoSession attach(PlatformHost host, AppLaunchConfig config, Function<AppContext, Widget> rootBuilder) {
        return attachWindowless(host, config).mount(null, rootBuilder);
    }

    /// Attaches an isolated context without creating a window or driving the host.
    public static OrutoSession attachWindowless(PlatformHost host, AppLaunchConfig config) {
        return OrutoSession.create(host, config, HostEnvironmentInfo.current(), true,
                config.sharedAssets(), config.renderExecutor());
    }

    /// Transfers a pre-created window to an externally driven session.
    public static OrutoSession attachAdopted(PlatformHost host, WindowSurface existingSurface, AppLaunchConfig config,
                                             Function<AppContext, Widget> rootBuilder) {
        Objects.requireNonNull(existingSurface);
        return attachWindowless(host, config).mount(existingSurface, rootBuilder);
    }

    /// Runs an isolated application per client, sharing one catalog and bounded render pool by default.
    /// The server must finish all client sessions before returning from its event loop.
    public static void runMultiSessionWithHost(PlatformHost serverHost, AppLaunchConfig config,
                                                Function<AppContext, Widget> rootBuilder) throws IOException {
        @Nullable var sessions = serverHost.queryCapability(MultiSessionHostCapability.class);
        if (sessions == null) throw new UnsupportedOperationException("Host lacks MultiSessionHostCapability");
        Objects.requireNonNull(rootBuilder);
        var env = HostEnvironmentInfo.current();
        try (@Nullable var catalog = config.sharedAssets() == null
                     ? new SharedAppAssets(serverHost.queryCapability(SystemFontProvider.class), OrutoSession.codecs(config))
                     : null;
             @Nullable var pool = config.renderExecutor() == null
                     ? RenderExecutor.sharedPool(Math.max(2, Runtime.getRuntime().availableProcessors())) : null) {
            var shared = catalog != null ? catalog : Objects.requireNonNull(config.sharedAssets());
            var executor = pool != null ? pool : Objects.requireNonNull(config.renderExecutor());
            sessions.setSessionHandler((host, surface) ->
                    OrutoSession.create(host, config, env, true, shared, executor).mount(surface, rootBuilder));
            serverHost.eventLoop().runLoop();
        }
    }

    /// Core lifecycle driver shared by interactive, smoke, preview, and headless test launches.
    private static void runInternal(PlatformHost host, AppLaunchConfig config,
                                    Function<AppContext, Widget> rootBuilder,
                                    @Nullable Consumer<AppContext> driver,
                                    HostEnvironmentInfo env) throws IOException {
        boolean interactive = driver == null && !config.smoke() && config.previewOutput() == null;
        try (var session = OrutoSession.create(host, config, env, interactive,
                config.sharedAssets(), config.renderExecutor()).mount(null, rootBuilder)) {
            var context = session.context();
            var primary = context.primaryWindow();
            var assets = context.assets();
            var windows = session.windows();
            if (driver != null) {
                primary.session().commit();
                driver.accept(context);
                session.commitAll();
                for (var window : List.copyOf(windows.windows().peek())) {
                    if (window.isOpen()) assertHealthy(window.session());
                }
                @Nullable Path preview = config.previewOutput();
                if (preview != null) {
                    writePreviewPNG(primary.surface(), primary.session(), assets, preview);
                }
                return;
            }

            if (config.smoke()) {
                primary.session().commit();
                if (config.onSmoke() != null) config.onSmoke().accept(context);
                primary.session().commit();
                assertHealthy(primary.session());
                primary.session().runOnPresentBarrier(() -> {});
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
                writePreviewPNG(primary.surface(), primary.session(), assets, preview);
                return;
            }

            primary.surface().setVisible(true);
            host.eventLoop().runLoop();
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
    static int osBackendRank(String providerId, String os) {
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
