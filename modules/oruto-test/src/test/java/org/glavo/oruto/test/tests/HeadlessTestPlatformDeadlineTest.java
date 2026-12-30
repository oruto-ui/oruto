package org.glavo.oruto.test.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.input.GestureArenaEntry;
import org.glavo.oruto.core.input.GestureRecognizer;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Exact virtual-time deadlines independent of animation sampling.
@NotNullByDefault
final class HeadlessTestPlatformDeadlineTest {
    /// A quiescent mounted surface at time zero.
    private static HeadlessTestPlatform platform() {
        var host = HeadlessTestPlatform.create(new Size(100, 100), 1, Color.WHITE);
        host.mount(BoxWidget.create());
        return host;
    }

    /// Borrowing the writer must not leave the application bound to a stopped test clock.
    @Test void borrowedClock() {
        try (var owner = platform()) {
            var ui = owner.runtime();
            ui.setMonotonicClock(() -> 99);
            try (var driver = HeadlessTestPlatform.attach(ui, SceneRenderResources.EMPTY)) {
                driver.advanceTime(Duration.ofNanos(20));
                assertEquals(20, ui.deadlines().nowNanos());
            }
            assertEquals(99, ui.deadlines().nowNanos());
        }
    }

    /// A held release resolves on the exact deadline with no animation or further input.
    @Test void heldGesture() {
        try (var host = HeadlessTestPlatform.create(new Size(100, 100), 1, Color.WHITE)) {
            var ui = host.runtime();
            var calls = new ArrayList<String>();
            /// Holds a contact through release.
            @NotNullByDefault
            class Delayed implements GestureRecognizer {
                /// Keep this entry pending until the deadline.
                @Override public void onArenaEnter(GestureArenaEntry entry, PointerEvent down) {
                    entry.hold();
                    ui.deadlines().scheduleAfter(Duration.ofMillis(300), entry::release);
                }

                /// Record release before the decision.
                @Override public void onPointerEvent(GestureArenaEntry entry, PointerEvent event) {
                    calls.add(event.action().name());
                }

                /// Record the automatic sweep.
                @Override public void onAccepted(GestureArenaEntry entry) { calls.add("accepted"); }

                /// This sequence has no competing interaction.
                @Override public void onRejected(GestureArenaEntry entry) { fail("Unexpected rejection"); }

                /// Release was already delivered, so the win immediately finishes.
                @Override public void onEnded(GestureArenaEntry entry) { calls.add("ended"); }
            }
            host.mount(BoxWidget.create().addGestureRecognizer(new Delayed()));
            host.click(5, 5);
            host.advanceTime(Duration.ofMillis(299));
            assertEquals(List.of("UP"), calls);
            assertTrue(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
            assertEquals(0, ui.activeTickers());
            host.advanceTime(Duration.ofMillis(1));
            assertEquals(List.of("UP", "accepted", "ended"), calls);
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// A future alarm does not produce intermediate commits or animate the writer.
    @Test void idleUntilDeadline() {
        try (var host = platform()) {
            var ui = host.runtime();
            ui.setFrameClock(now -> now / 10);
            long version = ui.commitVersion();
            ui.deadlines().scheduleAfter(Duration.ofMillis(500), () -> {
                assertEquals(500_000_000L, ui.deadlines().nowNanos());
                ui.requestCommit(DirtyDomain.PAINT);
            });
            host.advanceTime(Duration.ofMillis(499));
            assertEquals(version, ui.commitVersion());
            assertEquals(0, ui.activeTickers());
            assertFalse(ui.hasPendingWork());
            host.advanceTime(Duration.ofMillis(1));
            assertEquals(version + 1, ui.commitVersion());
            assertEquals(50_000_000L, ui.frameTimeNanos());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Chained deadlines fire at their exact timestamps inside a single large step.
    @Test void chainedDeadlines() {
        try (var host = platform()) {
            var times = new ArrayList<Long>();
            var queue = host.runtime().deadlines();
            queue.scheduleAfter(Duration.ofMillis(500), () -> {
                times.add(host.nowNanos());
                queue.scheduleAfter(Duration.ofMillis(200), () -> times.add(host.nowNanos()));
            });
            host.advanceTime(Duration.ofSeconds(1));
            assertEquals(List.of(500_000_000L, 700_000_000L), times);
            assertEquals(1_000_000_000L, host.nowNanos());
        }
    }

    /// Waiting stops on the alarm's publication without rounding up to a frame boundary.
    @Test void awaitDeadlineCommit() {
        try (var host = platform()) {
            var ui = host.runtime();
            ui.deadlines().scheduleAt(123_456_789L, () -> ui.requestCommit(DirtyDomain.PAINT));
            host.awaitCommit(ui.commitVersion() + 1);
            assertEquals(123_456_789L, host.nowNanos());
        }
    }
}
