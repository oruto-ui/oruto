package org.glavo.oruto.widgets.tests;

import static org.glavo.oruto.core.input.PhysicalKey.*;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Drives standard form controls through the public headless platform.
@NotNullByDefault
final class FormControlsTest {
    /// A deterministic viewport large enough for all variants.
    private static HeadlessTestPlatform platform() {
        return HeadlessTestPlatform.create(new Size(400, 520), 1, Color.WHITE);
    }

    /// Keyboard and pointer activation share the same action.
    @Test void commands() {
        try (var host = platform()) {
            var clicks = new AtomicInteger();
            var first = ActionButtonWidget.of("Send", clicks::incrementAndGet)
                    .leadingIcon(StandardIcon.CHECK).trailingIcon(StandardIcon.CHEVRON_DOWN);
            var buttons = new ArrayList<Widget>();
            buttons.add(first.testTag("send"));
            for (var variant : ControlVariant.values()) {
                for (var style : ControlStyle.values()) buttons.add(ActionButtonWidget.of("Choice")
                        .variant(variant).controlStyle(style));
            }
            host.mount(ColumnWidget.create().children(buttons.toArray(Widget[]::new)));
            host.click(host.requireByTestTag("send"));
            host.pressKey(SPACE, 0, null);
            host.pressKey(ENTER, 0, null);
            assertEquals(3, clicks.get());
            assertTrue(host.renderPNG(SceneRenderResources.EMPTY).length > 128);
            first.disabled(true);
            host.commit();
            assertEquals(ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED,
                    host.performAction(host.requireByTestTag("send"), SemanticAction.CLICK));
            assertEquals(3, clicks.get());
        }
    }

    /// Mixed selection transitions to checked, then unchecked.
    @Test void triState() {
        try (var host = platform()) {
            var box = CheckboxWidget.of("All", CheckState.INDETERMINATE);
            host.mount(box.testTag("all"));
            var mixed = host.requireByTestTag("all");
            assertEquals(SemanticRole.CHECKBOX, mixed.role());
            assertTrue(mixed.hasFlag(SemanticFlag.MIXED));
            host.click(mixed);
            assertEquals(CheckState.CHECKED, box.state());
            assertTrue(host.requireByTestTag("all").hasFlag(SemanticFlag.CHECKED));
            host.pressKey(SPACE, 0, null);
            assertEquals(CheckState.UNCHECKED, box.state());
            assertFalse(host.requireByTestTag("all").hasFlag(SemanticFlag.MIXED));
        }
    }

    /// Rejected requests leave the external value unchanged and never feed back.
    @Test void controlled() {
        try (var host = platform()) {
            var source = Signal.ofBoolean(false);
            var requests = new AtomicInteger();
            var toggle = ToggleSwitchWidget.controlled("Autosave", source, ignored -> requests.incrementAndGet());
            host.mount(toggle.testTag("toggle"));
            host.click(host.requireByTestTag("toggle"));
            assertFalse(toggle.checked());
            source.set(true);
            host.commit();
            assertEquals(1, requests.get());
            assertTrue(host.requireByTestTag("toggle").hasFlag(SemanticFlag.CHECKED));
            host.advanceTime(Duration.ofMillis(64));
            assertEquals(0, host.runtime().activeTickers());
            assertTrue(toggle.thumbPosition() > 0 && toggle.thumbPosition() < 1);
            host.advanceTime(Duration.ofMillis(256));
            assertEquals(1, toggle.thumbPosition());
            assertEquals(0, host.runtime().activeTickers());
        }
    }

    /// Reduced motion removes both transitions and indefinite activity.
    @Test void reducedMotion() {
        try (var host = platform()) {
            var toggle = ToggleSwitchWidget.of("Sync");
            host.mount(ColumnWidget.create().children(toggle.testTag("sync"), SpinnerWidget.create(), ProgressBarWidget.indeterminate()),
                    Environment.empty().with(Environment.REDUCED_MOTION, true));
            host.click(host.requireByTestTag("sync"));
            assertEquals(1, toggle.thumbPosition());
            assertEquals(0, host.runtime().activeTickers());
        }
    }

    /// A radio group occupies one tab stop in both directions.
    @Test void radio() {
        try (var host = platform()) {
            var choices = RadioGroupWidget.of(List.of(new RadioOption<>(1, "A"), new RadioOption<>(2, "B", true),
                    new RadioOption<>(3, "C")), null);
            var before = ActionButtonWidget.of("Before");
            var after = ActionButtonWidget.of("After");
            host.mount(ColumnWidget.create().children(before, choices, after));
            var focus = host.runtime().focusManager();
            host.pressKey(TAB, 0, null);
            assertEquals(new FocusTarget(before), focus.currentFocus());
            host.pressKey(TAB, 0, null);
            assertEquals(new FocusTarget(choices, choices.part(0)), focus.currentFocus());
            host.pressKey(RIGHT, 0, null);
            assertEquals(3, choices.selected());
            assertTrue(Objects.requireNonNull(host.findByRoleAndName(SemanticRole.RADIO, "C"))
                    .hasFlag(SemanticFlag.CHECKED));
            host.pressKey(DOWN, 0, null);
            assertEquals(1, choices.selected());
            host.pressKey(LEFT, 0, null);
            assertEquals(3, choices.selected());
            host.pressKey(TAB, 0, null);
            assertEquals(new FocusTarget(after), focus.currentFocus());
            host.pressKey(TAB, KeyEvent.SHIFT, null);
            assertEquals(new FocusTarget(choices, choices.part(2)), focus.currentFocus());
            host.pressKey(TAB, KeyEvent.SHIFT, null);
            assertEquals(new FocusTarget(before), focus.currentFocus());
        }
    }

    /// Waiting for one publication never waits for animation quiescence.
    @Test void progress() {
        try (var host = platform()) {
            var bar = ProgressBarWidget.of(.25f);
            host.mount(ColumnWidget.create().children(bar.testTag("bar"), SpinnerWidget.create(), ProgressBarWidget.indeterminate()));
            var node = host.requireByTestTag("bar");
            assertEquals(SemanticRole.PROGRESS_BAR, node.role());
            assertEquals(.25, node.valueNow());
            assertEquals(0d, node.valueMin());
            assertEquals(1d, node.valueMax());
            bar.setValue(.75f);
            long next = host.runtime().commitVersion() + 1;
            assertEquals(next, host.awaitCommit(next).commitVersion());
            assertEquals(.75, host.requireByTestTag("bar").valueNow());
            assertEquals(0, host.runtime().activeTickers());
            assertTrue(Objects.requireNonNull(host.runtime().lastScene()).hasCompositionTracks());
            assertTrue(host.renderPNG(SceneRenderResources.EMPTY).length > 128);
        }
    }
}
