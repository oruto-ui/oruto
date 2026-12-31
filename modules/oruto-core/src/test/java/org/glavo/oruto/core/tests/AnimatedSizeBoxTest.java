package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.AnimatedSizeWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Live reflow is local to the animated container and its single child.
@NotNullByDefault
final class AnimatedSizeWidgetTest {
    /// A loose child has room to change size in both dimensions.
    private static void mount(UIRuntime ui, AnimatedSizeWidget box) {
        ui.configureViewport(new Size(400, 240), 1, Color.WHITE);
        ui.mount(StackWidget.create().children(box));
        ui.commitFrame(0);
        assertEquals(0, ui.activeTickers());
    }

    /// A natural measurement discovers the destination, then each tick supplies intermediate constraints.
    @Test void springReflow() {
        try (var ui = new UIRuntime()) {
            var child = BoxWidget.create().size(100, 40);
            var box = AnimatedSizeWidget.of(child).spring(SpringSpec.SNAPPY);
            mount(ui, box);
            child.size(300, 120);
            ui.commitFrame(1);
            assertEquals(100, Objects.requireNonNull(box.layoutGeometry()).logicalBounds().width());
            assertEquals(1, child.measureCount());
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(60_000_001);
            var current = Objects.requireNonNull(box.layoutGeometry()).logicalBounds();
            assertTrue(current.width() > 100 && current.width() < 300);
            assertTrue(current.height() > 40 && current.height() < 120);
            assertEquals(current, Objects.requireNonNull(child.layoutGeometry()).logicalBounds());
            assertEquals(1, child.measureCount());
            assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
            ui.commitFrame(2_000_000_001L);
            assertEquals(new Size(300, 120), Objects.requireNonNull(box.layoutGeometry()).logicalBounds().size());
            assertEquals(0, ui.activeTickers());
            assertFalse(ui.hasPendingWork());
            assertNull(ui.lastFailure());
        }
    }

    /// Transaction easing controls live reflow, and suppression can interrupt a running transition.
    @Test void tweenAndSuppression() {
        try (var ui = new UIRuntime()) {
            var child = BoxWidget.create().size(100, 40);
            var box = AnimatedSizeWidget.of(child);
            mount(ui, box);
            ui.withAnimation(AnimationTransaction.tween(Duration.ofMillis(200), Easing.LINEAR),
                    () -> child.size(300, 120));
            ui.commitFrame(0);
            ui.commitFrame(100_000_000L);
            assertEquals(new Size(200, 80), Objects.requireNonNull(child.layoutGeometry()).logicalBounds().size());
            ui.withoutAnimation(() -> child.size(80, 32));
            ui.commitFrame(120_000_000L);
            assertEquals(new Size(80, 32), Objects.requireNonNull(box.layoutGeometry()).logicalBounds().size());
            assertEquals(0, ui.activeTickers());
            assertFalse(ui.hasPendingWork());
        }
    }

    /// A queued frame tick cannot replace the policy of a simultaneous content replacement.
    @Test void suppressWhileTicking() {
        try (var ui = new UIRuntime()) {
            var child = BoxWidget.create().size(100, 40);
            var box = AnimatedSizeWidget.of(child);
            mount(ui, box);
            child.width(200);
            ui.commitFrame(1);
            assertEquals(1, ui.activeTickers());
            ui.withoutAnimation(() -> box.child(BoxWidget.create().size(80, 30)));
            ui.commitFrame(30_000_001);
            assertEquals(80, Objects.requireNonNull(box.layoutGeometry()).logicalBounds().width());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Reduced motion snaps an in-flight spring and unmounting always retires the local ticker.
    @Test void reducedMotionAndUnmount() {
        try (var ui = new UIRuntime()) {
            var child = BoxWidget.create().size(100, 40);
            var box = AnimatedSizeWidget.of(child);
            mount(ui, box);
            child.width(200);
            ui.commitFrame(1);
            assertEquals(1, ui.activeTickers());
            ui.updateEnvironment(Environment.empty().with(Environment.REDUCED_MOTION, true));
            ui.commitFrame(2);
            assertEquals(200, Objects.requireNonNull(box.layoutGeometry()).logicalBounds().width());
            assertEquals(0, ui.activeTickers());
            ui.updateEnvironment(Environment.empty());
            child.width(40);
            ui.commitFrame(3);
            assertEquals(1, ui.activeTickers());
            var root = assertInstanceOf(StackWidget.class, ui.root());
            root.children(BoxWidget.create());
            ui.commitFrame(4);
            assertFalse(box.isMounted());
            assertEquals(0, ui.activeTickers());
            assertFalse(ui.hasPendingWork());
        }
    }
}
