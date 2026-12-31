package org.glavo.oruto.widgets.osk.tests;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.osk.OSKHostWidget;
import org.glavo.oruto.widgets.osk.OSKInputMethodEngine;
import org.glavo.oruto.widgets.osk.OSKInputState;
import org.glavo.oruto.widgets.osk.OSKTriggerPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies pluggable pure-Java IME preedit delivery and candidate strip selection.
@NotNullByDefault
final class OSKInputMethodCandidateBarTest {
    /// Deterministic mock Pinyin engine mapping `"ni"` -> `["\u4f60", "\u6ce5", "\u62df"]`.
    @NotNullByDefault
    private static final class MockPinyinEngine implements OSKInputMethodEngine {
        /// Stable identifier.
        @Override public String id() { return "mock-pinyin"; }
        /// Display name.
        @Override public String displayName() { return "Pinyin"; }

        /// Computes candidate list for accumulated Latin input.
        @Override public OSKInputState onText(String currentPreedit, String input) {
            String next = currentPreedit + input;
            return stateFor(next);
        }

        /// Removes the last character from the preedit buffer.
        @Override public OSKInputState onBackspace(String currentPreedit) {
            if (currentPreedit.isEmpty()) {
                return OSKInputState.EMPTY;
            }
            return stateFor(currentPreedit.substring(0, currentPreedit.length() - 1));
        }

        /// Commits the chosen candidate word.
        @Override public OSKInputState selectCandidate(String currentPreedit, int candidateIndex) {
            var candidates = stateFor(currentPreedit).candidates();
            if (candidateIndex < 0 || candidateIndex >= candidates.size()) {
                return OSKInputState.EMPTY;
            }
            return OSKInputState.commit(candidates.get(candidateIndex));
        }

        /// Commits pending raw preedit verbatim.
        @Override public OSKInputState commitPreedit(String currentPreedit) {
            return currentPreedit.isEmpty() ? OSKInputState.EMPTY : OSKInputState.commit(currentPreedit);
        }

        /// Stateless no-op reset.
        @Override public void reset() {}

        /// Maps preedit strings to mock candidates.
        private static OSKInputState stateFor(String preedit) {
            if (preedit.isEmpty()) {
                return OSKInputState.EMPTY;
            }
            List<String> candidates = "ni".equals(preedit)
                    ? List.of("\u4f60", "\u6ce5", "\u62df")
                    : List.of(preedit);
            return new OSKInputState(preedit, candidates, null);
        }
    }

    /// Typing `"n"`, `"i"` displays candidates and clicking `"\u4f60"` commits it cleanly.
    @Test void preeditAndCandidateSelection() {
        try (var host = HeadlessTestPlatform.create(new Size(800, 600), 1f, Color.WHITE)) {
            var field = TextFieldWidget.of("");
            var oskHost = OSKHostWidget.of(field)
                    .triggerPolicy(OSKTriggerPolicy.ALWAYS)
                    .inputMethods(List.of(new MockPinyinEngine()));
            host.mount(oskHost, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));

            assertTrue(host.runtime().focusManager().requestFocus(new FocusTarget(field.input()), FocusOrigin.POINTER));
            host.commit();

            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "n"));
            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "i"));
            host.commit();

            assertEquals("ni", oskHost.keyboard().preedit().peek());
            assertEquals(List.of("\u4f60", "\u6ce5", "\u62df"), oskHost.keyboard().candidates().peek());
            assertTrue(field.input().hasPreedit());
            assertEquals("ni", field.input().displayText());

            var candidate = host.findByRoleAndName(SemanticRole.BUTTON, "\u4f60");
            assertNotNull(candidate);
            host.click(candidate);
            host.commit();

            assertEquals("", oskHost.keyboard().preedit().peek());
            assertTrue(oskHost.keyboard().candidates().peek().isEmpty());
            assertFalse(field.input().hasPreedit());
            assertEquals("\u4f60", field.text());
            assertEquals(field.input(), host.runtime().focusManager().currentFocus().widget());
        }
    }
}
