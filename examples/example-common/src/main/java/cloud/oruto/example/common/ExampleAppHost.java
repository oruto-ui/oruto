package cloud.oruto.example.common;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.host.RenderThreadingMode;
import cloud.oruto.core.host.VirtualOutputHost;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.image.AlphaMode;
import cloud.oruto.image.EncodeOptions;
import cloud.oruto.image.ImageCodecRegistry;
import cloud.oruto.image.ImageFormat;
import cloud.oruto.image.PixelBuffer;
import cloud.oruto.image.PixelFormat;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import cloud.oruto.render.cpu.CpuRenderTarget;
import cloud.oruto.render.cpu.CpuRenderer;
import cloud.oruto.spi.font.SystemFontProvider;
import cloud.oruto.spi.gpu.GpuHal;
import cloud.oruto.spi.gpu.GpuHalProvider;
import cloud.oruto.spi.host.ColorScheme;
import cloud.oruto.spi.host.PlatformHost;
import cloud.oruto.spi.host.PlatformHostKind;
import cloud.oruto.spi.host.PlatformHostProvider;
import cloud.oruto.spi.host.SystemAppearance;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.NativeHandleCapability;
import cloud.oruto.spi.surface.SoftwarePresentCapability;
import cloud.oruto.spi.surface.TitlebarCapability;
import cloud.oruto.spi.surface.TitlebarMode;
import cloud.oruto.spi.surface.WindowSurface;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.ThemeAppearance;
import cloud.oruto.widgets.theme.Themes;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.Executors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Standard window bootstrapper shared by standalone Oruto example applications.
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
        var provider = ExampleLaunchOptions.selectPlatform(options.platform(), providers);
        var settings = provider.kind() == PlatformHostKind.WEB ? options.webOptions() : Map.<String, String>of();
        try (var host = provider.create(settings)) {
            runWithHost(host, options, descriptor, builder);
        }
    }

    /// Runs the application on a caller-supplied host, enabling direct headless unit testing.
    public static void runWithHost(PlatformHost host, ExampleLaunchOptions options,
                                   WindowDescriptor descriptor, AppBuilder builder) throws IOException {
        var tracker = new ResourceLifecycleTracker();
        try (var fonts = new ExampleFonts(tracker, host.queryCapability(SystemFontProvider.class));
             var images = new ExampleImageRegistry(tracker);
             var jobs = Executors.newVirtualThreadPerTaskExecutor()) {
            var window = host.createWindow(descriptor);
            @Nullable var titlebar = window.queryCapability(TitlebarCapability.class);
            if (titlebar != null) titlebar.setTitlebarMode(TitlebarMode.MERGED);

            boolean forceCpu = options.preview() != null || options.smoke();
            boolean nativeHandle = window.queryCapability(NativeHandleCapability.class) != null;
            @Nullable GpuHal hal = forceCpu ? null : selectGpu(options.backend(), nativeHandle);
            boolean interactive = !options.smoke() && options.preview() == null;
            var mode = host.name().equals("web")
                    ? RenderThreadingMode.DEDICATED_RENDER_THREAD : RenderThreadingMode.INLINE;

            var theme = Signal.of(Themes.light());
            var followSystem = Signal.of(options.theme().equals("system"));
            var followSystemLocale = Signal.of(options.locale() == null || options.locale().equalsIgnoreCase("system"));
            var initialLocale = ExampleLocales.resolveTag(options.locale());
            var locale = Signal.of(initialLocale);
            var runtime = new UiRuntime();

            try (var presenter = new ExamplePresenter(window, fonts.resources(images), hal);
                 var session = new WindowHostSession(host, window, runtime, presenter, tracker, mode)) {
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

    /// Selects a GPU HAL only when the surface exposes a native swapchain handle.
    private static @Nullable GpuHal selectGpu(String backend, boolean nativeSurface) {
        if (backend.equals("cpu")) return null;
        boolean auto = backend.equals("auto");
        if (nativeSurface) {
            var provider = ServiceLoader.load(GpuHalProvider.class).stream()
                    .map(ServiceLoader.Provider::get)
                    .filter(p -> auto || p.id().equals(backend))
                    .filter(GpuHalProvider::isAvailable)
                    .max(Comparator.comparingInt(GpuHalProvider::priority));
            if (provider.isPresent()) return provider.get().create();
        }
        if (!auto) throw new IllegalStateException("Unavailable renderer backend: " + backend);
        return null;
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

    /// Writes the latest committed scene to disk as a PNG, rasterizing offscreen to avoid GPU/CPU swapchain conflicts.
    static void writeScenePng(WindowSurface window, WindowHostSession session, ExampleFonts fonts,
                              ExampleImageRegistry images, Path path) throws IOException {
        @Nullable Path parent = path.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);

        var size = window.metrics().physicalSize();
        @Nullable var scene = session.runtime().lastScene();
        if (scene != null) {
            int w = Math.max(1, size.width());
            int h = Math.max(1, size.height());
            int stride = w * 4;
            byte[] bytes = new byte[stride * h];
            var segment = MemorySegment.ofArray(bytes);
            var target = CpuRenderTarget.of(segment, w, h, stride,
                    CpuPixelFormat.RGBA8_UNORM, CpuAlphaMode.OPAQUE, ColorSpace.SRGB);
            new CpuRenderer().render(scene, target, fonts.resources(images), null);
            try (var buffer = PixelBuffer.wrapBorrowed(segment, w, h, stride,
                    PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
                 var out = Files.newOutputStream(path)) {
                ImageCodecRegistry.withBuiltins().encode(ImageFormat.PNG, buffer, EncodeOptions.defaults(), out);
            }
            return;
        }

        @Nullable var software = window.queryCapability(SoftwarePresentCapability.class);
        if (software == null) throw new IllegalStateException("No committed scene to export");
        try (var frame = Objects.requireNonNull(software.acquireFrame(size.width(), size.height()));
             var buffer = PixelBuffer.wrapBorrowed(frame.pixels(), frame.width(), frame.height(),
                     frame.strideBytes(), frame.bgraOrder() ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM,
                     AlphaMode.OPAQUE, ColorSpace.SRGB);
             var out = Files.newOutputStream(path)) {
            ImageCodecRegistry.withBuiltins().encode(ImageFormat.PNG, buffer, EncodeOptions.defaults(), out);
        }
    }
}
