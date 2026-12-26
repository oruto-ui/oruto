package org.glavo.oruto.example.common;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.spi.gpu.GpuHal;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Runtime services and reactive theme state handed to an example application on startup.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ExampleAppContext {
    /// Underlying platform host.
    private final PlatformHost host;
    /// Primary application window surface.
    private final WindowSurface window;
    /// Primary window UI session.
    private final WindowHostSession session;
    /// Shared font catalog and fallback resolver.
    private final ExampleFonts fonts;
    /// Pinned image registry shared across presenters.
    private final ExampleImageRegistry images;
    /// Lifecycle tracker shared across window resources.
    private final ResourceLifecycleTracker tracker;
    /// Virtual-thread executor for non-blocking I/O and image decoding.
    private final ExecutorService jobs;
    /// Active visual theme signal.
    private final Signal<Theme> theme;
    /// Whether OS appearance changes automatically update the active theme.
    private final Signal<Boolean> followSystem;
    /// Active UI locale resolved against `ExampleLocales.SUPPORTED`.
    private final Signal<Locale> locale;
    /// Whether display-locale changes automatically update the active UI language.
    private final Signal<Boolean> followSystemLocale;
    /// True during interactive user runs; false during smoke and preview captures.
    private final boolean interactive;
    /// Active presenter exposing backend label diagnostics.
    private final ExamplePresenter presenter;
    /// Optional GPU HAL selected for this session when running interactively on native surfaces.
    private final @Nullable GpuHal gpuHal;

    /// Bundles initialized host resources for one example session.
    ExampleAppContext(PlatformHost host, WindowSurface window, WindowHostSession session,
                      ExampleFonts fonts, ExampleImageRegistry images, ResourceLifecycleTracker tracker,
                      ExecutorService jobs, Signal<Theme> theme, Signal<Boolean> followSystem,
                      Signal<Locale> locale, Signal<Boolean> followSystemLocale,
                      boolean interactive, ExamplePresenter presenter, @Nullable GpuHal gpuHal) {
        this.host = host;
        this.window = window;
        this.session = session;
        this.fonts = fonts;
        this.images = images;
        this.tracker = tracker;
        this.jobs = jobs;
        this.theme = theme;
        this.followSystem = followSystem;
        this.locale = locale;
        this.followSystemLocale = followSystemLocale;
        this.interactive = interactive;
        this.presenter = presenter;
        this.gpuHal = gpuHal;
    }

    /// Returns the owning platform host.
    public PlatformHost host() { return host; }

    /// Returns the primary application window surface.
    public WindowSurface window() { return window; }

    /// Returns the primary window UI session.
    public WindowHostSession session() { return session; }

    /// Returns the window-local font manager and fallback chains.
    public ExampleFonts fonts() { return fonts; }

    /// Returns the pinned image registry shared with presenters.
    public ExampleImageRegistry images() { return images; }

    /// Returns the shared resource lifecycle tracker.
    public ResourceLifecycleTracker tracker() { return tracker; }

    /// Returns the virtual-thread executor for background work.
    public ExecutorService jobs() { return jobs; }

    /// Returns the reactive theme signal driving colors and metrics.
    public Signal<Theme> theme() { return theme; }

    /// Returns whether the theme follows OS color-scheme changes.
    public Signal<Boolean> followSystem() { return followSystem; }

    /// Returns the reactive UI locale signal.
    public Signal<Locale> locale() { return locale; }

    /// Returns whether the UI language automatically follows the system display locale.
    public Signal<Boolean> followSystemLocale() { return followSystemLocale; }

    /// Returns the writing mode associated with the active locale.
    public WritingMode writingMode() { return ExampleLocales.writingModeFor(locale.peek()); }

    /// Returns the base text direction associated with the active locale.
    public TextDirection textDirection() { return ExampleLocales.textDirectionFor(locale.peek()); }

    /// Returns true when the active locale lays out text vertically.
    public boolean isVertical() { return ExampleLocales.isVertical(locale.peek()); }

    /// Returns true when the active locale flows right-to-left.
    public boolean isRightToLeft() { return textDirection() == TextDirection.RTL; }

    /// Selects a manual UI locale, or passes null to resume tracking the JVM display locale.
    public void setLocale(@Nullable Locale choice) {
        followSystemLocale.set(choice == null);
        var resolved = ExampleLocales.resolve(choice);
        if (!resolved.equals(locale.peek())) locale.set(resolved);
    }

    /// Re-checks the system display locale when automatic language mode is active.
    public void refreshSystemLocale() {
        if (followSystemLocale.peek()) setLocale(null);
    }

    /// Returns true for normal interactive sessions and false for smoke/preview runs.
    public boolean interactive() { return interactive; }

    /// Returns a compact label for the active renderer (`D3D11`, `Vulkan`, `Metal`, `CPU`, etc.).
    public String activeBackendLabel() { return presenter.activeBackendLabel(); }

    /// Creates an isolated window presenter sharing the session's selected GPU backend when supported.
    public ExamplePresenter createWindowPresenter(WindowSurface target, RenderResources resources, long atlasBudgetBytes) {
        @Nullable GpuHal selected = gpuHal != null && target.queryCapability(NativeHandleCapability.class) != null
                ? gpuHal : null;
        return new ExamplePresenter(target, resources, selected, atlasBudgetBytes);
    }

    /// Toggles between light and dark themes and disables automatic OS tracking.
    public void toggleTheme() {
        var next = theme.peek().appearance() == ThemeAppearance.DARK
                ? ThemeAppearance.LIGHT : ThemeAppearance.DARK;
        setThemeAppearance(next);
    }

    /// Selects a manual theme appearance, or passes null to resume following the system appearance.
    public void setThemeAppearance(@Nullable ThemeAppearance appearance) {
        followSystem.set(appearance == null);
        if (appearance == null) {
            var sys = session.systemAppearance();
            var resolved = sys.highContrast() ? ThemeAppearance.HIGH_CONTRAST
                    : sys.colorScheme() == org.glavo.oruto.spi.host.ColorScheme.DARK
                    ? ThemeAppearance.DARK : ThemeAppearance.LIGHT;
            theme.set(theme.peek().withAppearance(resolved));
        } else {
            theme.set(theme.peek().withAppearance(appearance));
        }
    }

    /// Renders the latest committed scene to a PNG file using the CPU rasterizer.
    public void savePreview(Path path) throws IOException {
        ExampleAppHost.writeScenePng(window, session, fonts, images, path);
    }
}
