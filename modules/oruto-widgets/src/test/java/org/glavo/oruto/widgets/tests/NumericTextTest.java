package org.glavo.oruto.widgets.tests;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.NumericRollDirection;
import org.glavo.oruto.widgets.NumericTextWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link NumericTextWidget} diffing, direction inference, interruption, reduced motion, and text scaling.
@NotNullByDefault
final class NumericTextTest {
    /// Rolling up/down, mid-flight retargeting, settling to dormant, and semanticName parity.
    @Test void rollsDigitsAndSettlesCleanly() {
        var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
        var numeric = NumericTextWidget.of("99%");
        var ui = HeadlessTestPlatform.create(new Size(320, 120), 1f, Color.WHITE);
        ui.runtime().mount(ColumnWidget.create().children(numeric), env);
        ui.runtime().commitFrame(0L);
        assertEquals("99%", numeric.semanticName());
        assertFalse(numeric.isAnimating());

        // Increase 99% -> 100%: rolls upward and becomes active.
        numeric.setText("100%");
        assertEquals("100%", numeric.semanticName());
        assertEquals(1, numeric.lastDirection());
        assertTrue(numeric.isAnimating());

        // Mid-flight interruption stays valid and reverses downward on decrease.
        numeric.tick(16_000_000L);
        numeric.setText("95%");
        assertEquals("95%", numeric.semanticName());
        assertEquals(-1, numeric.lastDirection());
        assertTrue(numeric.isAnimating());

        // Advancing ticks settles all springs cleanly to zero idle wakeups.
        long t = 32_000_000L;
        for (int i = 0; i < 60 && numeric.isAnimating(); i++) {
            numeric.tick(t);
            t += 16_000_000L;
        }
        assertFalse(numeric.isAnimating(), "NumericText must settle to dormant");
        assertFalse(numeric.isActive());

        // Explicit DOWN/UP overrides.
        numeric.rollDirection(NumericRollDirection.UP);
        numeric.setText("10%");
        assertEquals(1, numeric.lastDirection());
    }

    /// Respects REDUCED_MOTION and scales measured dimensions under Environment.TEXT_SCALE.
    @Test void reducedMotionAndTextScale() {
        var baseEnv = Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.REDUCED_MOTION, true);
        var numeric = NumericTextWidget.of("42");
        var provider = new EnvironmentProvider(baseEnv, ColumnWidget.create().children(numeric));
        var ui = HeadlessTestPlatform.create(new Size(320, 120), 1f, Color.WHITE);
        ui.runtime().mount(provider, baseEnv);
        ui.runtime().commitFrame(1L);

        float w1 = Objects.requireNonNull(numeric.layoutGeometry()).logicalBounds().width();
        numeric.setText("99");
        assertFalse(numeric.isAnimating(), "REDUCED_MOTION must snap immediately");

        provider.setOverrides(baseEnv.with(Environment.TEXT_SCALE, 1.5f));
        ui.runtime().commitFrame(2L);
        float w2 = Objects.requireNonNull(numeric.layoutGeometry()).logicalBounds().width();
        assertTrue(w2 > w1, "NumericText should grow with TEXT_SCALE: " + w1 + " -> " + w2);
    }
}
