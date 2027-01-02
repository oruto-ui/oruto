package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.NumberFieldStepMode;
import org.glavo.oruto.widgets.NumberFieldWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link NumberFieldStepMode#CURSOR_DIGIT}, fixed zero-padded digit columns,
/// exact {@code BigDecimal} stepping, carry/borrow, clamping, Left/Right navigation, and rotary detents.
@NotNullByDefault
final class NumberFieldCursorDigitTest {
    /// Dispatches a single key-down event to {@code ui}.
    private static void pressKey(UIRuntime ui, PhysicalKey key) {
        ui.inputDispatcher().dispatchConsumed(
                new KeyEvent(KeyAction.DOWN, key, null, null, false, null, 0, 0L));
    }

    /// Exact BigDecimal stepping across integer and fractional digits with carry/borrow and zero IEEE-754 drift.
    @Test void exactDecimalSteppingAndCarryBorrow() {
        var field = NumberFieldWidget.of(0.0)
                .range(0.0, 9999.999)
                .fixedWidthDigits(4, 3)
                .stepMode(NumberFieldStepMode.CURSOR_DIGIT);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(260, 48), 1f, Color.WHITE);
            ui.mount(field);
            ui.commitFrame(0L);
            assertEquals("0000.000", field.input().text());
            assertEquals(0, field.digitExponent());

            ui.focusManager().requestFocus(new FocusTarget(field.input(), null), false);
            ui.commitFrame(16_000_000L);

            // Step hundreds digit (+100 twice).
            pressKey(ui, PhysicalKey.LEFT);
            pressKey(ui, PhysicalKey.LEFT);
            assertEquals(2, field.digitExponent());
            pressKey(ui, PhysicalKey.UP);
            pressKey(ui, PhysicalKey.UP);
            assertEquals(200.0, field.value());
            ui.commitFrame(32_000_000L);
            assertEquals("0200.000", field.input().text());

            // Move right across decimal point to tenths (-1), hundredths (-2), thousandths (-3).
            pressKey(ui, PhysicalKey.RIGHT); // 10^1
            pressKey(ui, PhysicalKey.RIGHT); // 10^0
            pressKey(ui, PhysicalKey.RIGHT); // 10^-1 (skipped '.')
            assertEquals(-1, field.digitExponent());
            pressKey(ui, PhysicalKey.UP);
            pressKey(ui, PhysicalKey.UP);
            pressKey(ui, PhysicalKey.UP);
            assertEquals(200.3, field.value()); // Exact decimal, never 200.30000000000004.

            pressKey(ui, PhysicalKey.RIGHT); // 10^-2
            pressKey(ui, PhysicalKey.RIGHT); // 10^-3
            assertEquals(-3, field.digitExponent());
            // Cannot move past lowest fractional digit.
            pressKey(ui, PhysicalKey.RIGHT);
            assertEquals(-3, field.digitExponent());

            pressKey(ui, PhysicalKey.UP);
            assertEquals(200.301, field.value());
            ui.commitFrame(48_000_000L);
            assertEquals("0200.301", field.input().text());

            // Borrow across decimal point: 200.301 -> 199.301 -> 199.201.
            field.digitExponent(0);
            pressKey(ui, PhysicalKey.DOWN);
            assertEquals(199.301, field.value());
            field.digitExponent(-1);
            pressKey(ui, PhysicalKey.DOWN);
            assertEquals(199.201, field.value());
        }
    }

    /// Strict clamping at [min, max] when stepping past range bounds.
    @Test void clampsStrictlyAtMinAndMax() {
        var field = NumberFieldWidget.of(9950.0)
                .range(0.0, 9999.999)
                .fixedWidthDigits(4, 3)
                .stepMode(NumberFieldStepMode.CURSOR_DIGIT)
                .digitExponent(2);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(260, 48), 1f, Color.WHITE);
            ui.mount(field);
            ui.commitFrame(0L);
            assertTrue(field.handleEditStep(null, 1));
            assertEquals(9999.999, field.value());

            field.digitExponent(4); // Clamped to max integer digit (3).
            assertEquals(3, field.digitExponent());
            assertTrue(field.handleEditStep(null, -10));
            assertEquals(0.0, field.value());
        }
    }

    /// Fractional rotary detents accumulate cleanly before stepping the selected digit.
    @Test void rotaryDeltaAccumulatesDetents() {
        var field = NumberFieldWidget.of(10.0)
                .range(0.0, 100.0)
                .fixedWidthDigits(3, 2)
                .stepMode(NumberFieldStepMode.CURSOR_DIGIT)
                .digitExponent(-2);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240, 48), 1f, Color.WHITE);
            ui.mount(field);
            ui.commitFrame(0L);

            assertTrue(field.handleRotaryDelta(null, 0.4f));
            assertEquals(10.0, field.value());
            assertTrue(field.handleRotaryDelta(null, 0.7f));
            assertEquals(10.01, field.value());
            assertTrue(field.handleRotaryDelta(null, 2.0f));
            assertEquals(10.03, field.value());
            assertTrue(field.handleRotaryDelta(null, -1.0f));
            assertEquals(10.02, field.value());
        }
    }

    /// Backward compatibility of adaptiveStep(boolean) and NumberField spec builder.
    @Test void adaptiveStepMapsToStepMode() {
        var field = NumberFieldWidget.of(10.0).adaptiveStep(true);
        assertTrue(field.isAdaptiveStep());
        assertEquals(NumberFieldStepMode.ADAPTIVE_DECADE, field.stepMode());

        field.adaptiveStep(false);
        assertFalse(field.isAdaptiveStep());
        assertEquals(NumberFieldStepMode.FIXED, field.stepMode());

        var spec = NumberField.of(25.5)
                .range(0.0, 9999.999)
                .stepMode(NumberFieldStepMode.CURSOR_DIGIT)
                .fixedWidthDigits(4, 3);
        var widget = assertInstanceOf(NumberFieldWidget.class, spec.materialize());
        assertEquals(NumberFieldStepMode.CURSOR_DIGIT, widget.stepMode());
        assertEquals(4, widget.fixedIntegerDigits());
        assertEquals(3, widget.fixedFractionDigits());
    }
}
