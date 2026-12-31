package org.glavo.oruto.core.tests;

import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.component.ContainerWidget;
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

/// Navigation and editing share one focus stop per thumb.
@NotNullByDefault
final class DualModeFocusEditTest {
    /// Routes a controller action through the current hit snapshot.
    private static void send(UIRuntime ui, UINavigationAction action) {
        assertTrue(ui.inputDispatcher().dispatch(new UINavigationEvent(action, false, 1, 1)));
    }

    /// Traversal, adjustment and cancellation preserve independent thumb state.
    @Test void encoder() {
        var slider = RangeSlider.of(0, 100, 5, 25, 75);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(216, 40), 1, Color.WHITE);
            ui.mount(slider);
            ui.commitFrame(1);
            var manager = ui.focusManager();
            send(ui, STEP_NEXT);
            send(ui, STEP_NEXT);
            assertSame(RangeSlider.UPPER_THUMB, manager.currentFocus().partId());
            send(ui, STEP_PREV);
            var lower = new FocusTarget(slider, RangeSlider.LOWER_THUMB);
            assertEquals(lower, manager.currentFocus());
            assertEquals(FocusOrigin.ENCODER, manager.currentFocusOrigin());
            assertTrue(manager.isFocusVisible());
            for (var exit : new UINavigationAction[]{CANCEL, CONFIRM}) {
                send(ui, CONFIRM);
                assertTrue(manager.isEditing());
                assertTrue(manager.enterEditMode());
                assertNotEquals(0, slider.partPseudoStateMask(lower.partId()) & PseudoState.EDITED.mask());
                send(ui, STEP_NEXT);
                send(ui, UP);
                assertEquals(35, slider.lower());
                send(ui, STEP_PREV);
                send(ui, LEFT);
                assertEquals(25, slider.lower());
                send(ui, exit);
                assertFalse(manager.isEditing());
                assertEquals(0, slider.partPseudoStateMask(lower.partId()) & PseudoState.EDITED.mask());
                assertEquals(lower, manager.currentFocus());
            }
            send(ui, CONFIRM);
            assertTrue(ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE, null, null, false, null, 0, 2)));
            assertFalse(manager.isEditing());
            assertEquals(lower, manager.currentFocus());
        }
    }

    /// A retired or deactivated target cannot retain adjustment state.
    @Test void lifecycle() {
        var slider = RangeSlider.of(0, 100, 5, 25, 75);
        var root = new ContainerWidget().children(slider);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(216, 40), 1, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1);
            var manager = ui.focusManager();
            send(ui, STEP_NEXT);
            send(ui, CONFIRM);
            manager.suspendWindowFocus();
            assertFalse(manager.isEditing());
            assertTrue(manager.restoreWindowFocus());
            assertFalse(manager.isEditing());
            send(ui, CONFIRM);
            assertTrue(manager.requestFocus(new FocusTarget(slider, RangeSlider.UPPER_THUMB), false));
            assertFalse(manager.isEditing());
            assertEquals(0, slider.partPseudoStateMask(RangeSlider.LOWER_THUMB) & PseudoState.EDITED.mask());
            send(ui, CONFIRM);
            slider.disabled(true);
            ui.commitFrame(2);
            assertFalse(manager.isEditing());
            assertFalse(manager.enterEditMode());
            slider.disabled(false);
            ui.commitFrame(3);
            send(ui, STEP_NEXT);
            send(ui, CONFIRM);
            assertTrue(manager.isEditing());
            ui.unmount();
            ui.commitFrame(4);
            assertFalse(manager.isEditing());
            assertEquals(0, slider.partPseudoStateMask(RangeSlider.LOWER_THUMB) & PseudoState.EDITED.mask());
        }
    }
}
