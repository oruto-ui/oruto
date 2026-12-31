package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.widgets.NumberFieldWidget;
import org.glavo.oruto.widgets.WheelFocusPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link NumberFieldWidget} {@link WheelFocusPolicy} and decimal-decade {@code adaptiveStep}.
@NotNullByDefault
final class NumberFieldWheelAndAdaptiveStepTest {
    /// Unfocused STRONG_FOCUS ignores mouse wheel; focused field responds to wheel.
    @Test void strongFocusWheelGuard() {
        var field = NumberFieldWidget.of(10).step(1);
        assertEquals(WheelFocusPolicy.STRONG_FOCUS, field.wheelFocusPolicy());
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 48), 1f, Color.WHITE);
            ui.mount(field);
            ui.commitFrame(0L);

            var entry = ui.lastHitTestSnapshot().entry(field, null);
            assertNotNull(entry);
            var wheelUp = new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.SCROLL,
                    entry.worldBounds().centerX(), entry.worldBounds().centerY(),
                    0f, 0f, 1f, false, 0, 0, 0, 1_000_000L,
                    ui.surfaceGeneration(), ui.commitVersion());

            // Unfocused: wheel ignored.
            ui.inputDispatcher().dispatch(wheelUp);
            assertEquals(10.0, field.value());

            // Focused: wheel increments value.
            ui.focusManager().requestFocus(new FocusTarget(field.input(), null), false);
            ui.commitFrame(16_000_000L);
            ui.inputDispatcher().dispatch(wheelUp);
            assertEquals(11.0, field.value());
        }
    }

    /// Adaptive decimal stepping scales cleanly across powers of ten (50 -> 51, 100 -> 110, 100 -> 99).
    @Test void adaptiveDecimalStepping() {
        var field = NumberFieldWidget.of(50).step(1).adaptiveStep(true);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 48), 1f, Color.WHITE);
            ui.mount(field);
            ui.commitFrame(0L);
            ui.focusManager().requestFocus(new FocusTarget(field.input(), null), false);
            ui.commitFrame(16_000_000L);

            ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, PhysicalKey.UP, null, null, false, null, 0, 0L));
            assertEquals(51.0, field.value());
        }

        var hundred = NumberFieldWidget.of(100).step(1).adaptiveStep(true);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 48), 1f, Color.WHITE);
            ui.mount(hundred);
            ui.commitFrame(0L);
            ui.focusManager().requestFocus(new FocusTarget(hundred.input(), null), false);
            ui.commitFrame(16_000_000L);

            ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, PhysicalKey.UP, null, null, false, null, 0, 0L));
            assertEquals(110.0, hundred.value());

            var down = NumberFieldWidget.of(100).step(1).adaptiveStep(true);
            ui.mount(down);
            ui.commitFrame(32_000_000L);
            ui.focusManager().requestFocus(new FocusTarget(down.input(), null), false);
            ui.commitFrame(48_000_000L);

            ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, PhysicalKey.DOWN, null, null, false, null, 0, 0L));
            assertEquals(99.0, down.value());
        }
    }
}
