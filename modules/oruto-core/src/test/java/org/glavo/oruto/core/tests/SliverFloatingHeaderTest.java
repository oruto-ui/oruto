package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.scroll.SliverAnchor;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.glavo.oruto.core.input.PointerAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// Floating header projection and gesture lifetime on a virtual monotonic clock.
@NotNullByDefault
final class SliverFloatingHeaderTest {
    /// Starts with a stable physical viewport and no native frame scheduling.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(240, 180), 1, Color.WHITE);
    }

    /// Uniform document for input tests away from either edge.
    private static SliverViewportWidget document(SliverHeader header) {
        return SliverViewportWidget.vertical().add(header).add(BoxWidget.create().height(3000)).scrollTo(500);
    }

    /// Published logical screen coordinate.
    private static float top(HeadlessTestPlatform host, Widget widget) {
        var hits = Objects.requireNonNull(host.runtime().lastHitTestSnapshot());
        return Objects.requireNonNull(hits.entry(widget, null)).worldBounds().y();
    }

    /// Sends one physical wheel or trackpad sample.
    private static void scroll(HeadlessTestPlatform host, float dy, ScrollPhase phase) {
        var ui = host.runtime();
        var event = new PointerEvent(2, PointerKind.MOUSE, StylusTool.NONE, SCROLL, 90, 100, 0,
                0, dy, false, 0, 0, 0, host.nowNanos(), ui.surfaceGeneration(), ui.commitVersion());
        ui.inputDispatcher().dispatch(phase == ScrollPhase.NONE ? event
                : event.withScrollMetadata(ScrollSource.TRACKPAD, phase, true, false));
        host.commit();
    }

    /// Sends a single drag sample without manufacturing velocity from wall time.
    private static void touch(HeadlessTestPlatform host, PointerAction action, float y) {
        var ui = host.runtime();
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.TOUCH, action, 90, y,
                host.nowNanos(), ui.surfaceGeneration(), ui.commitVersion()));
        host.commit();
    }

    /// Releases after a pause longer than the velocity estimator's sampling window.
    private static void drag(HeadlessTestPlatform host, float delta) {
        touch(host, DOWN, 90);
        host.advanceTime(Duration.ofMillis(20));
        touch(host, MOVE, 90 + delta);
        host.advanceTime(Duration.ofMillis(120));
        touch(host, UP, 90 + delta);
    }

    /// Rest never polls the animation clock.
    private static void idle(HeadlessTestPlatform host) {
        assertEquals(0, host.runtime().activeTickers());
        assertFalse(host.runtime().hasPendingWork());
    }

    /// Sliding a fixed bar leaves the full row hit region available below its visible edge.
    @Test void floatingHits() {
        var clicks = new AtomicInteger();
        var bar = BoxWidget.create();
        var header = SliverHeader.floating(bar, 80, 80, false, false);
        var rows = SliverList.of(Signal.of(IntStream.range(0, 100).boxed().toList()), i -> i,
                (value, index) -> BoxWidget.create().height(100).child(Button.of("Row", clicks::incrementAndGet)), 100);
        var view = SliverViewportWidget.create().slivers(header, rows);
        try (var host = host()) {
            host.mount(view);
            assertEquals(80, header.revealedExtent());
            scroll(host, 500, ScrollPhase.NONE);
            assertEquals(0, header.revealedExtent());
            assertFalse(view.hasLocalPaintPriority());
            assertTrue(top(host, bar) < -80);
            host.click(80, 10);
            assertEquals(1, clicks.get());
            scroll(host, -30, ScrollPhase.NONE);
            assertEquals(30, header.revealedExtent());
            assertEquals(-50, top(host, bar));
            assertEquals(1, view.localPaintPriority(view.children().getFirst()));
            host.click(80, 10);
            assertEquals(1, clicks.get());
            host.click(80, 40);
            assertEquals(2, clicks.get());
            scroll(host, 30, ScrollPhase.NONE);
            assertEquals(0, header.revealedExtent());
            assertEquals(10_080, view.contentExtent());
            scroll(host, -500, ScrollPhase.NONE);
            assertEquals(80, header.revealedExtent());
            assertEquals(0, top(host, bar));
            host.commit();
            assertEquals(Long.MAX_VALUE, host.runtime().nextDeadlineNanos());
            idle(host);
        }
    }

    /// Reverse travel re-expands a pinned toolbar without changing the document.
    @Test void pinnedFloating() {
        var bar = BoxWidget.create();
        var header = SliverHeader.floating(bar, 48, 120, true, false);
        var view = document(header);
        try (var host = host()) {
            host.mount(view);
            assertEquals(48, header.revealedExtent());
            scroll(host, -40, ScrollPhase.NONE);
            assertEquals(88, header.revealedExtent());
            assertEquals(0, top(host, bar));
            scroll(host, 40, ScrollPhase.NONE);
            assertEquals(48, header.revealedExtent());
            view.scrollTo(0);
            host.commit();
            assertEquals(120, header.revealedExtent());
            view.scrollTo(500);
            host.commit();
            view.scrollTo(300);
            host.commit();
            assertEquals(48, header.revealedExtent());
            view.scrollBy(-30);
            host.commit();
            assertEquals(78, header.revealedExtent());
            assertEquals(3120, view.contentExtent());
            idle(host);
        }
        assertThrows(IllegalArgumentException.class, () -> SliverHeader.create().snap(true));
        assertFalse(header.snap(true).floating(false).isSnap());
    }

    /// A slow release settles in the direction of travel without coasting.
    @Test void touchSnap() {
        for (boolean reduced : new boolean[]{false, true}) {
            var header = SliverHeader.floating(BoxWidget.create(), 80, 80, false, true);
            try (var host = host()) {
                host.mount(document(header), Environment.empty().with(Environment.REDUCED_MOTION, reduced));
                drag(host, 30);
                assertEquals(reduced ? 0 : 1, host.runtime().activeTickers());
                if (!reduced) {
                    assertEquals(30, header.revealedExtent());
                    host.advanceTime(Duration.ofMillis(90));
                    assertEquals(73.75, header.revealedExtent(), 0.01);
                    host.advanceTime(Duration.ofMillis(90));
                }
                assertEquals(80, header.revealedExtent());
                idle(host);
                drag(host, -25);
                assertEquals(reduced ? 0 : 55, header.revealedExtent());
                host.advanceTime(Duration.ofMillis(180));
                assertEquals(0, header.revealedExtent());
                idle(host);
            }
        }
    }

    /// A slow fling hands off directly to header easing after its last logical sample.
    @Test void coastThenReveal() {
        var header = SliverHeader.floating(BoxWidget.create(), 80, 80, false, true);
        var view = document(header);
        try (var host = host()) {
            host.mount(view);
            touch(host, DOWN, 90);
            host.advanceTime(Duration.ofMillis(90));
            touch(host, MOVE, 100);
            touch(host, UP, 100);
            assertEquals(1, host.runtime().activeTickers());
            host.advanceTime(Duration.ofMillis(500));
            assertTrue(view.scrollOffset() < 490);
            assertEquals(500 - view.scrollOffset(), header.revealedExtent(), 0.001);
            assertEquals(1, host.runtime().activeTickers());
            host.advanceTime(Duration.ofMillis(180));
            assertEquals(80, header.revealedExtent());
            idle(host);
        }
    }

    /// Fresh wheel travel interrupts a running snap and starts its own silent interval.
    @Test void wheelInterrupt() {
        var header = SliverHeader.floating(BoxWidget.create(), 80, 80, false, true);
        var view = document(header);
        try (var host = host()) {
            host.mount(view);
            drag(host, 25);
            host.advanceTime(Duration.ofMillis(60));
            double partial = header.revealedExtent();
            scroll(host, 15, ScrollPhase.NONE);
            assertEquals(partial - 15, header.revealedExtent(), 0.001);
            idle(host);
            host.advanceTime(Duration.ofMillis(200));
            assertEquals(1, host.runtime().activeTickers());
            view.scrollTo(0);
            host.commit();
            assertEquals(80, header.revealedExtent());
            idle(host);
        }
    }

    /// Trackpad phases settle once even when the terminal event carries travel.
    @Test void trackpadAndInterrupt() {
        var header = SliverHeader.floating(BoxWidget.create(), 48, 120, true, true);
        try (var host = host()) {
            host.mount(document(header));
            scroll(host, -10, ScrollPhase.BEGAN);
            scroll(host, -20, ScrollPhase.CHANGED);
            idle(host);
            scroll(host, -5, ScrollPhase.ENDED);
            assertEquals(83, header.revealedExtent());
            assertEquals(1, host.runtime().activeTickers());
            host.advanceTime(Duration.ofMillis(50));
            double value = header.revealedExtent();
            touch(host, DOWN, 120);
            idle(host);
            host.advanceTime(Duration.ofMillis(300));
            assertEquals(value, header.revealedExtent());
            touch(host, UP, 120);
            scroll(host, 20, ScrollPhase.CHANGED);
            scroll(host, 0, ScrollPhase.CANCELLED);
            assertEquals(1, host.runtime().activeTickers());
            host.advanceTime(Duration.ofMillis(180));
            assertEquals(48, header.revealedExtent());
            idle(host);
        }
    }

    /// Wheel silence uses a replaceable deadline and launches a finite reveal only when due.
    @Test void wheelIdle() {
        var header = SliverHeader.floating(BoxWidget.create(), 80, 80, false, true);
        var view = document(header);
        try (var host = host()) {
            host.mount(view);
            scroll(host, -20, ScrollPhase.NONE);
            idle(host);
            host.advanceTime(Duration.ofMillis(130));
            scroll(host, -10, ScrollPhase.NONE);
            host.advanceTime(Duration.ofMillis(179));
            idle(host);
            assertEquals(30, header.revealedExtent());
            host.advanceTime(Duration.ofMillis(1));
            assertEquals(1, host.runtime().activeTickers());
            host.advanceTime(Duration.ofMillis(180));
            assertEquals(80, header.revealedExtent());
            idle(host);
            scroll(host, 30, ScrollPhase.NONE);
            view.scrollTo(600);
            host.commit();
            assertEquals(0, header.revealedExtent());
            assertEquals(Long.MAX_VALUE, host.runtime().nextDeadlineNanos());
            idle(host);
            scroll(host, -20, ScrollPhase.NONE);
            touch(host, DOWN, 120);
            assertEquals(Long.MAX_VALUE, host.runtime().nextDeadlineNanos());
            touch(host, UP, 120);
            host.advanceTime(Duration.ofMillis(400));
            assertEquals(20, header.revealedExtent());
            idle(host);
        }
    }

    /// Mount teardown releases both the wheel alarm and a running reveal.
    @Test void teardown() {
        for (int ms : new int[]{90, 200}) {
            var header = SliverHeader.floating(BoxWidget.create(), 80, 80, false, true);
            try (var host = host()) {
                var view = document(header);
                host.mount(view);
                scroll(host, -25, ScrollPhase.NONE);
                host.advanceTime(Duration.ofMillis(ms));
                assertEquals(ms < 180 ? 0 : 1, host.runtime().activeTickers());
                host.runtime().unmount();
                host.commit();
                assertEquals(0, host.runtime().activeTickers());
                assertEquals(Long.MAX_VALUE, host.runtime().nextDeadlineNanos());
                host.mount(view);
                assertEquals(0, header.revealedExtent());
                idle(host);
            }
        }
    }

    /// Section seeks leave room for global chrome and nested keys survive preceding edits.
    @Test void dynamicDocument() {
        var bar = SliverHeader.floating(BoxWidget.create(), 48, 104, true, true);
        var first = SliverSection.of("a", SliverHeader.pinned(BoxWidget.create(), 36), SliverBox.of(BoxWidget.create().height(300)));
        var label = BoxWidget.create();
        var rows = SliverList.of(Signal.of(IntStream.range(0, 100).boxed().toList()), i -> i,
                (item, index) -> BoxWidget.create().height(40), 40).key("rows");
        var second = SliverSection.of("b", SliverHeader.pinned(label, 36), rows);
        var view = SliverViewportWidget.create().slivers(bar, first, second);
        try (var host = host()) {
            host.mount(view);
            view.scrollToSection("b", view.pinnedHeaderExtent());
            host.commit();
            assertEquals(48, top(host, label));
            view.scrollToKey("rows", 40, 0, view.pinnedHeaderExtent() + 36);
            host.commit();
            var row = Objects.requireNonNull(rows.realizedItem(40));
            assertEquals(84, top(host, row));
            view.scrollToKey("rows", 40, 12);
            host.commit();
            double offset = view.scrollOffset();
            view.slivers(SliverBox.of(BoxWidget.create().height(120)), bar, first, second);
            host.commit();
            assertEquals(offset + 120, view.scrollOffset());
            assertEquals(new SliverAnchor("rows", 40, 12), view.anchor());
            assertEquals(-12, top(host, row));
            view.slivers(bar, first, second);
            host.commit();
            assertEquals(offset, view.scrollOffset());
            assertEquals(-12, top(host, row));
            assertEquals(48, bar.revealedExtent());
            idle(host);
        }
    }
}
