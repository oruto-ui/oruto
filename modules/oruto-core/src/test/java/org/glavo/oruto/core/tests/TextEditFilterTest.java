package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.TextEditChange;
import org.glavo.oruto.core.control.TextEditFilter;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Comprehensive tests for Slice 108C {@link TextEditFilter} and IME preedit safety.
@NotNullByDefault
final class TextEditFilterTest {
    private static TextInput mountInput(UIRuntime ui, TextEditFilter filter) {
        var input = TextInput.of("").editFilter(filter);
        var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
        ui.configureViewport(new Size(300f, 60f), 1f, Color.WHITE);
        ui.mount(input, env);
        ui.commitFrame(0);
        return input;
    }

    private static void commitText(TextInput input, String text) {
        input.applyIMEEvent(new IMEEvent(
                IMEEventKind.COMMIT, text, -1, -1, List.of(), text.length(), text.length()));
    }

    @Test
    void uppercaseAndDigitsOnlyFiltersRewriteCommittedEditsWithValidCaret() {
        try (var ui = new UIRuntime()) {
            var input = mountInput(ui, TextEditFilter.uppercase(Locale.ROOT));
            commitText(input, "hello");
            assertEquals("HELLO", input.text());
            assertEquals(5, input.selectionEndUTF16());
        }

        try (var ui = new UIRuntime()) {
            var input = mountInput(ui, TextEditFilter.digitsOnly());
            commitText(input, "12a-34b");
            assertEquals("1234", input.text());
            assertEquals(4, input.selectionEndUTF16());
        }
    }

    @Test
    void returningNullRejectsEditWithoutMutatingDocument() {
        try (var ui = new UIRuntime()) {
            var input = mountInput(ui, change -> change.newText().contains("bad") ? null : change);
            commitText(input, "ok");
            assertEquals("ok", input.text());
            commitText(input, "bad");
            assertEquals("ok", input.text());
            assertEquals(2, input.selectionEndUTF16());
        }
    }

    @Test
    void imePreeditBypassesEditFilterUntilCommit() {
        try (var ui = new UIRuntime()) {
            var filter = TextEditFilter.uppercase(Locale.ROOT).andThen(TextEditFilter.digitsOnly());
            var input = mountInput(ui, filter);
            // Active IME composition containing letters must pass untouched.
            input.applyIMEEvent(new IMEEvent(
                    IMEEventKind.UPDATE_PREEDIT, "nihao", -1, -1, List.of(), 5, 5));
            assertTrue(input.hasPreedit(), "Preedit composition must not be rejected by digitsOnly filter");
            assertEquals("", input.text(), "Committed text stays empty until IME commits");

            // When final commit arrives, the filter applies to the committed text.
            input.applyIMEEvent(new IMEEvent(
                    IMEEventKind.COMMIT, "ab12cd", -1, -1, List.of(), 6, 6));
            assertFalse(input.hasPreedit());
            assertEquals("12", input.text());
        }
    }

    @Test
    void maxLengthNeverSplitsSurrogatePairEmoji() {
        var filter = TextEditFilter.maxLength(3);
        var change = new TextEditChange("", 0, 0, "ab😀", 4, 4);
        var filtered = filter.filter(change);
        assertNotNull(filtered);
        assertEquals("ab", filtered.newText(), "Surrogate pair spanning index 2..3 must not be split");
    }
}
