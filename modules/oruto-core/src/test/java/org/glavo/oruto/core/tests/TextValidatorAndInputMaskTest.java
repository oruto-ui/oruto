package org.glavo.oruto.core.tests;

import java.util.regex.Pattern;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.InputMask;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.control.TextValidator;
import org.glavo.oruto.core.control.ValidationState;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests three-state {@link TextValidator}, {@link InputMask}, and IME composition safety in {@link TextInput}.
@NotNullByDefault
final class TextValidatorAndInputMaskTest {
    /// Verifies integerRange, doubleRange, fixup, and regex hitEnd intermediate states.
    @Test void builtInValidators() {
        var intVal = TextValidator.integerRange(-100, 100);
        assertEquals(ValidationState.INTERMEDIATE, intVal.validate(""));
        assertEquals(ValidationState.INTERMEDIATE, intVal.validate("-"));
        assertEquals(ValidationState.ACCEPTABLE, intVal.validate("42"));
        assertEquals(ValidationState.ACCEPTABLE, intVal.validate("-100"));
        assertEquals(ValidationState.INVALID, intVal.validate("abc"));
        assertEquals(ValidationState.INVALID, intVal.validate("999"));
        assertEquals("0", intVal.fixup("-"));

        var dblVal = TextValidator.doubleRange(0, 10, 2);
        assertEquals(ValidationState.INTERMEDIATE, dblVal.validate("3."));
        assertEquals(ValidationState.ACCEPTABLE, dblVal.validate("3.25"));
        assertEquals(ValidationState.INVALID, dblVal.validate("3.251"));
        assertEquals("3", dblVal.fixup("3."));

        var regex = TextValidator.regex(Pattern.compile("[A-Z]{2}-\\d{3}"));
        assertEquals(ValidationState.INTERMEDIATE, regex.validate("A"));
        assertEquals(ValidationState.INTERMEDIATE, regex.validate("AB"));
        assertEquals(ValidationState.INTERMEDIATE, regex.validate("AB-"));
        assertEquals(ValidationState.ACCEPTABLE, regex.validate("AB-123"));
        assertEquals(ValidationState.INVALID, regex.validate("12"));
    }

    /// Verifies InputMask auto-inserts literal separators and tracks INTERMEDIATE vs ACCEPTABLE.
    @Test void inputMaskDateFormat() {
        var dateMask = InputMask.of("0000-00-00");
        assertEquals("2026-12-30", dateMask.format("20261230"));
        assertEquals("20261230", dateMask.stripLiterals("2026-12-30"));
        assertEquals(ValidationState.INTERMEDIATE, dateMask.validate("2026-12"));
        assertEquals(ValidationState.ACCEPTABLE, dateMask.validate("2026-12-30"));
        assertEquals(ValidationState.INVALID, dateMask.validate("202A-12-30"));
    }

    /// Verifies TextInput rejects invalid committed edits, allows IME preedit, and applies fixup on blur.
    @Test void textInputValidationImeSafetyAndFixup() {
        var input = TextInput.of("").validator(TextValidator.doubleRange(0, 10, 2));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240, 48), 1f, Color.WHITE);
            ui.mount(input);
            ui.commitFrame(0L);

            // Intermediate edit accepted.
            input.requestText("3.");
            assertEquals("3.", input.text());
            assertEquals(ValidationState.INTERMEDIATE, input.validationStateSignal().peek());

            // Invalid edit rejected cleanly.
            input.requestText("3.abc");
            assertEquals("3.", input.text());

            // IME preedit passes uninterrupted even when containing non-numeric characters.
            input.applyTextEdit(new TextEditTransaction(input.sessionId(), input.editRevision(), 1,
                    2, 2, "", "に", 3, 3));
            assertTrue(input.hasPreedit());

            // Focus loss cancels preedit and runs fixup ("3." -> "3").
            input.focusLost();
            assertFalse(input.hasPreedit());
            assertEquals("3", input.text());
            assertEquals(ValidationState.ACCEPTABLE, input.validationStateSignal().peek());
        }
    }
}
