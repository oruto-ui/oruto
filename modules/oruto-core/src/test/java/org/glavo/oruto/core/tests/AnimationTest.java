package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.animation.AnimationController;
import org.glavo.oruto.core.animation.AnimationGroup;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.KeyFrame;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.animation.Timeline;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Deterministic animation checks using a synthetic nanosecond clock.
@NotNullByDefault
final class AnimationTest {
    /// Cubic easing inverts time even on nonlinear curves with a flat tangent.
    @Test
    void easing() {
        assertEquals(0, Easing.EASE_IN.apply(0));
        assertEquals(1, Easing.EASE_OUT.apply(1));
        assertEquals(0.5f, Easing.EASE_IN_OUT.apply(0.5f), 1e-6f);
        assertTrue(Easing.EASE_IN.apply(0.5f) < 0.5f);
        assertTrue(Easing.EASE_OUT.apply(0.5f) > 0.5f);
        assertEquals(0.5f, Easing.cubicBezier(0, 1, 0, 0).apply(0.125f), 1e-6f);
        assertThrows(IllegalArgumentException.class, () -> Easing.cubicBezier(-1, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> Easing.cubicBezier(0, Float.NaN, 1, 1));
    }

    /// Closed-form updates agree across frame rates for all damping regimes.
    @Test
    void springs() {
        for (var spec : List.of(SpringSpec.SNAPPY, SpringSpec.BOUNCY, new SpringSpec(100, 90, 1, 0.001f))) {
            var single = new SpringState(spec, 0, 0, 10);
            var split = new SpringState(spec, 0);
            split.setTarget(10);
            single.advance(0.08f);
            for (int i = 0; i < 8; i++) split.advance(0.01f);
            assertEquals(single.position(), split.position(), 0.00001f);
            assertEquals(single.velocity(), split.velocity(), 0.0001f);
            float speed = single.velocity();
            assertTrue(speed > 0);
            single.setTarget(-1);
            assertEquals(speed, single.velocity());
            assertTrue(single.advance(0.001f) > split.position());
            assertEquals(-1, single.advance(600));
            assertTrue(single.isAtRest());
            assertEquals(0, single.velocity());
        }
        var spring = new SpringState(SpringSpec.SMOOTH, 0, 0, 1);
        assertEquals(1 - 2 / Math.E, spring.advance(1f / 12), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> spring.advance(-1));
        assertThrows(IllegalArgumentException.class, () -> new SpringSpec(20, 1, 0, 0.1f));
    }

    /// Pausing and zero speed suspend the clock without counting the elapsed gap.
    @Test
    void playback() {
        var track = new AnimationController(100);
        track.play();
        track.tick(20);
        track.tick(45);
        assertEquals(0.25f, track.value());
        track.pause();
        assertFalse(track.isActive());
        track.tick(500);
        assertEquals(0.25f, track.value());
        track.seek(0.75f);
        track.setRate(-1);
        track.play();
        track.tick(600);
        track.tick(625);
        assertEquals(0.5f, track.value());
        track.setRate(0);
        assertFalse(track.isActive());
        track.setRate(-2);
        track.tick(800);
        track.tick(825);
        assertEquals(0, track.value());
        assertFalse(track.isActive());
        track.play();
        assertEquals(1, track.value());
        assertThrows(IllegalArgumentException.class, () -> track.seek(2));
        assertThrows(IllegalArgumentException.class, () -> track.setRate(Float.NaN));
    }

    /// Crossing callbacks run in traversal order, with one-shot state scoped to a controller.
    @Test
    void timelineCues() {
        var order = new ArrayList<Integer>();
        var timeline = Timeline.of(new KeyFrame(0, 2), new KeyFrame(0.5f, 6),
                        new KeyFrame(1, 14, t -> t * t))
                .cue(0.75f, () -> order.add(3))
                .cue(0.25f, () -> order.add(1))
                .cueOnce(0.5f, () -> order.add(2));
        assertEquals(4, timeline.sample(0.25f));
        assertEquals(6, timeline.sample(0.5f));
        assertEquals(8, timeline.sample(0.75f));
        assertTrue(order.isEmpty());
        var track = new AnimationController(100, timeline);
        track.play();
        track.tick(0);
        track.tick(25);
        track.tick(100);
        track.seek(0);
        assertEquals(List.of(1, 2, 3, 3, 1), order);
        new AnimationController(100, timeline).seek(0.5f);
        assertEquals(List.of(1, 2, 3, 3, 1, 1, 2), order);
        assertThrows(IllegalArgumentException.class,
                () -> Timeline.of(new KeyFrame(0, 0), new KeyFrame(0, 1), new KeyFrame(1, 2)));
    }

    /// Nested schedules drive local progress in both directions.
    @Test
    void animationGroups() {
        var a = new AnimationController(100);
        var b = new AnimationController(200);
        var c = new AnimationController(100);
        var d = new AnimationController(100);
        var group = AnimationGroup.sequence(AnimationGroup.parallel(a, b), AnimationGroup.stagger(50, c, d));
        assertEquals(350, group.durationNanos());
        group.seek(0.25f);
        assertEquals(0.875f, a.value());
        assertEquals(0.4375f, b.value());
        assertEquals(0, c.value());
        group.seek(0.75f);
        assertEquals(1, b.value());
        assertEquals(0.625f, c.value());
        assertEquals(0.125f, d.value());
        group.setRate(-1);
        group.play();
        group.tick(0);
        group.tick(175);
        assertEquals(0.875f, a.value());
        assertEquals(0, c.value());
        assertThrows(IllegalStateException.class, a::play);
    }

    /// A bound controller requests frames only during playback and drops late cues on disposal.
    @Test
    void runtimeBinding() {
        try (var runtime = new UiRuntime()) {
            runtimeBinding(runtime);
        }
    }

    /// Exercises the same timestamp path used by the host.
    private static void runtimeBinding(UiRuntime runtime) {
        var cues = new ArrayList<Long>();
        var timeline = Timeline.of(new KeyFrame(0, 0), new KeyFrame(1, 1))
                .cue(0.5f, () -> cues.add(runtime.commitVersion()));
        AnimationController track;
        try (var scope = new EffectScope()) {
            track = new AnimationController(runtime, scope, 100, timeline);
            track.play();
            assertTrue(runtime.hasPendingWork());
            runtime.commitFrame(0);
            runtime.commitFrame(60);
            assertEquals(0.6f, track.value());
            assertEquals(List.of(runtime.commitVersion()), cues);
            track.pause();
            assertFalse(runtime.hasPendingWork());
            track.play();
            assertTrue(runtime.hasPendingWork());
        }
        assertFalse(track.isActive());
        assertFalse(runtime.hasPendingWork());
        assertThrows(IllegalStateException.class, track::play);
        try (var scope = new EffectScope()) {
            new AnimationController(runtime, scope, 100, timeline).seek(0.6f);
        }
        runtime.commitFrame(100);
        assertEquals(1, cues.size());
    }

    /// Resuming an already-registered animation notifies the idle work-pending listener.
    @Test
    void resumeNotifiesWorkPending() {
        var wakeups = new java.util.concurrent.atomic.AtomicInteger();
        try (var runtime = new UiRuntime(); var scope = new EffectScope()) {
            runtime.setWorkPendingListener(wakeups::incrementAndGet);
            var track = new AnimationController(runtime, scope, 100, Timeline.of(new KeyFrame(0, 0), new KeyFrame(1, 1)));
            assertEquals(0, wakeups.get());
            track.play();
            assertEquals(1, wakeups.get());
            runtime.commitFrame(0);
            track.setRate(0);
            runtime.commitFrame(10);
            int beforeResume = wakeups.get();
            track.setRate(1);
            assertEquals(beforeResume + 1, wakeups.get());
        }
    }
}
