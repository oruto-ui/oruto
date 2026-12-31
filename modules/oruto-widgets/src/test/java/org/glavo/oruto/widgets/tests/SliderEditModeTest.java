package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.spi.controller.UINavigationAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// Edit feedback also applies to focus acquired without a ring.
@NotNullByDefault
final class SliderEditModeTest {
    /// Routes a controller action through the current hit snapshot.
    private static void send(UIRuntime ui, UINavigationAction action) {
        assertTrue(ui.inputDispatcher().dispatch(new UINavigationEvent(action, false, 1, 1)));
    }

    /// The bubble follows editing independently of focus visibility.
    @Test void adjust() {
        var slider = SliderWidget.of(0, 10, 1, 4).showValueBubble(true);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(216, 64), 1, Color.WHITE);
            ui.mount(slider);
            ui.commitFrame(1);
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(slider), false));
            assertFalse(slider.isOverlay());
            send(ui, CONFIRM);
            assertTrue(slider.isOverlay());
            send(ui, STEP_NEXT);
            assertEquals(5, slider.value());
            ui.commitFrame(2);
            assertNull(ui.lastFailure());
            send(ui, STEP_PREV);
            assertEquals(4, slider.value());
            send(ui, CANCEL);
            assertFalse(slider.isOverlay());
            send(ui, CONFIRM);
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE, null, null, false, null, 0, 3));
            assertEquals(0, slider.pseudoStateMask() & PseudoState.EDITED.mask());
        }
    }
}
