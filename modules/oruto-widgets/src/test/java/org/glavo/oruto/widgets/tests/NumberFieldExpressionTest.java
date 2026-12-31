package org.glavo.oruto.widgets.tests;

import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.widgets.NumberFieldWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies safe arithmetic expression evaluation in {@link NumberFieldWidget}.
@NotNullByDefault
final class NumberFieldExpressionTest {
    /// Submits {@code text} through the mounted NumberField and returns its committed numeric value.
    private static double commitText(NumberFieldWidget field, Locale locale, String text) {
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 60f), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(Environment.empty().with(Environment.LOCALE, locale), field));
            ui.commitFrame(0L);
            ui.focusManager().requestFocus(new FocusTarget(field.input()), true);
            field.input().requestText(text);
            ui.commitFrame(16_000_000L);
            ui.inputDispatcher().dispatch(new KeyEvent(
                    KeyAction.DOWN, PhysicalKey.ENTER, null, null, false, "", 0, 16_000_000L));
            ui.commitFrame(32_000_000L);
            return field.value();
        }
    }

    /// Standard `+ - * / ( )` expressions evaluate accurately with BigDecimal math.
    @Test void evaluatesArithmeticExpressions() {
        assertEquals(960d, commitText(NumberFieldWidget.of(0d).fractionDigits(0, 2), Locale.US, "1920/2"), 1e-6d);
        assertEquals(250d, commitText(NumberFieldWidget.of(0d).fractionDigits(0, 2), Locale.US, "(100 + 25) * 2"), 1e-6d);
        assertEquals(-5.5d, commitText(NumberFieldWidget.of(0d).fractionDigits(0, 2), Locale.US, "-10 + 4.5"), 1e-6d);
        assertEquals(21d, commitText(NumberFieldWidget.of(0d).fractionDigits(0, 2), Locale.GERMANY, "10,5 * 2"), 1e-6d);
    }

    /// Division by zero and deeply nested parentheses fail safely without throwing.
    @Test void rejectsDivisionByZeroAndDeepNesting() {
        assertEquals(42d, commitText(NumberFieldWidget.of(42d), Locale.US, "10 / 0"), 1e-6d);
        String deep = "(".repeat(64) + "1" + ")".repeat(64);
        assertEquals(42d, commitText(NumberFieldWidget.of(42d), Locale.US, deep), 1e-6d);
    }

    /// Disabling expression evaluation rejects arithmetic expressions and keeps the prior value.
    @Test void canDisableExpressionEvaluation() {
        var field = NumberFieldWidget.of(10d).evaluateExpressions(false);
        assertFalse(field.evaluatesExpressions());
        assertEquals(10d, commitText(field, Locale.US, "100 + 50"), 1e-6d);
    }
}
