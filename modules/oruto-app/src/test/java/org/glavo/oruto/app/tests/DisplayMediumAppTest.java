package org.glavo.oruto.app.tests;

import java.util.List;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.AppThemeMode;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplaySubpixelOrder;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies `AppLaunchConfig` display overrides and automatic OLED/e-paper theme adaptation.
@NotNullByDefault
final class DisplayMediumAppTest {
    /// Checks CLI/system-property parsing helpers and defaults.
    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void parsesSystemPropertyDefaults() {
        @Nullable String prevMedium = System.getProperty("oruto.display.medium");
        @Nullable String prevSubpixel = System.getProperty("oruto.display.subpixel");
        try {
            System.setProperty("oruto.display.medium", "e-paper");
            System.setProperty("oruto.display.subpixel", "bgr");
            var config = AppLaunchConfig.of("Test", new Size(320, 240));
            assertEquals(DisplayMedium.E_PAPER, config.displayMedium());
            assertEquals(SubpixelLayout.BGR_HORIZONTAL, config.subpixelLayoutOverride());
            assertTrue(config.adaptThemeToDisplayMedium());

            assertEquals(DisplayMedium.OLED, AppLaunchConfig.parseDisplayMedium("OLED"));
            assertEquals(SubpixelLayout.RGB_HORIZONTAL, AppLaunchConfig.parseSubpixelLayout("rgb_horizontal"));
            assertNull(AppLaunchConfig.parseDisplayMedium(" "));
            assertNull(AppLaunchConfig.parseSubpixelLayout(null));
            assertThrows(IllegalArgumentException.class, () -> AppLaunchConfig.parseDisplayMedium("crt"));
            assertThrows(IllegalArgumentException.class, () -> AppLaunchConfig.parseSubpixelLayout("pentile"));
        } finally {
            restore("oruto.display.medium", prevMedium);
            restore("oruto.display.subpixel", prevSubpixel);
        }
    }

    /// Adapts `DARK` mode on `OLED` to true-black and switches to `Themes.ePaper()` on `E_PAPER`.
    @Test
    void adaptsThemesToDisplayMediumAndHonorsOptOut() {
        var config = AppLaunchConfig.builder("OLED", new Size(320, 240))
                .themeMode(AppThemeMode.DARK)
                .displayMedium(DisplayMedium.OLED)
                .build();
        try (var host = new StubDisplayHost(DisplayCapabilities.DEFAULT);
             var session = OrutoApp.attach(host, config, app -> BoxWidget.create())) {
            assertEquals(Color.BLACK, session.context().theme().peek().palette().canvas());
            assertEquals(Themes.darkOled().palette(), session.context().theme().peek().palette());
        }

        var ePaperConfig = AppLaunchConfig.builder("E-Paper", new Size(320, 240))
                .themeMode(AppThemeMode.LIGHT)
                .build();
        var ePaperCaps = new DisplayCapabilities(
                10f, DisplaySubpixelOrder.RGB_HORIZONTAL, DisplayColorSpace.SRGB, 1f, DisplayMedium.E_PAPER,
                Color.REFERENCE_SDR_WHITE_NITS);
        try (var host = new StubDisplayHost(ePaperCaps);
             var session = OrutoApp.attach(host, ePaperConfig, app -> BoxWidget.create())) {
            var ctx = session.context();
            assertEquals(Themes.ePaper().palette(), ctx.theme().peek().palette());
            assertEquals(ThemeMotion.REDUCED, ctx.theme().peek().motion());
            var root = ctx.primaryWindow().session().runtime().root();
            assertNotNull(root);
            assertEquals(DisplayMedium.E_PAPER, root.environment().get(Environment.DISPLAY_MEDIUM));
            assertTrue(root.environment().get(Environment.REDUCED_MOTION));

            // Leaving e-paper restores standard motion defaults cleanly.
            ctx.themeMode().set(AppThemeMode.HIGH_CONTRAST);
            host.setCapabilities(DisplayCapabilities.DEFAULT);
            assertEquals(ThemeMotion.DEFAULT, ctx.theme().peek().motion());
        }

        // Custom extensions attached on current theme survive E_PAPER -> STANDARD via appearanceResolver.
        record CustomExtension(String label) {}
        record FamilyExtension(String appearance) {}
        var customConfig = AppLaunchConfig.builder("E-Paper-Ext", new Size(320, 240))
                .themeMode(AppThemeMode.LIGHT)
                .build();
        try (var host = new StubDisplayHost(ePaperCaps);
             var session = OrutoApp.attach(host, customConfig, app -> BoxWidget.create())) {
            var ctx = session.context();
            var resolverTheme = Themes.light()
                    .withAppearanceResolver(a -> (a == ThemeAppearance.DARK ? Themes.dark() : Themes.light())
                            .withExtension(FamilyExtension.class, new FamilyExtension(a.name())))
                    .withExtension(CustomExtension.class, new CustomExtension("keep-me"))
                    .withExtension(FamilyExtension.class, new FamilyExtension("STALE"));
            ctx.theme().set(resolverTheme);
            // Simulate transitioning to E_PAPER then back to STANDARD.
            ctx.theme().set(Themes.ePaper()
                    .withAppearanceResolver(resolverTheme.appearanceResolver())
                    .withExtension(CustomExtension.class, new CustomExtension("keep-me"))
                    .withExtension(FamilyExtension.class, new FamilyExtension("STALE")));
            ctx.themeMode().set(AppThemeMode.DARK);
            host.setCapabilities(DisplayCapabilities.DEFAULT);
            var restored = ctx.theme().peek();
            assertEquals(new CustomExtension("keep-me"), restored.extension(CustomExtension.class));
            assertEquals(new FamilyExtension("DARK"), restored.extension(FamilyExtension.class));
        }

        var optOut = AppLaunchConfig.builder("OptOut", new Size(320, 240))
                .themeMode(AppThemeMode.DARK)
                .displayMedium(DisplayMedium.OLED)
                .adaptThemeToDisplayMedium(false)
                .build();
        try (var host = new StubDisplayHost(DisplayCapabilities.DEFAULT);
             var session = OrutoApp.attach(host, optOut, app -> BoxWidget.create())) {
            assertEquals(Themes.dark().palette(), session.context().theme().peek().palette());
        }
    }

    /// Restores or clears a JVM system property.
    private static void restore(String key, @Nullable String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }

    /// Minimal single-window host exposing mutable [DisplayCapabilities].
    @NotNullByDefault
    private static final class StubDisplayHost implements PlatformHost, WindowSurface, HostEventLoop, DisplayTopologyCapability {
        /// Owning UI thread.
        private final Thread owner = Thread.currentThread();
        /// Current single-monitor snapshot.
        private @Unmodifiable List<DisplayInfo> displays;
        /// Active topology listener.
        private @Nullable Runnable listener;

        /// Creates a host reporting [initial].
        StubDisplayHost(DisplayCapabilities initial) {
            displays = List.of(make(initial));
        }

        /// Replaces display capabilities and invokes the topology listener.
        void setCapabilities(DisplayCapabilities next) {
            displays = List.of(make(next));
            if (listener != null) listener.run();
        }

        /// Builds a 320x240 logical primary display.
        private static DisplayInfo make(DisplayCapabilities caps) {
            var bounds = new Rect(0, 0, 320, 240);
            return new DisplayInfo(1L, "Stub", true, bounds, bounds, new IntRect(0, 0, 320, 240), 1f, caps);
        }

        @Override public String name() { return "stub-display"; }
        @Override public HostEventLoop eventLoop() { return this; }
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { return this; }
        @Override public long nanoTime() { return System.nanoTime(); }
        @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }
        @Override public void post(Runnable task) { task.run(); }
        @Override public void wakeUp() {}
        @Override public void runLoop() {}
        @Override public void requestExit() {}
        @Override public long surfaceId() { return 1L; }
        @Override public long surfaceGeneration() { return 1L; }
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(320, 240), new IntSize(320, 240), 1f, Rect.EMPTY);
        }
        @Override public void setFramePacing(FramePacingConfig config) {}
        @Override public void requestWakeup() {}
        @Override public void setTitle(String title) {}
        @Override public void setVisible(boolean visible) {}
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
            throw new UnsupportedOperationException();
        }
        @Override public @Unmodifiable List<DisplayInfo> displays() { return displays; }
        @Override public void setListener(@Nullable Runnable onTopologyChanged) { listener = onTopologyChanged; }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == DisplayTopologyCapability.class ? type.cast(this) : null;
        }
        @Override public void close() {}
    }
}
