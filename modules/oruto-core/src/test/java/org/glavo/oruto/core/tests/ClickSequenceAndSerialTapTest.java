package org.glavo.oruto.core.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import static org.glavo.oruto.core.input.PointerAction.*;
import static org.glavo.oruto.core.input.PointerKind.*;
import static org.junit.jupiter.api.Assertions.*;

/// Consecutive desktop presses and delayed tap commitments on a virtual clock.
@NotNullByDefault
final class ClickSequenceAndSerialTapTest {
    /// Logical keys, device changes, monotonic time and radial distance delimit a sequence.
    @Test void tracker() {
        var clicks = new ClickSequenceTracker();
        assertSame(ClickSequence.NONE, clicks.sequence());
        assertEquals(1, clicks.record("a", MOUSE, 1, 0, 0, 1));
        assertEquals(2, clicks.record("a", MOUSE, 1, 6, 0, 400_000_001));
        assertEquals(3, clicks.record("a", MOUSE, 1, 6, 2, 400_000_002));
        assertEquals(new ClickSequence(3, 1, 400_000_002), clicks.sequence());
        assertEquals(1, clicks.record("a", MOUSE, 1, 6, 2, 800_000_003));
        assertEquals(1, clicks.record("a", MOUSE, 1, 6, 2, 10));
        assertEquals(1, clicks.record("a", MOUSE, 1, 11, 7, 11));
        assertEquals(1, clicks.record("a", MOUSE, 2, 11, 7, 12));
        assertEquals(1, clicks.record("a", TOUCH, 2, 11, 7, 13));
        assertEquals(2, clicks.record("a", TOUCH, 2, 11, 23, 14));
        assertEquals(1, clicks.record("b", TOUCH, 2, 11, 23, 15));
        clicks.resetIfKey("a");
        assertEquals(1, clicks.count());
        clicks.resetIfKey("b");
        assertSame(ClickSequence.NONE, clicks.sequence());
        assertThrows(IllegalArgumentException.class, () -> new ClickSequenceTracker(Duration.ZERO, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new ClickSequenceTracker(Duration.ofSeconds(1), Float.NaN, 1));
        assertThrows(IllegalArgumentException.class, () -> SerialTapGestureRecognizer.builder().maxTaps(1));
        assertThrows(IllegalArgumentException.class, () -> SerialTapGestureRecognizer.builder().timeout(Duration.ZERO));
    }

    /// A touch surface with an unscaled monotonic clock.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(160, 80), 1, Color.WHITE);
    }

    /// Routes a sample at the current virtual instant.
    private static void send(HeadlessTestPlatform host, PointerAction action, float x) {
        var ui = host.runtime();
        ui.inputDispatcher().dispatch(new PointerEvent(1, TOUCH, action, x, 20, host.nowNanos(),
                ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Reuses the pointer id on each release.
    private static void tap(HeadlessTestPlatform host, float x) {
        send(host, DOWN, x);
        send(host, UP, x);
    }

    /// All phases and translucent branches see just one count per physical press.
    @Test void routes() {
        try (var host = host()) {
            var samples = new ArrayList<ClickSequence>();
            var glass = BoxWidget.create().size(160, 80).hitTestPolicy(HitTestPolicy.TRANSLUCENT);
            var below = BoxWidget.create().size(160, 80);
            var parent = StackWidget.create().children(below, glass);
            Consumer<RoutedEventContext<PointerEvent>> record = cx -> {
                if (cx.event().action() == DOWN) {
                    assertEquals(cx.clickCount(), cx.clickSequence().count());
                    samples.add(cx.clickSequence());
                } else {
                    assertEquals(0, cx.clickCount());
                    assertSame(ClickSequence.NONE, cx.clickSequence());
                }
            };
            glass.onPointer(EventPhase.AT_TARGET, record);
            below.onPointer(EventPhase.AT_TARGET, record);
            parent.onPointer(EventPhase.CAPTURING, record).onPointer(EventPhase.BUBBLING, record);
            host.mount(parent);
            long first = host.nowNanos();
            for (int i = 1; i <= 3; i++) {
                host.advanceTime(Duration.ofMillis(10));
                tap(host, 20);
                assertEquals(Collections.nCopies(6, new ClickSequence(i, first + 10_000_000, host.nowNanos())), samples);
                samples.clear();
            }
            host.runtime().inputDispatcher().cancelAllInteractions();
            tap(host, 20);
            assertEquals(1, samples.getLast().count());
            parent.children(below);
            host.commit();
            parent.children(below, glass);
            host.commit();
            tap(host, 20);
            assertEquals(1, samples.getLast().count());
            host.runtime().replaceSurface();
            host.commit();
            tap(host, 20);
            assertEquals(1, samples.getLast().count());
        }
    }

    /// Immediate mode never waits for a timer and starts over at the limit or outside the gap.
    @Test void immediate() {
        try (var host = host()) {
            var counts = new ArrayList<Integer>();
            host.mount(BoxWidget.create().addGestureRecognizer(SerialTapGestureRecognizer.builder().maxTaps(3)
                    .onSerialTap(e -> counts.add(e.count())).onDoubleTap(e -> counts.add(20)).build()));
            tap(host, 20);
            assertEquals(List.of(1), counts);
            tap(host, 22);
            tap(host, 24);
            tap(host, 24);
            tap(host, 60);
            host.advanceTime(Duration.ofMillis(301));
            tap(host, 60);
            assertEquals(List.of(1, 2, 20, 3, 1, 1, 1), counts);
            assertEquals(Long.MAX_VALUE, host.runtime().nextDeadlineNanos());
        }
    }

    /// A future deadline does not keep the frame pump busy.
    @Test void exclusive() {
        try (var host = host()) {
            var ui = host.runtime();
            var counts = new ArrayList<Integer>();
            host.mount(BoxWidget.create().addGestureRecognizer(SerialTapGestureRecognizer.builder().exclusive(true)
                    .onSerialTap(e -> counts.add(e.count())).onDoubleTap(e -> counts.add(20)).build()));
            tap(host, 20);
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
            assertFalse(ui.hasPendingWork());
            assertEquals(0, ui.activeTickers());
            host.advanceTime(Duration.ofMillis(299));
            assertTrue(counts.isEmpty());
            host.advanceTime(Duration.ofMillis(1));
            assertEquals(List.of(1), counts);
            counts.clear();
            tap(host, 20);
            host.advanceTime(Duration.ofMillis(150));
            send(host, DOWN, 20);
            host.advanceTime(Duration.ofMillis(200));
            assertTrue(counts.isEmpty());
            send(host, UP, 20);
            assertEquals(List.of(2, 20), counts);
            host.advanceTime(Duration.ofMillis(500));
            assertEquals(List.of(2, 20), counts);
            assertEquals(0, ui.activeTickers());
            tap(host, 20);
            send(host, DOWN, 80);
            assertEquals(List.of(2, 20, 1), counts);
            send(host, UP, 80);
            host.advanceTime(Duration.ofMillis(300));
            assertEquals(List.of(2, 20, 1, 1), counts);
        }
    }

    /// A competing drag cancels the entire exclusive series.
    @Test void interrupted() {
        try (var host = host()) {
            var log = new ArrayList<String>();
            host.mount(BoxWidget.create().addGestureRecognizer(SerialTapGestureRecognizer.builder().exclusive(true)
                    .onSerialTap(e -> log.add("tap")).onSerialTapCancel(e -> log.add("cancel" + e.count())).build())
                    .addGestureRecognizer(DirectionalDragGestureRecognizer.free().onStart(e -> log.add("drag")).build()));
            tap(host, 20);
            send(host, DOWN, 22);
            send(host, MOVE, 60);
            send(host, UP, 60);
            host.advanceTime(Duration.ofMillis(500));
            assertEquals(List.of("cancel2", "drag"), log);
            assertEquals(Long.MAX_VALUE, host.runtime().nextDeadlineNanos());
        }
    }

    /// No delayed activation may cross a mount, disabled state, surface or focus boundary.
    @Test void invalidation() {
        for (int i = 0; i < 4; i++) try (var host = host()) {
            var ui = host.runtime();
            var child = BoxWidget.create().size(100, 60).addGestureRecognizer(SerialTapGestureRecognizer.builder()
                    .exclusive(true).onSerialTap(e -> fail("Stale tap")).build());
            var parent = StackWidget.create().children(child);
            host.mount(parent);
            tap(host, 20);
            assertNotEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());
            switch (i) {
                case 0 -> {
                    parent.children(BoxWidget.create());
                    host.commit();
                    parent.children(child);
                }
                case 1 -> parent.disabled(true);
                case 2 -> ui.replaceSurface();
                default -> ui.inputDispatcher().cancelAllInteractions();
            }
            host.commit();
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());
            host.advanceTime(Duration.ofMillis(500));
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());
            assertEquals(0, ui.activeTickers());
        }
    }
}
