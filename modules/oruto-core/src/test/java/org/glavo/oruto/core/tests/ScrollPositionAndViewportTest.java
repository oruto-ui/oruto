package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Axis bounds, reactive publication and controller ownership.
@NotNullByDefault
final class ScrollPositionAndViewportTest {
    /// Programmatic seeks remain unrestricted while bounded travel reports unused movement.
    @Test void boundedTravel() {
        assertTrue(ScrollMetrics.EMPTY.atStart());
        assertTrue(ScrollMetrics.EMPTY.atEnd());
        assertFalse(ScrollMetrics.EMPTY.canScroll());
        assertEquals(0, ScrollMetrics.EMPTY.scrollFraction());
        assertThrows(IllegalArgumentException.class, () -> new ScrollMetrics(0, 1, 0, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new ScrollMetrics(0, 0, 1, -1, 1));
        assertThrows(IllegalArgumentException.class, () -> new ScrollMetrics(0, 0, 1, 1, -1));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100, 100), 1, Color.WHITE);
            var view = ScrollViewWidget.of(BoxWidget.create().size(200, 200)).scrollTo(400, 95);
            ui.mount(view);
            ui.commitFrame(1);
            var pos = view.verticalScrollPosition();
            assertEquals(ScrollAxis.VERTICAL, pos.axis());
            assertEquals(0.95, pos.metrics().scrollFraction());
            assertEquals(100, pos.metrics().clamp(101));
            assertEquals(25, pos.consumeDelta(30));
            assertEquals(100, pos.offset());
            assertEquals(400, view.scrollTranslationX());
            ui.commitFrame(2);
            assertEquals(12, pos.consumeDelta(12));
            assertFalse(pos.scrollBy(0));
            assertFalse(ui.hasPendingWork());
            assertEquals(-100, pos.consumeDelta(-200));
            assertEquals(0, pos.offset());
            for (double invalid : new double[]{Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}) {
                assertThrows(IllegalArgumentException.class, () -> pos.consumeDelta(invalid));
                assertThrows(IllegalArgumentException.class, () -> new ScrollController(invalid));
                assertThrows(IllegalArgumentException.class, () -> new ScrollMetrics(0, 0, 1, 1, invalid));
            }
        }
    }

    /// Geometry changes publish after layout, while direct seeks skip layout entirely.
    @Test void coalescedGeometryAndPaintOnlyTravel() {
        try (var ui = new UIRuntime(); var scope = new EffectScope()) {
            var child = BoxWidget.create().size(120, 400);
            var controller = new ScrollController(20);
            var view = ScrollViewWidget.of(child).verticalController(controller);
            var position = view.verticalScrollPosition();
            var phases = new ArrayList<CommitPhase>();
            var observed = new ArrayList<ScrollMetrics>();
            scope.effect(() -> {
                position.metricsSignal().get();
                phases.add(ui.currentPhase());
            });
            scope.effect(() -> observed.add(controller.metricsSignal().get()));
            ui.configureViewport(new Size(120, 100), 1, Color.WHITE);
            ui.mount(view);
            ui.commitFrame(0);
            assertEquals(List.of(CommitPhase.IDLE, CommitPhase.POST_COMMIT_EFFECTS), phases);
            assertEquals(List.of(ScrollMetrics.EMPTY, new ScrollMetrics(20, 0, 300, 100, 400)), observed);
            assertEquals(0, position.consumeDelta(40));
            ui.commitFrame(1);
            assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
            assertEquals(0, ui.lastCommitMetrics().layoutMeasuredNodes());
            controller.jumpTo(80);
            ui.commitFrame(2);
            assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
            assertEquals(0, ui.lastCommitMetrics().layoutMeasuredNodes());
            assertEquals(80, observed.getLast().offset());
            phases.clear();
            child.size(120, 150);
            ui.configureViewport(new Size(120, 130), 1, Color.WHITE);
            ui.commitFrame(3);
            assertEquals(List.of(CommitPhase.POST_COMMIT_EFFECTS), phases);
            assertEquals(new ScrollMetrics(80, 0, 20, 130, 150), observed.getLast());
            assertFalse(ui.hasPendingWork());
            ui.unmount();
            ui.commitFrame(4);
            assertEquals(ScrollMetrics.EMPTY, observed.getLast());
            assertFalse(controller.isAttached());
        }
    }

    /// A rejected frame cannot strand the next metrics update behind a discarded callback.
    @Test void retryMetricsAfterProjectionFailure() {
        try (var ui = new UIRuntime()) {
            var view = ScrollViewWidget.of(BoxWidget.create().size(100, 400));
            var metrics = view.verticalScrollPosition().metricsSignal();
            ui.configureViewport(new Size(100, 100), 1, Color.WHITE);
            ui.mount(view);
            ui.commitFrame(0);
            ui.setPhaseHook(CommitPhase.SCENE_PROJECTION, () -> { throw new IllegalStateException("Rejected"); });
            ui.configureViewport(new Size(100, 150), 1, Color.WHITE);
            assertThrows(IllegalStateException.class, () -> ui.commitFrame(1));
            assertEquals(100, metrics.peek().viewportExtent());
            ui.setPhaseHook(CommitPhase.SCENE_PROJECTION, () -> {});
            ui.commitFrame(2);
            assertEquals(150, metrics.peek().viewportExtent());
        }
    }

    /// A rejected second attachment leaves the first owner intact.
    @Test void exclusiveAttachment() {
        var controller = new ScrollController();
        controller.jumpTo(15);
        assertEquals(15, controller.initialOffset());
        assertEquals(20, controller.consumeDelta(20));
        assertThrows(IllegalArgumentException.class, () -> controller.consumeDelta(Double.NaN));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100, 100), 1, Color.WHITE);
            var view = ScrollViewWidget.of(BoxWidget.create().size(500, 500)).verticalController(controller);
            ui.mount(view);
            ui.commitFrame(1);
            assertEquals(15, view.scrollY());
            assertThrows(IllegalStateException.class, () -> view.horizontalController(controller));
            assertTrue(controller.scrollBy(5));
            assertEquals(20, view.scrollY());
            view.verticalController(null);
            assertFalse(controller.isAttached());
            view.horizontalController(controller);
            assertEquals(15, view.scrollX());
            ui.unmount();
            ui.commitFrame(2);
            assertFalse(controller.isAttached());
            var next = ScrollViewWidget.of(BoxWidget.create().size(500, 500)).scrollTo(0, 22).verticalController(controller);
            ui.mount(next);
            ui.commitFrame(3);
            assertEquals(22, controller.offset());
        }
        assertFalse(controller.isAttached());
    }
}
