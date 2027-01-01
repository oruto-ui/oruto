package org.glavo.oruto.widgets.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.theme.*;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

@NotNullByDefault
final class EssentialFormWidgetsTest {
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(400, 400), 1, Color.WHITE);
    }

    @Test void fieldDensityAndWritingModes() {
        for (var preset : List.of(Themes.light(), Themes.dark(), Themes.highContrast())) {
            for (var density : Density.values()) {
                var theme = preset.withDensity(density);
                for (var mode : WritingMode.values()) try (var app = host()) {
                    var field = SearchFieldWidget.of("query").size(ControlSize.S);
                    field.input().testTag("query");
                    var env = Environment.empty().with(Theme.KEY, theme).with(Environment.WRITING_MODE, mode);
                    app.mount(FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.START)
                            .children(field), env);
                    var bounds = requireNonNull(app.runtime().lastHitTestSnapshot()).entry(field, null);
                    var box = requireNonNull(bounds).worldBounds();
                    assertEquals(theme.height(ControlSize.S), mode.isVertical() ? box.width() : box.height());
                    if (density == Density.COMFORTABLE && mode == WritingMode.HORIZONTAL_TB) {
                        assertTrue(app.renderPNG(SceneRenderResources.EMPTY).length > 100);
                    }
                }
            }
        }
    }

    /// Controller ownership follows the field mount, including specialized field variants.
    @Test void specializedFieldsAttachControllers() {
        var password = new TextInputController("secret");
        var query = new TextInputController("query");
        var invalid = Signal.ofBoolean(false);
        var changed = new AtomicInteger();
        var pw = (PasswordFieldWidget) PasswordField.of(password).revealable(false).invalid(invalid)
                .placeholder("Password").testTag("password").materialize();
        var search = (SearchFieldWidget) SearchField.of(query).invalid(invalid).onChange(_ -> changed.incrementAndGet())
                .size(ControlSize.S).testTag("query").materialize();
        assertFalse(password.isAttached());
        assertFalse(query.isAttached());
        try (var app = host()) {
            var theme = Themes.light();
            app.mount(ColumnWidget.create().children(pw, search), Environment.empty().with(Theme.KEY, theme));
            assertNull(app.findByRoleAndName(SemanticRole.BUTTON, "Show password"));
            assertTrue(password.isAttached());
            password.requestFocus();
            assertEquals(new FocusTarget(pw.input()), app.runtime().focusManager().currentFocus());
            password.selectAll();
            assertEquals(0, pw.input().selectionStartUTF16());
            assertEquals(password.text().length(), pw.input().selectionEndUTF16());

            assertTrue(query.isAttached());
            query.requestFocus();
            assertEquals(new FocusTarget(search.input()), app.runtime().focusManager().currentFocus());
            query.selectAll();
            assertEquals(0, search.input().selectionStartUTF16());
            assertEquals(query.text().length(), search.input().selectionEndUTF16());
            app.pressKey(A, 0, "a");
            assertEquals("a", query.text());
            assertEquals(1, changed.get());

            invalid.set(true);
            app.commit();
            assertEquals(theme.palette().negative(), pw.presented(StyleKey.BORDER_COLOR));
            assertEquals(theme.palette().negative(), search.presented(StyleKey.BORDER_COLOR));
        }
        assertFalse(password.isAttached());
        assertFalse(query.isAttached());
    }

    /// Validation applies to both controlled and locally owned checkboxes.
    @Test void checkboxValidation() {
        var invalid = Signal.ofBoolean(false);
        var checked = Signal.of(CheckState.CHECKED);
        var controlled = (CheckboxWidget) Checkbox.controlled("Agree", checked, checked::set)
                .invalid(invalid).testTag("terms").materialize();
        var local = (CheckboxWidget) Checkbox.of("Name", CheckState.UNCHECKED)
                .invalid(true).onChange(_ -> {}).materialize();
        try (var app = host()) {
            app.mount(ColumnWidget.create().children(controlled, local));
            assertTrue(local.isInvalid());
            assertFalse(controlled.isInvalid());
            invalid.set(true);
            app.commit();
            assertTrue(controlled.isInvalid());
        }
    }

    @Test void editors() {
        try (var app = host()) {
            var text = TextFieldWidget.create().clearable(true).invalid(true);
            var password = PasswordFieldWidget.of("secret");
            var search = SearchFieldWidget.create();
            var escapes = new AtomicInteger();
            var root = ColumnWidget.create().children(text, password, search);
            root.onKey(EventPhase.BUBBLING, cx -> {
                if (cx.event().physicalKey() == ESCAPE && cx.event().action() == KeyAction.DOWN)
                    escapes.incrementAndGet();
            });
            app.mount(root);
            var focus = app.runtime().focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(text.input()), true));
            app.pressKey(A, 0, "a");
            assertEquals("a", text.text());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Clear")));
            assertEquals("", text.text());
            assertEquals(new FocusTarget(text.input()), focus.currentFocus());
            text.readOnly(true);
            app.pressKey(A, 0, "a");
            assertEquals("", text.text());
            assertTrue(password.input().passwordMode());
            assertTrue(app.findAll(node -> node.hasFlag(SemanticFlag.PASSWORD)).size() == 1);
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Show password")));
            assertFalse(password.input().passwordMode());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Hide password")));
            assertTrue(password.input().passwordMode());
            focus.requestFocus(new FocusTarget(search.input()), true);
            app.pressKey(A, 0, "a");
            app.pressKey(ESCAPE, 0, null);
            assertEquals("", search.text());
            assertEquals(0, escapes.get());
            app.pressKey(ESCAPE, 0, null);
            assertEquals(1, escapes.get());
            assertTrue(app.renderPNG(SceneRenderResources.EMPTY).length > 100);
        }
    }

    @Test void numberDraftAndSteps() {
        try (var app = host()) {
            var number = NumberFieldWidget.of(0).range(0, 2).step(0.1).suffix("px");
            app.mount(ColumnWidget.create().children(number), Environment.empty().with(Environment.LOCALE, Locale.GERMANY));
            var focus = app.runtime().focusManager();
            var input = number.input();
            assertFalse(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Decrement")).hasFlag(SemanticFlag.ENABLED));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Increment")));
            assertEquals(0.1, number.value());
            app.pressKey(UP, 0, null);
            app.pressKey(UP, 0, null);
            assertEquals(0.3, number.value());
            app.pressKey(PAGE_UP, 0, null);
            assertEquals(1.3, number.value());
            app.pressKey(DOWN, 0, null);
            input.requestText("-");
            assertEquals("-", input.text());
            focus.clearFocus();
            app.commit();
            assertEquals("1,2", input.text());
            focus.requestFocus(new FocusTarget(input), true);
            input.requestText("1.7 px");
            app.pressKey(ENTER, 0, null);
            assertEquals(1.7, number.value());
            assertEquals("1,7", input.text());
            app.pressKey(PAGE_UP, 0, null);
            assertEquals(2, number.value());
            assertFalse(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Increment")).hasFlag(SemanticFlag.ENABLED));
        }
    }

    @Test void sliderActionsAndDrag() {
        try (var app = host()) {
            var slider = SliderWidget.of(0, 20, 1, 0).showTicks(true).showValueBubble(true);
            app.mount(slider.testTag("level"));
            var node = app.requireByTestTag("level");
            assertEquals(SemanticRole.SLIDER, node.role());
            assertEquals(0d, node.valueMin());
            assertEquals(20d, node.valueMax());
            app.click(200, 200);
            assertEquals(10, slider.value());
            app.drag(200, 200, 390, 200, 4, PointerKind.MOUSE);
            assertEquals(20, slider.value());
            app.pressKey(HOME, 0, null);
            app.pressKey(PAGE_UP, 0, null);
            assertEquals(10, slider.value());
            app.pressKey(END, 0, null);
            app.pressKey(LEFT, 0, null);
            assertEquals(19, slider.value());
            app.performAction(app.requireByTestTag("level"), SemanticAction.SET_VALUE, 4d);
            app.performAction(app.requireByTestTag("level"), SemanticAction.INCREMENT);
            assertEquals(5, slider.value());
            app.performAction(app.requireByTestTag("level"), SemanticAction.DECREMENT);
            assertEquals(4, slider.value());
        }
    }

    @Test void logicalAxesAndRovingSelection() {
        for (var mode : WritingMode.values()) {
            try (var app = host()) {
                var segments = SegmentedControlWidget.of(List.of(SegmentOption.of(1, "One"),
                        new SegmentOption<>(2, "Two", null, true), SegmentOption.of(3, "Three")), 1);
                var slider = SliderWidget.of(0, 10, 1, 5);
                app.mount(ColumnWidget.create().children(segments, slider), Environment.empty()
                        .with(Environment.TEXT_DIRECTION, TextDirection.RTL).with(Environment.WRITING_MODE, mode));
                app.pressKey(TAB, 0, null);
                assertEquals(new FocusTarget(segments, segments.part(0)), app.runtime().focusManager().currentFocus());
                app.pressKey(mode.isVertical() ? DOWN : LEFT, 0, null);
                assertEquals(3, segments.selected());
                assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.RADIO, "Three")).hasFlag(SemanticFlag.CHECKED));
                app.click(requireNonNull(app.findByRoleAndName(SemanticRole.RADIO, "One")));
                assertEquals(1, segments.selected());
                app.pressKey(TAB, 0, null);
                app.pressKey(mode.isVertical() ? UP : LEFT, 0, null);
                assertEquals(6, slider.value());
            }
        }
    }

    @Test void feedback() {
        try (var app = host()) {
            Signal<@Nullable String> error = Signal.of(null);
            app.mount(FormFieldWidget.of("Name", TextFieldWidget.create()).required(true).description("Hint").error(error));
            assertNotNull(app.findByRoleAndName(SemanticRole.TEXT, "Hint"));
            assertNotNull(app.findByRoleAndName(SemanticRole.TEXT, "*"));
            error.set("Required");
            app.commit();
            assertNull(app.findByRoleAndName(SemanticRole.TEXT, "Hint"));
            assertNotNull(app.findByRoleAndName(SemanticRole.TEXT, "Required"));
        }
    }
}
