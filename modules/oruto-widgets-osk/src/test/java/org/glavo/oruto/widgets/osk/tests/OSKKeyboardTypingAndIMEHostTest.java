package org.glavo.oruto.widgets.osk.tests;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.ButtonMatrixWidget;
import org.glavo.oruto.widgets.NumberFieldWidget;
import org.glavo.oruto.widgets.PasswordFieldWidget;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.glavo.oruto.widgets.osk.OSKHostWidget;
import org.glavo.oruto.widgets.osk.OSKInputMethodEngine;
import org.glavo.oruto.widgets.osk.OSKInputState;
import org.glavo.oruto.widgets.osk.OSKLayouts;
import org.glavo.oruto.widgets.osk.OSKTriggerPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Headless verification of OSK focus preservation, shift reset, auto-repeat, layout switching, and password privacy.
@NotNullByDefault
final class OSKKeyboardTypingAndIMEHostTest {
    /// Creates an environment containing synthetic test fonts.
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Tests typing with one-shot shift, non-focus-stealing clicks, and auto-repeat via virtual clock.
    @Test void typingShiftAndAutoRepeat() {
        try (var host = HeadlessTestPlatform.create(new Size(800, 600), 1f, Color.WHITE)) {
            var field = TextFieldWidget.of("");
            var password = PasswordFieldWidget.of("");
            var editor = TextEditorWidget.of("").fonts(TestFonts.chain());
            var oskHost = OSKHostWidget.of(FlexWidget.create(FlexDirection.BLOCK).gap(8).children(field, password, editor))
                    .triggerPolicy(OSKTriggerPolicy.ALWAYS);
            host.mount(oskHost, env());

            assertFalse(oskHost.isVisible().peek());
            assertTrue(host.runtime().focusManager().requestFocus(new FocusTarget(field.input()), FocusOrigin.POINTER));
            host.commit();
            assertTrue(oskHost.isVisible().peek());
            assertEquals(OSKLayouts.qwerty(), oskHost.keyboard().layout());

            // Click keys via semantic bounds; target field must retain focus throughout.
            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "h"));
            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "i"));
            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "Shift"));
            host.commit();
            assertTrue(oskHost.keyboard().isShifted().peek());
            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "A"));
            host.commit();
            assertFalse(oskHost.keyboard().isShifted().peek());
            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "b"));
            host.commit();

            assertEquals("hiAb", field.text());
            assertEquals(field.input(), host.runtime().focusManager().currentFocus().widget());

            // Tap backspace once -> "hiA".
            var backspace = host.findByRoleAndName(SemanticRole.BUTTON, "Backspace");
            assertNotNull(backspace);
            host.click(backspace);
            host.commit();
            assertEquals("hiA", field.text());
            assertEquals(0, host.runtime().activeTickers());

            // Hold backspace across initial delay + multiple repeat intervals via virtual clock.
            var bounds = backspace.bounds();
            long t = host.nowNanos();
            long gen = host.runtime().surfaceGeneration();
            long ver = host.runtime().commitVersion();
            host.runtime().inputDispatcher().dispatch(new PointerEvent(
                    1, PointerKind.TOUCH, PointerAction.DOWN,
                    bounds.centerX(), bounds.centerY(), t, gen, ver));
            host.commit();
            assertEquals("hi", field.text());
            host.advanceTime(Duration.ofMillis(420 + 65 + 10));
            host.commit();
            assertEquals("", field.text());
            host.runtime().inputDispatcher().dispatch(new PointerEvent(
                    1, PointerKind.TOUCH, PointerAction.UP,
                    bounds.centerX(), bounds.centerY(), host.nowNanos(), gen, host.runtime().commitVersion()));
            host.commit();
            assertEquals(0, host.runtime().activeTickers());

            // Verify TextEditor also receives direct input from OSK without losing focus.
            assertTrue(host.runtime().focusManager().requestFocus(new FocusTarget(editor), FocusOrigin.POINTER));
            host.commit();
            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "o"));
            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "k"));
            host.commit();
            assertEquals("ok", editor.document().snapshot().fullText());
            assertEquals(editor, host.runtime().focusManager().currentFocus().widget());
        }
    }

    /// Tests automatic numeric layout selection and strict password privacy bypassing IME engines.
    @Test void numericLayoutAndPasswordPrivacy() {
        var engineCalls = new AtomicInteger();
        var spyingEngine = new OSKInputMethodEngine() {
            @Override public String id() { return "spy"; }
            @Override public String displayName() { return "Spy"; }
            @Override public OSKInputState onText(String currentPreedit, String input) {
                engineCalls.incrementAndGet();
                return new OSKInputState(currentPreedit + input, List.of("CAND"), null);
            }
            @Override public OSKInputState onBackspace(String currentPreedit) { return OSKInputState.EMPTY; }
            @Override public OSKInputState selectCandidate(String currentPreedit, int idx) {
                return OSKInputState.commit("CAND");
            }
            @Override public OSKInputState commitPreedit(String currentPreedit) {
                return OSKInputState.commit(currentPreedit);
            }
            @Override public void reset() {}
        };

        try (var host = HeadlessTestPlatform.create(new Size(800, 600), 1f, Color.WHITE)) {
            var number = NumberFieldWidget.of(0);
            var password = PasswordFieldWidget.of("");
            var oskHost = OSKHostWidget.of(FlexWidget.create(FlexDirection.BLOCK).gap(8).children(number, password))
                    .triggerPolicy(OSKTriggerPolicy.ALWAYS)
                    .inputMethods(List.of(spyingEngine));
            host.mount(oskHost, env());

            assertEquals(IMEInputMode.NUMERIC, number.input().imeInputOptions().mode());
            assertTrue(host.runtime().focusManager().requestFocus(new FocusTarget(number.input()), FocusOrigin.POINTER));
            host.commit();
            assertEquals(OSKLayouts.numeric(), oskHost.keyboard().layout());

            // Switching to password resets layout to QWERTY and bypasses the spying IME completely.
            assertTrue(host.runtime().focusManager().requestFocus(new FocusTarget(password.input()), FocusOrigin.POINTER));
            host.commit();
            assertEquals(OSKLayouts.qwerty(), oskHost.keyboard().layout());
            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "a"));
            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "b"));
            host.commit();

            assertEquals(0, engineCalls.get());
            assertTrue(oskHost.keyboard().candidates().peek().isEmpty());
            assertTrue(oskHost.keyboard().preedit().peek().isEmpty());
            assertEquals("ab", password.text());
        }
    }

    /// Verifies that the keyboard grid is backed by a single {@link ButtonMatrixWidget} rather than
    /// 50+ nested keycap widgets and still avoids stealing focus on activation.
    @Test void singleButtonMatrixBacksKeyboardGrid() {
        try (var host = HeadlessTestPlatform.create(new Size(800, 600), 1f, Color.WHITE)) {
            var field = TextFieldWidget.of("");
            var oskHost = OSKHostWidget.of(field).triggerPolicy(OSKTriggerPolicy.ALWAYS);
            host.mount(oskHost, env());
            assertTrue(host.runtime().focusManager().requestFocus(new FocusTarget(field.input()), FocusOrigin.POINTER));
            host.commit();

            var counts = new int[2]; // [0] ButtonMatrixWidget count, [1] total descendant count
            countSubtree(oskHost.keyboard(), counts);
            assertEquals(1, counts[0], "Keyboard key grid must use a single ButtonMatrixWidget");
            assertTrue(counts[1] < 16, "Expected compact widget tree without 50+ keycaps, got " + counts[1]);

            host.click(host.findByRoleAndName(SemanticRole.BUTTON, "z"));
            host.commit();
            assertEquals("z", field.text());
            assertEquals(field.input(), host.runtime().focusManager().currentFocus().widget());
        }
    }

    /// Counts {@link ButtonMatrixWidget} instances and total widgets in a subtree.
    private static void countSubtree(Widget root, int[] counts) {
        counts[1]++;
        if (root instanceof ButtonMatrixWidget) counts[0]++;
        for (var child : root.children()) {
            countSubtree(child, counts);
        }
    }
}
