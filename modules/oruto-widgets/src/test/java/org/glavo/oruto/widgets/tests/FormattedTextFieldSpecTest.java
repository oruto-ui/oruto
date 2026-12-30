package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.FormatterCommitPolicy;
import org.glavo.oruto.core.control.TextFormatter;
import org.glavo.oruto.core.control.ValidationState;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.FormattedTextController;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Tests Slice 108C {@link FormattedTextController} and declarative {@code UI.formattedTextField}.
@NotNullByDefault
final class FormattedTextFieldSpecTest {
    private static Environment testEnv() {
        return Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Theme.KEY, Themes.light());
    }

    @Test
    void formattedTextFieldSpecMaterializesIndependently() {
        var fmt = TextFormatter.integerRange(0, 100);
        Signal<@Nullable Integer> value = Signal.of(42);
        var spec = TextField.formatted(fmt, value, value::set);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 200f), 1f, Color.WHITE);
            var root = Flex.column(spec, spec).materialize();
            ui.mount(root, testEnv());
            ui.commitFrame(0);
            assertEquals(2, root.children().size());
            assertNotSame(root.children().get(0), root.children().get(1));
            assertEquals("42", ((TextFieldWidget) root.children().get(0)).text());
            assertEquals("42", ((TextFieldWidget) root.children().get(1)).text());
        }
    }

    @Test
    void controllerHandsOffAcrossSwitchAndHandlesDraftCommitRevert() {
        var fmt = TextFormatter.integerRange(-100, 100)
                .commitPolicy(FormatterCommitPolicy.ON_COMMIT_OR_BLUR);
        var controller = new FormattedTextController<>(fmt, 10);
        var branch = Signal.of("A");

        var tree = Switch.of(branch, k -> TextField.formatted(controller, fmt).placeholder(k));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 120f), 1f, Color.WHITE);
            var root = tree.materialize();
            ui.mount(root, testEnv());
            ui.commitFrame(0);

            assertTrue(controller.isAttached());
            // Typing intermediate draft "-" must NOT change committed value or throw.
            controller.updateDraft("-");
            assertEquals(10, controller.value());
            assertEquals(ValidationState.INTERMEDIATE, controller.validationStateSignal().peek());
            assertTrue(controller.dirtySignal().peek());

            // Switching branch hands controller off cleanly while preserving typed value.
            branch.set("B");
            ui.commitFrame(16_000_000L);
            assertTrue(controller.isAttached());
            assertEquals(10, controller.value());

            // Valid draft commits cleanly and canonicalizes.
            controller.updateDraft("007");
            assertEquals(10, controller.value(), "ON_COMMIT_OR_BLUR waits for commit()");
            controller.commit();
            assertEquals(7, controller.value());
            assertEquals("7", controller.draftTextSignal().peek());
            assertFalse(controller.dirtySignal().peek());

            // Invalid draft reverts to last committed value on commit().
            controller.updateDraft("xyz");
            controller.commit();
            assertEquals(7, controller.value());
            assertEquals("7", controller.draftTextSignal().peek());
        }
    }

    @Test
    void externalLocalDateSignalUpdatesFieldWithoutFeedbackLoop() {
        var fmt = TextFormatter.localDate(DateTimeFormatter.ISO_LOCAL_DATE);
        Signal<@Nullable LocalDate> date = Signal.of(LocalDate.of(2026, 1, 15));
        var callbacks = new ArrayList<@Nullable LocalDate>();

        var spec = TextField.formatted(fmt, date, d -> {
            callbacks.add(d);
            date.set(d);
        });

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 80f), 1f, Color.WHITE);
            var field = (TextFieldWidget) spec.materialize();
            ui.mount(field, testEnv());
            ui.commitFrame(0);
            assertEquals("2026-01-15", field.text());
            assertTrue(callbacks.isEmpty());

            date.set(LocalDate.of(2026, 12, 30));
            ui.commitFrame(16_000_000L);
            assertEquals("2026-12-30", field.text());
            assertTrue(callbacks.isEmpty(), "External signal update must not trigger feedback onValueChange");
        }
    }
}
