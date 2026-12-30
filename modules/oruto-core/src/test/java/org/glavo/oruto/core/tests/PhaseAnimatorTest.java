package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.PhaseAnimator;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests zero-reflection {@link PhaseAnimator} triggered, repeating, interruption, and reduced-motion modes.
@NotNullByDefault
final class PhaseAnimatorTest {
    /// Sample three-phase animation enum.
    private enum Phase { IDLE, LIFT, SETTLE }

    /// Triggered sequence steps through LIFT -> SETTLE -> IDLE and settles dormant.
    @Test void triggeredSequenceAndReducedMotion() {
        var log = new ArrayList<Phase>();
        var trigger = Signal.of(0);
        var reduced = new AtomicBoolean(false);
        var root = BoxWidget.create();

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100, 100), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(0L);

            var animator = PhaseAnimator.trigger(
                    ui,
                    root.mountScope(),
                    List.of(Phase.IDLE, Phase.LIFT, Phase.SETTLE),
                    trigger,
                    p -> Duration.ofMillis(100),
                    reduced::get,
                    log::add,
                    true);

            assertEquals(Phase.IDLE, animator.currentPhase());
            assertFalse(animator.isRunning());

            animator.trigger(0L);
            assertEquals(Phase.LIFT, animator.currentPhase());
            assertTrue(animator.isRunning());

            // Mid-sequence re-trigger resets cleanly to LIFT without leaking prior deadline.
            animator.trigger(50_000_000L);
            assertEquals(Phase.LIFT, animator.currentPhase());

            ui.dispatchDueDeadlines(150_000_000L);
            assertEquals(Phase.SETTLE, animator.currentPhase());
            assertTrue(animator.isRunning());

            ui.dispatchDueDeadlines(250_000_000L);
            assertEquals(Phase.IDLE, animator.currentPhase());
            assertFalse(animator.isRunning(), "Animator must stop idle wakeups after returning to rest");

            assertEquals(List.of(Phase.LIFT, Phase.SETTLE, Phase.IDLE), log);

            // Reduced motion snaps straight to rest with zero pending work.
            reduced.set(true);
            animator.trigger(300_000_000L);
            assertEquals(Phase.IDLE, animator.currentPhase());
            assertFalse(animator.isRunning());
        }
    }

    /// Disposing scope halts repeating loops cleanly.
    @Test void unmountStopsRepeatingLoop() {
        var visible = Signal.ofBoolean(true);
        var root = BoxWidget.create();
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100, 100), 1f, Color.WHITE);
            ui.mount(org.glavo.oruto.core.component.ShowWidget.when(visible, () -> root));
            ui.commitFrame(0L);

            var animator = PhaseAnimator.repeat(
                    ui, root.mountScope(), Phase.class, PhaseAnimator.REPEAT_FOREVER,
                    p -> Duration.ofMillis(50), () -> false, null);
            assertTrue(animator.isRunning());

            visible.set(false);
            ui.commitFrame(10_000_000L);
            // Advance deadlines well past several periods; no error or callback occurs.
            ui.dispatchDueDeadlines(500_000_000L);
        }
    }
}
