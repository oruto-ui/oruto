package org.glavo.oruto.scene.tests;

import org.glavo.oruto.scene.composition.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Independent physical, timing and interruption checks for scalar composition channels.
@NotNullByDefault
final class CompositionSpringAndMotionTest {
    /// One traversal in nanoseconds.
    private static final long SECOND = 1_000_000_000L;
    /// Constant slope for exact velocity checks.
    private static final CompositionCurve LINEAR = new CompositionCurve.Linear();
    /// Two distinct negative roots with non-unit mass.
    private static final CompositionSpring OVERDAMPED = new CompositionSpring(44, 36, 2.5f, .001f);

    /// Returns acceleration from the original differential equation.
    private static double acceleration(CompositionSpring physics, double position, double velocity, double target) {
        return (physics.stiffness() * (target - position) - physics.damping() * velocity) / physics.mass();
    }

    /// Compares absolute-time position and velocity with fourth-order Runge-Kutta integration.
    @Test void analyticalSolution() {
        for (var physics : List.of(CompositionSpring.BOUNCY, CompositionSpring.SMOOTH,
                CompositionSpring.SNAPPY, OVERDAMPED)) {
            float from = -1.25f, target = 2.5f, initial = -1.75f;
            double x = from, v = initial, dt = .00001;
            for (int i = 0; i < 100_000; i++) {
                if (i % 500 == 0) {
                    assertEquals(x, physics.evaluatePosition(from, target, initial, i * dt), 1e-5);
                    assertEquals(v, physics.evaluateVelocity(from, target, initial, i * dt), 1e-5);
                }
                double a1 = acceleration(physics, x, v, target);
                double v2 = v + a1 * dt / 2;
                double a2 = acceleration(physics, x + v * dt / 2, v2, target);
                double v3 = v + a2 * dt / 2;
                double a3 = acceleration(physics, x + v2 * dt / 2, v3, target);
                double v4 = v + a3 * dt;
                double a4 = acceleration(physics, x + v3 * dt, v4, target);
                x += (v + 2 * v2 + 2 * v3 + v4) * dt / 6;
                v += (a1 + 2 * a2 + 2 * a3 + a4) * dt / 6;
            }
        }
    }

    /// Passing through equilibrium at speed is not rest.
    @Test void crossing() {
        var spring = new ScalarMotion.Spring(0, 1, 0, 0, CompositionSpring.BOUNCY);
        double frequency = Math.sqrt(225 - 36);
        long crossing = Math.round((Math.PI / 2 + Math.atan(6 / frequency)) / frequency * SECOND);
        assertEquals(1, spring.sample(crossing), 1e-6);
        assertTrue(spring.velocityAt(crossing) > 1);
        assertTrue(spring.isActiveAt(crossing));
        assertTrue(spring.sample(crossing + 10_000_000) > 1);
    }

    /// Conservative cutoffs satisfy both rest criteria and deliver exact final values.
    @Test void settling() {
        for (var physics : List.of(CompositionSpring.BOUNCY, CompositionSpring.SMOOTH,
                CompositionSpring.SNAPPY, OVERDAMPED)) {
            var spring = new ScalarMotion.Spring(0, 1, 3, 17, physics);
            long duration = spring.settlingDurationNanos();
            assertTrue(duration > 0 && duration < 30 * SECOND);
            assertEquals(0, spring.sample(16));
            assertEquals(0, spring.velocityAt(16));
            assertEquals(3, spring.velocityAt(17));
            assertTrue(spring.isActiveAt(16 + duration));
            assertFalse(spring.isActiveAt(17 + duration));
            assertEquals(1, spring.sample(17 + duration));
            assertEquals(0, spring.velocityAt(17 + duration));
            assertEquals(0, physics.settlingDurationNanos(0, .0001f, -.0001f));
            for (int i = 0; i < 100; i++) {
                double t = duration * 1e-9 + i * .01;
                assertEquals(1, physics.evaluatePosition(0, 1, 3, t), physics.restThreshold());
                assertEquals(0, physics.evaluateVelocity(0, 1, 3, t), physics.restThreshold());
            }
        }
        var slow = new CompositionSpring(1, 1e-8f, 1, .001f);
        assertEquals(30 * SECOND, slow.settlingDurationNanos(0, 1, 0));
    }

    /// Redirecting a moving channel preserves position and velocity at the replacement's origin.
    @Test void interruptions() {
        var first = new ScalarMotion.Spring(0, 20, 0, 0, CompositionSpring.BOUNCY);
        long now = SECOND / 10;
        var spring = first.redirectToSpring(-10, now, CompositionSpring.SNAPPY);
        var tween = first.redirectToTween(-10, now, SECOND / 4, CompositionCurve.CubicBezier.EASE);
        var back = first.redirectToTween(first.sample(now), now, SECOND / 4, LINEAR);
        for (var replacement : List.of(spring, tween, back)) {
            assertEquals(first.sample(now), replacement.sample(now));
            assertEquals(first.velocityAt(now), replacement.velocityAt(now), 1e-4);
            assertTrue(replacement.sample(now + 1_000_000) > first.sample(now));
            assertEquals(replacement.endpointValue(), replacement.sample(10 * SECOND));
        }
        var reversal = tween.redirectToSpring(30, now * 2, CompositionSpring.SMOOTH);
        assertEquals(tween.sample(now * 2), reversal.sample(now * 2));
        assertEquals(tween.velocityAt(now * 2), reversal.velocityAt(now * 2));
        assertEquals(new ScalarMotion.Constant(20), first.redirectToSpring(20, 10 * SECOND, CompositionSpring.SMOOTH));
        assertEquals(new ScalarMotion.Constant(6), tween.redirectToTween(6, now, 0, LINEAR));
    }

    /// Reversal applies to velocity as well as progress.
    @Test void tweenVelocity() {
        var ping = new ScalarMotion.Tween(1, 5, 0, SECOND, LINEAR, CompositionRepeat.PING_PONG);
        assertEquals(0, ping.velocityAt(-1));
        assertEquals(4, ping.velocityAt(SECOND / 4));
        assertEquals(-4, ping.velocityAt(SECOND + SECOND / 4));
        assertEquals(4, ping.sample(SECOND + SECOND / 4));
        assertEquals(1, ping.endpointValue());
        var once = new ScalarMotion.Tween(1, 5, 0, SECOND, LINEAR, CompositionRepeat.ONCE, 2);
        assertEquals(12, once.velocityAt(0));
        assertEquals(4, once.sample(SECOND / 2));
        assertEquals(2, once.velocityAt(SECOND / 2));
        assertEquals(0, once.velocityAt(SECOND));
    }

    /// Stop lists are immutable snapshots and reverse playback uses the outgoing segment.
    @Test void keyframes() {
        var stops = new ArrayList<>(List.of(new ScalarMotion.Keyframe(0, 1, LINEAR),
                new ScalarMotion.Keyframe(.25f, 3, LINEAR), new ScalarMotion.Keyframe(1, 0, LINEAR)));
        var once = new ScalarMotion.Keyframes(stops, 0, SECOND, CompositionRepeat.ONCE);
        var loop = new ScalarMotion.Keyframes(stops, 0, SECOND, CompositionRepeat.LOOP);
        var ping = new ScalarMotion.Keyframes(stops, 0, SECOND, CompositionRepeat.PING_PONG);
        stops.clear();
        assertEquals(1, once.sample(-1));
        assertEquals(2, once.sample(SECOND / 8));
        assertEquals(8, once.velocityAt(SECOND / 8));
        assertEquals(3, once.sample(SECOND / 4));
        assertEquals(-4, once.velocityAt(SECOND / 4));
        assertEquals(0, once.sample(SECOND));
        assertFalse(once.isActiveAt(SECOND));
        assertEquals(0, once.velocityAt(SECOND));
        assertEquals(1, loop.sample(SECOND));
        assertEquals(2, loop.sample(SECOND + SECOND / 8));
        assertEquals(1, loop.endpointValue());
        assertEquals(1, ping.sample(SECOND + SECOND / 4));
        assertEquals(4, ping.velocityAt(SECOND + SECOND / 4));
        assertEquals(-8, ping.velocityAt(SECOND + 3 * SECOND / 4));
        assertEquals(1, ping.endpointValue());
        assertTrue(ping.isActiveAt(10 * SECOND));
        assertEquals(once, new ScalarMotion.Keyframes(once.stops(), 0, SECOND, CompositionRepeat.ONCE));
    }

    /// Cubic segment velocity follows the ratio of derivatives in parameter space.
    @Test void cubicKeyframes() {
        var curve = new CompositionCurve.CubicBezier(.25f, 0, .75f, 1);
        var motion = new ScalarMotion.Keyframes(List.of(new ScalarMotion.Keyframe(0, 1, curve),
                new ScalarMotion.Keyframe(1, 4, LINEAR)), 0, SECOND, CompositionRepeat.ONCE);
        assertEquals(2.5f, motion.sample(SECOND / 2));
        assertEquals(4, motion.velocityAt(SECOND / 2));
        assertEquals(0, motion.velocityAt(0));
    }

    /// Invalid coefficients, positions, durations and stop sequences fail before publication.
    @Test void validation() {
        assertThrows(IllegalArgumentException.class, () -> new CompositionSpring(1, 0, 1, .001f));
        assertThrows(IllegalArgumentException.class, () -> new CompositionSpring(1, 1, Float.POSITIVE_INFINITY, 1));
        assertThrows(IllegalArgumentException.class, () -> new ScalarMotion.Constant(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> new ScalarMotion.Tween(0, 1, 0, 0, LINEAR, CompositionRepeat.LOOP));
        var start = new ScalarMotion.Keyframe(0, 0, LINEAR);
        var end = new ScalarMotion.Keyframe(1, 1, LINEAR);
        assertThrows(IllegalArgumentException.class, () ->
                new ScalarMotion.Keyframes(List.of(start, start, end), 0, SECOND, CompositionRepeat.ONCE));
        assertThrows(IllegalArgumentException.class, () ->
                new ScalarMotion.Keyframes(List.of(end), 0, SECOND, CompositionRepeat.ONCE));
    }
}
