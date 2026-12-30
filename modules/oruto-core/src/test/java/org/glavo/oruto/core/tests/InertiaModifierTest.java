package org.glavo.oruto.core.tests;

import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.scroll.InertiaModifier;
import org.glavo.oruto.core.scroll.InertiaOutcome;
import org.glavo.oruto.core.scroll.ScrollMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link InertiaModifier} range snapping and chaining contracts.
@NotNullByDefault
final class InertiaModifierTest {
    /// restingRange redirects targets inside `[min, max]` and returns null outside.
    @Test void restingRangeAndChaining() {
        var metrics = new ScrollMetrics(50d, 0d, 500d, 200d, 700d);
        var mod1 = InertiaModifier.restingRange(40d, 160d, 200d, SpringSpec.SNAPPY);
        var mod2 = InertiaModifier.restingRange(250d, 350d, 300d, SpringSpec.SMOOTH);
        var chained = InertiaModifier.chain(mod1, mod2);

        InertiaOutcome hit1 = chained.modify(metrics, 0d, 90d, 120d);
        assertNotNull(hit1);
        assertEquals(200d, hit1.targetOffset(), 1e-6d);
        assertSame(SpringSpec.SNAPPY, hit1.spring());

        assertNull(chained.modify(metrics, 0d, 20d, 30d));

        InertiaOutcome hit2 = chained.modify(metrics, 0d, 300d, 80d);
        assertNotNull(hit2);
        assertEquals(300d, hit2.targetOffset(), 1e-6d);
        assertSame(SpringSpec.SMOOTH, hit2.spring());
    }

    /// Rejects invalid range definitions and non-finite outcomes.
    @Test void rejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class,
                () -> InertiaModifier.restingRange(100d, 50d, 0d, null));
        assertThrows(IllegalArgumentException.class,
                () -> new InertiaOutcome(Double.NaN, null));
    }
}
