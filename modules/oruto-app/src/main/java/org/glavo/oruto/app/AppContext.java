package org.glavo.oruto.app;

import java.util.function.BooleanSupplier;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.core.style.TransitionSpec;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.gpu.GpuHal;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.RemoteGpuCapability;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ToastController;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.glavo.oruto.widgets.theme.Themes;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Per-application runtime handle injected via {@link #CURRENT} into every managed window.
@NotNullByDefault
@SuppressWarnings("exports")
public final class AppContext {
    /// Environment binding exposing the owning {@link AppContext} to mounted widgets.
    public static final EnvironmentKey<@Nullable AppContext> CURRENT = EnvironmentKey.of(() -> null);

    /// Owning platform host.
    private final PlatformHost platformHost;
    /// Shared resource lifecycle tracker surviving secondary window closures.
    private final ResourceLifecycleTracker resourceTracker;
    /// Multi-window manager coordinating top-level windows.
    private final WindowManager windows;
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
    private @Unmodifiable List<GpuHal> gpuCandidates = List.of();
    /// Presenter selected when a windowless session acquires a primary surface.
    private final Signal<@Nullable AppPresenter> primaryPresenter = Signal.of(null);
    /// GPU atlas budget applied to presenters opened for secondary windows.
    private final long atlasBudgetBytes;
    /// Reactive active renderer label exposed by the primary window's presenter.
    private final Signal<String> activeBackendLabel = Signal.of("CPU");
    /// Reactive effect scope keeping theme/locale/window backgrounds synchronized with zero polling.
    private final EffectScope scope = new EffectScope();
    /// Whether system display-locale updates should be applied automatically.
    private boolean followSystemLocale;
    /// Prevents redundant theme-mode updates while resolving system appearance.
    private boolean syncingTheme;
    /// Tracks whether {@link #close()} has already run.
    private boolean closed;

    /// Constructs the runtime context for one {@link OrutoApp} invocation.
    AppContext(PlatformHost platformHost,
               ResourceLifecycleTracker resourceTracker,
               WindowManager windows,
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
        bindReactiveSynchronizers();
    }

    /// Follows the primary backend even for subscribers created before the first window.
    void bindPrimary(@Nullable AppPresenter presenter) {
        gpuCandidates = presenter == null ? List.of() : presenter.gpuCandidates();
        primaryPresenter.set(presenter);
    }

    /// Subscribes purely reactive, zero-idle-wakeup synchronizers for theme mode, canvas colors, and locale.
    private void bindReactiveSynchronizers() {
        scope.effect(() -> {
            @Nullable var presenter = primaryPresenter.get();
            activeBackendLabel.set(presenter == null ? "CPU" : presenter.activeBackendLabel().get());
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

    /// Returns the shared toast controller.
    public ToastController toasts() {
        return toasts;
    }

    /// Returns the Java 25 virtual-thread executor for background work.
    public ExecutorService backgroundExecutor() {
        return backgroundExecutor;
    }

    /// Runs {@code task} immediately on the platform thread or posts it to the host event loop.
    public void runOnUi(Runnable task) {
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
        runOnUi(() -> {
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

    /// Returns the reactive human-readable label of the primary window's active rendering backend.
    public ReadableSignal<String> activeBackendLabel() {
        return activeBackendLabel;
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

    /// Resolves the target theme honoring OLED true-black and e-paper adaptations when enabled.
    private Theme resolveTheme(Theme current, ThemeAppearance target) {
        if (adaptThemeToDisplayMedium) {
            if (displayMedium == DisplayMedium.E_PAPER) {
                var epaper = Themes.ePaper();
                return epaper.withDensity(current.density()).withSkins(current.skins());
            }
            if (displayMedium == DisplayMedium.OLED && target == ThemeAppearance.DARK) {
                var oled = Themes.darkOled();
                return oled.withDensity(current.density()).withSkins(current.skins());
            }
        }
        if (displayMedium != DisplayMedium.E_PAPER
                && current.palette().equals(Themes.ePaper().palette())
                && current.motion() == org.glavo.oruto.widgets.theme.ThemeMotion.REDUCED) {
            Theme preset = switch (target) {
                case LIGHT -> Themes.light();
                case DARK -> Themes.dark();
                case HIGH_CONTRAST -> Themes.highContrast();
            };
            return preset.withDensity(current.density()).withSkins(current.skins());
        }
        return current.withAppearance(target);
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

    /// Synchronizes canvas clear colors and high-contrast environment state across all open windows.
    private void syncThemeToWindows(Theme next) {
        var canvas = next.palette().canvas();
        boolean highContrast = next.appearance() == ThemeAppearance.HIGH_CONTRAST;
        for (var window : windows.windows().peek()) {
            if (window.isOpen()) window.session().setBackgroundColor(canvas);
        }
        if (windows.baseEnvironment().get(Environment.HIGH_CONTRAST) != highContrast) {
            windows.updateBaseEnvironment(env -> env.with(Environment.HIGH_CONTRAST, highContrast));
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
                    var selected = surface.queryCapability(NativeHandleCapability.class) != null
                            ? gpuCandidates : List.<GpuHal>of();
                    @Nullable RemoteGpuCapability remote = surface.queryCapability(RemoteGpuCapability.class);
                    var presenter = new AppPresenter(surface, assets, remote, atlasBudgetBytes, selected);
                    holder[0] = presenter;
                    return presenter;
                })
                .onWindowCreated(managed -> {
                    @Nullable var presenter = holder[0];
                    if (presenter != null) presenter.attach(managed.session());
                });
        if (key != null) spec.key(key);
        return spec;
    }

    /// Disposes reactive synchronizers and shuts down the background virtual-thread executor.
    void close() {
        if (closed) return;
        closed = true;
        try {
            scope.close();
        } finally {
            backgroundExecutor.close();
        }
    }
}
