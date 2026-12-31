package org.glavo.oruto.core.tests;

import java.util.List;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Deterministic easing and closed-form spring math checks.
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
}
