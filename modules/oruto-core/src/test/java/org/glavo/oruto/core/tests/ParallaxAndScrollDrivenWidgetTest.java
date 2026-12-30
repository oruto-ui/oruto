package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.ParallaxBoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies zero-layout compositor scroll expressions, {@link ParallaxBoxWidget}, hit-test sync, and REDUCED_MOTION.
@NotNullByDefault
final class ParallaxAndScrollDrivenWidgetTest {
    /// Scrolling updates ParallaxBox transform and scroll-driven opacity with zero measured nodes.
    @Test void scrollDrivenZeroLayoutAndHitTestSync() {
        var scroll = new ScrollViewWidget();
        var header = BoxWidget.create().fixedSize(200f, 100f);
        var parallax = ParallaxBoxWidget.of(scroll, 0.5f, header);
        var badge = BoxWidget.create().fixedSize(100f, 40f)
                .scrollDrivenOpacity(scroll, y -> y.remap(0f, 200f, 1f, 0f));
        scroll.child(FlexWidget.create(FlexDirection.BLOCK).children(
                parallax,
                badge,
                BoxWidget.create().fixedSize(200f, 600f)));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 300f), 1f, Color.WHITE);
            ui.mount(scroll);
            ui.commitFrame(0L);
            assertTrue(ui.lastScene().hasCompositionTracks());

            scroll.scrollTo(0d, 100d);
            ui.commitFrame(16_000_000L);
            assertEquals(0, ui.lastCommitMetrics().layoutMeasuredNodes(), "Scroll-driven motion must not trigger layout");

            var pose = EvaluatedPose.sample(ui.lastScene(), 16_000_000L);
            assertFalse(pose.hasActiveAnimations());
            boolean sawParallax = false;
            boolean sawOpacity = false;
            for (int i = 0; i < pose.size(); i++) {
                if (pose.isTransform(i) && Math.abs(pose.m12(i) - 50f) < 1e-2f) sawParallax = true;
                if (pose.isOpacity(i) && Math.abs(pose.opacity(i) - 0.5f) < 1e-2f) sawOpacity = true;
            }
            assertTrue(sawParallax, "Expected parallax translateY == 50 at scrollY=100");
            assertTrue(sawOpacity, "Expected badge opacity == 0.5 at scrollY=100");
            // Hit-test snapshot stays synchronized with the visually transformed pose.
            var hit = ui.lastHitTestSnapshot().visualBounds(parallax, null, pose);
            assertNotNull(hit);
            assertEquals(-50f, hit.y(), 1e-2f);
        }
    }

    /// REDUCED_MOTION suppresses declarative parallax and scroll-driven opacity tracks.
    @Test void reducedMotionSuppressesScrollDrivenTracks() {
        var scroll = new ScrollViewWidget();
        var parallax = ParallaxBoxWidget.of(scroll, 0.5f, BoxWidget.create().fixedSize(100f, 80f));
        scroll.child(FlexWidget.create(FlexDirection.BLOCK).children(parallax, BoxWidget.create().fixedSize(100f, 400f)));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 200f), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(
                    Environment.empty().with(Environment.REDUCED_MOTION, true),
                    scroll));
            ui.commitFrame(0L);
            assertFalse(ui.lastScene().hasCompositionTracks());
        }
    }
}
