package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.widgets.StepItem;
import org.glavo.oruto.widgets.StepState;
import org.glavo.oruto.widgets.StepperWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link StepperWidget} horizontal/vertical modes, disabled step blocking, keyboard arrow
/// navigation, RTL mirroring, and default footer controls.
@NotNullByDefault
final class StepperTest {
    private static Environment env() {
        return DefaultWidgetSkins.apply(Theme.from(Environment.empty())).environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.REDUCED_MOTION, true);
    }

    private static KeyEvent keyDown(PhysicalKey key) {
        return new KeyEvent(KeyAction.DOWN, key, null, null, false, null, 0, 1L);
    }

    @Test void verticalStepsBlockDisabledAndSupportDefaultControls() {
        var step = Signal.ofInt(0);
        var items = List.of(
                StepItem.of("Step 1", "Intro", StepState.COMPLETE, Text.of("Body 1")),
                StepItem.of("Step 2", "Details", StepState.EDITING, Text.of("Body 2")),
                StepItem.of("Step 3", "Blocked", StepState.DISABLED, Text.of("Body 3")),
                StepItem.of("Step 4", "Finish", StepState.INDEXED, Text.of("Body 4")));
        var stepper = StepperWidget.of(items, step, step::set)
                .axis(ScrollAxis.VERTICAL)
                .showDefaultControls(true);

        try (var h = HeadlessTestPlatform.create(new Size(420f, 360f), 1f, Color.WHITE)) {
            h.mount(FlexWidget.create(FlexDirection.COLUMN).children(stepper), env());
            h.commit();

            var tabs = h.findAll(n -> n.role() == SemanticRole.TAB);
            assertEquals(4, tabs.size());
            assertTrue(tabs.get(0).hasFlag(SemanticFlag.SELECTED));
            assertFalse(tabs.get(2).hasFlag(SemanticFlag.ENABLED));

            // Clicking disabled step via raw pointer event does nothing.
            var disabledBounds = tabs.get(2).bounds();
            long gen = h.runtime().surfaceGeneration();
            long ver = h.runtime().lastHitTestSnapshot().commitVersion();
            h.runtime().inputDispatcher().dispatch(new org.glavo.oruto.core.input.PointerEvent(
                    1, org.glavo.oruto.core.input.PointerKind.MOUSE,
                    org.glavo.oruto.core.input.PointerAction.DOWN,
                    disabledBounds.centerX(), disabledBounds.centerY(), 1L, gen, ver));
            h.runtime().inputDispatcher().dispatch(new org.glavo.oruto.core.input.PointerEvent(
                    1, org.glavo.oruto.core.input.PointerKind.MOUSE,
                    org.glavo.oruto.core.input.PointerAction.UP,
                    disabledBounds.centerX(), disabledBounds.centerY(), 1L, gen, ver));
            h.commit();
            assertEquals(0, step.peek());

            // Clicking enabled step jumps directly.
            h.click(tabs.get(1));
            h.commit();
            assertEquals(1, step.peek());

            // Default Continue button skips disabled Step 3 and lands on Step 4.
            var contBtn = h.findByRoleAndName(SemanticRole.BUTTON, "Continue");
            assertNotNull(contBtn);
            h.click(contBtn);
            h.commit();
            assertEquals(3, step.peek());
        }
    }

    @Test void horizontalStepperMirrorsRtlAndNavigatesWithArrows() {
        var step = Signal.ofInt(0);
        var items = List.of(
                StepItem.of("Account", null, StepState.COMPLETE, Text.of("A")),
                StepItem.of("Billing", null, StepState.EDITING, Text.of("B")),
                StepItem.of("Confirm", null, StepState.INDEXED, Text.of("C")));
        var stepper = StepperWidget.of(items, step, step::set).axis(ScrollAxis.HORIZONTAL);

        try (var h = HeadlessTestPlatform.create(new Size(480f, 180f), 1f, Color.WHITE)) {
            h.mount(FlexWidget.create(FlexDirection.COLUMN).children(stepper),
                    env().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            h.commit();

            var tabs = h.findAll(n -> n.role() == SemanticRole.TAB);
            assertEquals(3, tabs.size());
            // In RTL, first step sits to the right of the last step.
            assertTrue(tabs.get(0).bounds().x() > tabs.get(2).bounds().x(),
                    "Expected RTL horizontal header mirroring");

            // Focus header 0 and press Left (advances toward header 1 in RTL) then Enter.
            h.click(tabs.get(0));
            h.commit();
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.LEFT));
            h.commit();
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.ENTER));
            h.commit();
            assertEquals(1, step.peek());
            assertNotNull(h.runtime().focusManager().currentFocus());
        }
    }
}
