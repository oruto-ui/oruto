package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.widgets.PullToRefresh;
import org.glavo.oruto.widgets.PullToRefreshIndicatorSkin;
import org.glavo.oruto.widgets.PullToRefreshWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Material 3 Classic and Expressive {@link PullToRefreshIndicatorSkin} registration,
/// rendering paths, reduced-motion static fallback, and zero idle tickers after refresh settles.
@NotNullByDefault
final class M3PullToRefreshSkinTest {

    @Test void material3RegistersPullToRefreshIndicatorSkin() {
        var classic = Material3Theme.light();
        assertNotNull(classic.extension(PullToRefreshIndicatorSkin.class));
        var expressive = Material3Theme.builder().motion(Material3MotionScheme.EXPRESSIVE).build();
        assertNotNull(expressive.extension(PullToRefreshIndicatorSkin.class));
    }

    @Test void classicAndExpressiveModesRenderAndSettleWithZeroTickers() {
        for (var motion : new Material3MotionScheme[]{
                Material3MotionScheme.STANDARD,
                Material3MotionScheme.EXPRESSIVE,
                Material3MotionScheme.REDUCED}) {
            var theme = Material3Theme.builder().motion(motion).build();
            var refreshing = Signal.ofBoolean(true);
            var ptr = (PullToRefreshWidget) PullToRefresh.of(
                    refreshing,
                    () -> {},
                    ScrollView.vertical(Box.create().size(320f, 800f)))
                    .materialize();
            var env = theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
            try (var p = HeadlessTestPlatform.create(new Size(320f, 320f), 1f, theme.palette().canvas())) {
                p.mount(ptr, env);
                p.advanceTime(Duration.ofMillis(300));
                assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
                if (motion == Material3MotionScheme.REDUCED) {
                    assertEquals(0, p.runtime().activeTickers(), "Reduced motion must keep zero active tickers");
                }
                refreshing.set(false);
                p.advanceTime(Duration.ofMillis(800));
                assertEquals(0f, ptr.pullDistance(), 0.5f);
                assertEquals(0, p.runtime().activeTickers(), "Settled PullToRefresh must leave zero active tickers");
            }
        }
    }
}
