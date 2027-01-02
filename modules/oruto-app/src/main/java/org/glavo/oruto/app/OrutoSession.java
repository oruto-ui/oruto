package org.glavo.oruto.app;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.core.host.RenderExecutor;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.host.MultiSessionHostCapability;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.RemoteGPUCapability;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.Themes;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// An application context driven by the host's platform thread. The caller owns the host,
/// any supplied shared assets and the render executor.
@NotNullByDefault
public final class OrutoSession implements AutoCloseable {
    /// Immutable launch settings.
    private final AppLaunchConfig config;
    /// Platform information used for adapter selection.
    private final HostEnvironmentInfo environment;
    /// Reactive state and session-local resources.
    private final AppContext context;
    /// Prevents reentrant teardown.
    private boolean closed;

    /// Reports whether {@code host} represents a single-view embedded/mobile/Wasm/mirror platform host.
    static boolean isSingleViewHost(PlatformHost host) {
        if (host.queryCapability(MultiSessionHostCapability.class) != null) return false;
        String name = host.name();
        return "android".equals(name) || "wasm".equals(name) || "kms".equals(name)
                || "tui".equals(name) || "swing".equals(name) || "web".equals(name);
    }

    /// Creates an isolated context without entering the host event loop.
    static OrutoSession create(PlatformHost host, AppLaunchConfig config, HostEnvironmentInfo environment,
                               boolean interactive, @Nullable SharedAppAssets shared, @Nullable RenderExecutor executor) {
        return create(host, config, environment, interactive, shared, executor, null);
    }

    /// Creates an isolated context with an optional parent {@link MultiSessionLifetime}.
    static OrutoSession create(PlatformHost host, AppLaunchConfig config, HostEnvironmentInfo environment,
                               boolean interactive, @Nullable SharedAppAssets shared, @Nullable RenderExecutor executor,
                               @Nullable AppLifetime lifetimeOverride) {
        checkThread(host);
        var tracker = new ResourceLifecycleTracker();
        try {
            var assets = shared == null
                    ? new AppAssets(tracker, host.queryCapability(SystemFontProvider.class), codecs(config))
                    : AppAssets.derived(tracker, shared);
            try {
                if (executor == null) {
                    executor = "web".equals(host.name()) ? RenderExecutor.dedicatedThread() : RenderExecutor.inline();
                }
                WindowClosePolicy effectiveClosePolicy = isSingleViewHost(host) && "web".equals(host.name())
                        ? WindowClosePolicy.MANUAL
                        : config.closePolicy();
                var windows = new WindowManager(host, tracker,
                        surface -> new AppPresenter(surface, assets, null, null, config.atlasBudgetBytes()), executor)
                        .controllerPolicy(config.controllerPolicy()).closePolicy(effectiveClosePolicy);
                try {
                    AppLifetime lifetime;
                    if (lifetimeOverride != null) {
                        lifetime = lifetimeOverride;
                    } else if (isSingleViewHost(host)) {
                        AppLifecycleState initialState = "web".equals(host.name())
                                ? AppLifecycleState.BACKGROUND
                                : AppLifecycleState.ACTIVE;
                        lifetime = new SingleViewLifetime(host, windows, initialState);
                    } else {
                        lifetime = new DesktopLifetime(host, windows);
                    }
                    return new OrutoSession(config, environment, host, tracker, assets, windows, lifetime, interactive);
                } catch (RuntimeException | Error failure) {
                    try (windows) { throw failure; }
                }
            } catch (RuntimeException | Error failure) {
                try (assets) { throw failure; }
            }
        } catch (RuntimeException | Error failure) {
            shutdown(config);
            throw failure;
        }
    }

    /// Builds the configured registry once per private or shared catalog.
    static ImageCodecRegistry codecs(AppLaunchConfig config) {
        @Nullable var configure = config.imageCodecConfigurer();
        return configure == null ? ImageCodecRegistry.createDefault() : ImageCodecRegistry.createDefault(configure);
    }

    /// Installs the environment before any root builder can open further windows.
    private OrutoSession(AppLaunchConfig config, HostEnvironmentInfo environment, PlatformHost host,
                         ResourceLifecycleTracker tracker, AppAssets assets, WindowManager windows,
                         AppLifetime lifetime, boolean interactive) {
        this.config = config;
        this.environment = environment;
        var theme = Signal.of(switch (config.themeMode()) {
            case DARK -> Themes.dark();
            case HIGH_CONTRAST -> Themes.highContrast();
            default -> Themes.light();
        });
        var locale = Objects.requireNonNullElseGet(config.initialLocale(), () -> Locale.getDefault(Locale.Category.DISPLAY));
        var base = Theme.dynamic(theme).environment()
                .with(TextWidget.FONTS, assets.fontChain(locale))
                .with(Environment.FONT_MANAGER, assets.fontManager())
                .with(Environment.LOCALE, locale)
                .with(Environment.TEXT_DIRECTION, config.textDirectionResolver().apply(locale))
                .with(Environment.WRITING_MODE, config.writingModeResolver().apply(locale))
                .with(Environment.HIGH_CONTRAST, theme.peek().appearance() == ThemeAppearance.HIGH_CONTRAST);
        context = new AppContext(host, tracker, windows, lifetime, assets, theme, Signal.of(config.themeMode()), Signal.of(locale),
                config.followSystemLocale(), config.writingModeResolver(), config.textDirectionResolver(),
                interactive, config.adaptThemeToDisplayMedium(), config.atlasBudgetBytes());
        if (lifetime instanceof SingleViewLifetime single) {
            single.bindContext(context);
        }
        windows.baseEnvironment(base
                .with(AppContext.CURRENT, context)
                .with(org.glavo.oruto.core.task.TaskDispatchers.KEY, context.taskDispatchers()));
    }

    /// Returns the isolated application context.
    public AppContext context() { return context; }

    /// Returns the manager for this session only.
    public WindowManager windows() { return context.windows(); }

    /// Returns the live primary window, if present.
    public @Nullable ManagedWindow primaryWindow() { return windows().primaryWindow(); }

    /// Opens a managed window inheriting the session environment.
    public ManagedWindow openWindow(WindowSpec spec) {
        checkOpen();
        return windows().open(spec);
    }

    /// Takes ownership of a host-created surface. The first adopted window becomes primary.
    public ManagedWindow adoptWindow(WindowSurface surface, WindowDescriptor descriptor,
                                     Function<AppContext, Widget> rootBuilder) {
        return adoptWindow(surface, descriptor, rootBuilder, null);
    }

    /// Adopts a surface with a borrowed presentation policy, or the session default when null.
    public ManagedWindow adoptWindow(WindowSurface surface, WindowDescriptor descriptor,
                                     Function<AppContext, Widget> rootBuilder, @Nullable RenderExecutor executor) {
        checkOpen();
        return windows().adopt(surface, applicationWindow(descriptor, rootBuilder).renderExecutor(executor));
    }

    /// Mounts the initial window and rolls back all session resources on failure.
    OrutoSession mount(@Nullable WindowSurface existing, Function<AppContext, Widget> rootBuilder) {
        try {
            var descriptor = config.windowDescriptor();
            ManagedWindow managed = existing == null
                    ? openWindow(applicationWindow(descriptor, rootBuilder))
                    : adoptWindow(existing, descriptor, rootBuilder);
            if (context.lifetime() instanceof SingleViewLifetime single) {
                single.recordMountedRoot(managed.runtime().root());
            }
            return this;
        } catch (RuntimeException | Error failure) {
            try (this) { throw failure; }
        }
    }

    /// Shares presentation setup between newly created and externally supplied surfaces.
    private WindowSpec applicationWindow(WindowDescriptor descriptor, Function<AppContext, Widget> rootBuilder) {
        var holder = new @Nullable AppPresenter[1];
        return WindowSpec.of(descriptor, managed -> rootBuilder.apply(context))
                .background(context.theme().peek().palette().canvas())
                .presenterFactory(surface -> {
                    @Nullable var titlebar = surface.queryCapability(TitlebarCapability.class);
                    if (titlebar != null) titlebar.setTitlebarMode(config.titlebarMode());
                    @Nullable var handles = surface.queryCapability(NativeHandleCapability.class);
                    var remoteCap = surface.queryCapability(RemoteGPUCapability.class);
                    var hybridPolicy = config.hybridPresentation();
                    AppPresenter presenter;
                    if (hybridPolicy != HybridPresentationPolicy.DISABLED && remoteCap == null) {
                        var surfaceKind = handles == null ? null : handles.nativeSurfaceKind();
                        presenter = new AppPresenter(surface, context.assets(), config.atlasBudgetBytes(),
                                hybridPolicy, () -> context.isInteractive()
                                        ? OrutoApp.selectGPUChain(config, surfaceKind, environment) : List.of());
                    } else {
                        var selected = context.isInteractive() ? OrutoApp.selectGPUChain(config,
                                handles == null ? null : handles.nativeSurfaceKind(), environment) : List.<GPUBackend>of();
                        presenter = new AppPresenter(surface, context.assets(),
                                remoteCap, config.atlasBudgetBytes(), selected);
                    }
                    holder[0] = presenter;
                    return presenter;
                })
                .onWindowCreated(managed -> {
                    var session = managed.session();
                    var presenter = Objects.requireNonNull(holder[0]);
                    presenter.attach(session);
                    context.registerWindowPresenter(managed, presenter);
                    session.addCloseListener(() -> context.unregisterWindowPresenter(managed));
                    session.setDisplayOverrides(config.displayMedium(), config.subpixelLayoutOverride());
                    if (managed.isPrimary()) {
                        context.bindPrimary(presenter);
                        session.addCloseListener(() -> context.bindPrimary(null));
                        context.onDisplayMediumChanged(session.displayMedium());
                        session.addDisplayMediumListener(context::onDisplayMediumChanged);
                        context.onSystemAppearanceChanged(session.systemAppearance());
                    }
                    session.addAppearanceListener(context::onSystemAppearanceChanged);
                    var focused = new boolean[]{session.isWindowFocused()};
                    session.addFocusListener(active -> {
                        if (active && !focused[0]) context.refreshSystemLocale();
                        focused[0] = active;
                    });
                });
    }

    /// Commits a snapshot of live windows, skipping any closed by an earlier commit.
    public void commitAll() {
        checkOpen();
        for (var window : windows().windows().peek()) {
            if (window.isOpen()) window.session().commit();
        }
    }

    /// Enforces host thread affinity before resource acquisition and release.
    private static void checkThread(PlatformHost host) {
        if (!host.eventLoop().isPlatformThread()) throw new IllegalStateException("Expected platform thread");
    }

    /// Guards operations that can mount or mutate a window.
    private void checkOpen() {
        checkThread(context.platformHost());
        if (closed) throw new IllegalStateException("Session is closed");
    }

    /// Runs the per-context shutdown hook after cleanup, including failed startup.
    private static void shutdown(AppLaunchConfig config) {
        @Nullable var hook = config.onShutdown();
        if (hook != null) hook.run();
    }

    /// Stops reactive work, drains windows and releases local assets exactly once on the platform thread.
    @Override
    public void close() {
        checkThread(context.platformHost());
        if (closed) return;
        closed = true;
        var assets = context.assets();
        var windows = windows();
        try (assets; windows) {
            context.close();
        } finally {
            shutdown(config);
        }
    }
}
