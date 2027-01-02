package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3NavigationBar;
import org.glavo.oruto.theme.material3.component.M3NavigationBarItemLayout;
import org.glavo.oruto.theme.material3.component.M3NavigationBarWidget;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.widgets.icon.Icon;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies M3NavigationBar VERTICAL, HORIZONTAL, and AUTO_RESPONSIVE switching at 600dp under Expressive vs Classic.
@NotNullByDefault
final class M3HorizontalNavigationBarTest {

    private static Environment classicEnv() {
        return Material3Theme.light().environment().with(TextWidget.FONTS, M3TestFonts.chain());
    }

    private static Environment expressiveEnv() {
        return Material3Theme.of(org.glavo.oruto.theme.ThemeAppearance.LIGHT,
                        Material3Theme.DEFAULT_SEED,
                        org.glavo.oruto.theme.material3.color.Material3SchemeVariant.TONAL_SPOT,
                        0.0,
                        org.glavo.oruto.theme.material3.Material3MotionScheme.EXPRESSIVE,
                        org.glavo.oruto.theme.Density.COMFORTABLE)
                .environment()
                .with(TextWidget.FONTS, M3TestFonts.chain());
    }

    private static List<M3NavigationItem> items() {
        return List.of(
                M3NavigationItem.of("home", "Home", Icon.of(StandardIcon.INFO).size(20f)),
                M3NavigationItem.of("search", "Search", Icon.of(StandardIcon.SEARCH).size(20f), "2"),
                M3NavigationItem.of("saved", "Saved", Icon.of(StandardIcon.STAR).size(20f)));
    }

    @Test void explicitVerticalAndHorizontalModesAndAutoResponsiveAt600dp() {
        var selected = Signal.of("home");

        var verticalBar = (M3NavigationBarWidget) M3NavigationBar.controlled(items(), selected, selected::set)
                .itemLayout(M3NavigationBarItemLayout.VERTICAL)
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(720f, 120f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(verticalBar, expressiveEnv());
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(M3NavigationBarItemLayout.VERTICAL, verticalBar.itemLayout());
            assertFalse(verticalBar.isHorizontalLayout());
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }

        var horizontalBar = (M3NavigationBarWidget) M3NavigationBar.controlled(items(), selected, selected::set)
                .itemLayout(M3NavigationBarItemLayout.HORIZONTAL)
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(720f, 120f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(horizontalBar, classicEnv());
            p.advanceTime(Duration.ofMillis(16));
            assertTrue(horizontalBar.isHorizontalLayout(), "Explicit HORIZONTAL applies even under Classic theme");
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }

        var autoClassicWide = (M3NavigationBarWidget) M3NavigationBar.controlled(items(), selected, selected::set)
                .itemLayout(M3NavigationBarItemLayout.AUTO_RESPONSIVE)
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(720f, 120f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(autoClassicWide, classicEnv());
            p.advanceTime(Duration.ofMillis(16));
            assertFalse(autoClassicWide.isHorizontalLayout(), "AUTO_RESPONSIVE stays VERTICAL under Classic theme");
        }

        var autoExpressiveNarrow = (M3NavigationBarWidget) M3NavigationBar.controlled(items(), selected, selected::set)
                .itemLayout(M3NavigationBarItemLayout.AUTO_RESPONSIVE)
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(480f, 120f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(autoExpressiveNarrow, expressiveEnv());
            p.advanceTime(Duration.ofMillis(16));
            assertFalse(autoExpressiveNarrow.isHorizontalLayout(), "AUTO_RESPONSIVE stays VERTICAL below 600dp");
        }

        var autoExpressiveWide = (M3NavigationBarWidget) M3NavigationBar.controlled(items(), selected, selected::set)
                .itemLayout(M3NavigationBarItemLayout.AUTO_RESPONSIVE)
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(640f, 120f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(autoExpressiveWide, expressiveEnv());
            p.advanceTime(Duration.ofMillis(16));
            assertTrue(autoExpressiveWide.isHorizontalLayout(),
                    "AUTO_RESPONSIVE switches to HORIZONTAL at >= 600dp under Expressive theme");
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }
}
