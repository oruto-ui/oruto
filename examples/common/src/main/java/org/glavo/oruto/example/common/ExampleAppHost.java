package org.glavo.oruto.example.common;

import org.glavo.oruto.app.AppAssets;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.gpu.GpuHal;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.TitlebarMode;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.glavo.oruto.widgets.theme.Themes;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.concurrent.Executors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Standard window bootstrapper shared by standalone Oruto example applications, delegating core discovery,
/// asset management, presentation, and PNG export to `:oruto-app`.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ExampleAppHost {
    /// Mounted root widget paired with lifecycle and smoke hooks.
    @NotNullByDefault
    public record MountedApp(Widget root, Runnable onClose, @Nullable Runnable onSmoke) {}

    /// Factory building one example's root widget against an initialized session context.
    @FunctionalInterface
    public interface AppBuilder {
        /// Builds and binds the application tree for the given context.
        MountedApp create(ExampleAppContext context);
    }

    /// Utility container only.
    private ExampleAppHost() {}

    /// Runs the application using platform discovery, headless mode, smoke checks, or PNG preview export.
    public static void run(ExampleLaunchOptions options, WindowDescriptor descriptor, AppBuilder builder)
            throws IOException {
        if (options.platform().equals("headless")) {
            try (var host = new VirtualOutputHost()) {
                runWithHost(host, options, descriptor, builder);
            }
            return;
        }
        var providers = ServiceLoader.load(PlatformHostProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .toList();
        var provider = OrutoApp.selectPlatform(options.platform(), providers);
        var settings = provider.kind() == PlatformHostKind.WEB ? options.webOptions() : Map.<String, String>of();
        try (var host = provider.create(settings)) {
            runWithHost(host, options, descriptor, builder);
        }
    }

    /// Runs the application on a caller-supplied host, enabling direct headless unit testing.
    public static void runWithHost(PlatformHost host, ExampleLaunchOptions options,
                                   WindowDescriptor descriptor, AppBuilder builder) throws IOException {
        var tracker = new ResourceLifecycleTracker();
        try (var appAssets = new AppAssets(tracker, host.queryCapability(SystemFontProvider.class));
             var fonts = new ExampleFonts(appAssets, false);
             var images = new ExampleImageRegistry(appAssets);
             var jobs = Executors.newVirtualThreadPerTaskExecutor()) {
            var window = host.createWindow(descriptor);
            @Nullable var titlebar = window.queryCapability(TitlebarCapability.class);
            if (titlebar != null) titlebar.setTitlebarMode(TitlebarMode.MERGED);

            boolean forceCpu = options.preview() != null || options.smoke();
            boolean nativeHandle = window.queryCapability(NativeHandleCapability.class) != null;
            @Nullable GpuHal hal = forceCpu ? null : OrutoApp.selectGpu(options.backend(), nativeHandle);
            boolean interactive = !options.smoke() && options.preview() == null;
            var mode = host.name().equals("web")
                    ? RenderThreadingMode.DEDICATED_RENDER_THREAD : RenderThreadingMode.INLINE;

            var theme = Signal.of(Themes.light());
            var followSystem = Signal.of(options.theme().equals("system"));
            var followSystemLocale = Signal.of(options.locale() == null || options.locale().equalsIgnoreCase("system"));
            var initialLocale = ExampleLocales.resolveTag(options.locale());
            var locale = Signal.of(initialLocale);
            var runtime = new UiRuntime();

            try (var presenter = new ExamplePresenter(window, appAssets.renderResources(), hal);
                 var session = new WindowHostSession(host, window, runtime, presenter, tracker, mode)) {
                presenter.attach(session);
                var context = new ExampleAppContext(host, window, session, fonts, images,
                        tracker, jobs, theme, followSystem, locale, followSystemLocale, interactive, presenter, hal);
                applyInitialTheme(context, options.theme());
                session.setAppearanceListener(appearance -> applySystemAppearance(context, appearance));
                session.setCloseHandler(host.eventLoop()::requestExit);
                session.setBackgroundColor(theme.peek().palette().canvas());

                var app = builder.create(context);
                try {
                    var env = Environment.empty()
                            .with(Theme.KEY, Theme.dynamic(theme))
                            .with(TextWidget.FONTS, fonts.chain(initialLocale))
                            .with(Environment.FONT_MANAGER, fonts.manager())
                            .with(Environment.LOCALE, initialLocale)
                            .with(Environment.TEXT_DIRECTION, ExampleLocales.textDirectionFor(initialLocale))
                            .with(Environment.WRITING_MODE, ExampleLocales.writingModeFor(initialLocale))
                            .with(Environment.HIGH_CONTRAST,
                                    theme.peek().appearance() == ThemeAppearance.HIGH_CONTRAST);

                    session.mount(app.root(), env);
                    var focused = new boolean[]{session.isWindowFocused()};
                    app.root().mountScope().effect(() -> {
                        boolean active = app.root().environment().get(Environment.WINDOW_FOCUSED);
                        if (active && !focused[0]) {
                            session.runtime().scheduleAfterCommit(context::refreshSystemLocale);
                        }
                        focused[0] = active;
                    });
                    var appliedLocale = new Locale[]{initialLocale};
                    app.root().mountScope().effect(() -> {
                        var next = locale.get();
                        if (next.equals(appliedLocale[0])) return;
                        appliedLocale[0] = next;
                        session.runtime().scheduleAfterCommit(() -> {
                            if (!app.root().isMounted()) return;
                            session.setLocale(next, ExampleLocales.textDirectionFor(next),
                                    ExampleLocales.writingModeFor(next), fonts.chain(next));
                        });
                    });
                    var lastCanvas = new Color[]{theme.peek().palette().canvas()};
                    app.root().mountScope().effect(() -> {
                        var next = theme.get().palette().canvas();
                        if (!next.equals(lastCanvas[0])) {
                            lastCanvas[0] = next;
                            session.runtime().scheduleAfterCommit(() -> session.setBackgroundColor(next));
                        }
                    });

                    if (options.smoke()) {
                        System.out.println("Automatic language " + locale.peek().toLanguageTag());
                        session.commit();
                        if (app.onSmoke() != null) app.onSmoke().run();
                        session.commit();
                        if (session.runtime().lastFailure() != null) {
                            throw new IllegalStateException("Example smoke failed", session.runtime().lastFailure());
                        }
                        if (session.presentedCommitVersion() == 0) {
                            throw new IllegalStateException("Example smoke did not present a frame");
                        }
                        return;
                    }

                    if (options.preview() != null) {
                        session.commit();
                        session.commit();
                        if (session.runtime().lastFailure() != null) {
                            throw new IllegalStateException("Preview render failed", session.runtime().lastFailure());
                        }
                        writeScenePng(window, session, fonts, images, options.preview());
                        return;
                    }

                    window.setVisible(true);
                    host.eventLoop().runLoop();
                } finally {
                    app.onClose().run();
                }
            }
        }
    }

    /// Applies the `--theme` override or follows OS color-scheme preferences.
    private static void applyInitialTheme(ExampleAppContext context, String preference) {
        switch (preference) {
            case "light" -> context.setThemeAppearance(ThemeAppearance.LIGHT);
            case "dark" -> context.setThemeAppearance(ThemeAppearance.DARK);
            case "high-contrast" -> context.setThemeAppearance(ThemeAppearance.HIGH_CONTRAST);
            default -> applySystemAppearance(context, context.session().systemAppearance());
        }
    }

    /// Synchronizes OS appearance updates when follow-system mode is active.
    private static void applySystemAppearance(ExampleAppContext context, SystemAppearance appearance) {
        if (!context.followSystem().peek()) return;
        var next = appearance.highContrast() ? ThemeAppearance.HIGH_CONTRAST
                : appearance.colorScheme() == ColorScheme.DARK
                ? ThemeAppearance.DARK : ThemeAppearance.LIGHT;
        context.theme().set(context.theme().peek().withAppearance(next));
    }

    /// Writes the latest committed scene to disk as a PNG via {@link OrutoApp#writePreviewPng}.
    static void writeScenePng(WindowSurface window, WindowHostSession session, ExampleFonts fonts,
                              ExampleImageRegistry images, Path path) throws IOException {
        OrutoApp.writePreviewPng(window, session, fonts.assets(), path);
    }
}
