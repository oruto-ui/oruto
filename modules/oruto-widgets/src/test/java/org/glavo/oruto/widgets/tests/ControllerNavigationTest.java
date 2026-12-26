package org.glavo.oruto.widgets.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.widgets.*;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Gamepad navigation across tab panels and modal barriers.
@NotNullByDefault
class ControllerNavigationTest {
    /// Shoulder routing bubbles from panel content and cancel follows the active policy.
    @Test void tabsAndDialog() {
        try (var host = new VirtualOutputHost()) {
            var pad = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var window = host.createWindow(new WindowDescriptor("Test", new Size(640, 400), true, true));
            var ui = new UiRuntime();
            try (var session = new WindowHostSession(host, window, ui, new CpuSurfacePresenter()::present,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var button = ActionButton.of("Open", () -> {});
                var panel = Box.create().child(button);
                var tabs = Tabs.of(List.of(TabItem.of(0, "First", () -> panel),
                        new TabItem<>(1, "Disabled", null, true, Box::create),
                        TabItem.of(2, "Last", Box::create)), 0);
                var dialog = Dialog.of("Continue?", Box.create());
                session.mount(Stack.create().children(tabs, dialog));
                pad.connect(new ControllerInfo(1, "Pad", 0, 0, "", ControllerGlyphStyle.XBOX,
                        false, false, false, -1, false, "test"));
                assertTrue(ui.focusManager().requestFocus(new FocusTarget(button), true));
                pad.pressButton(1, GamepadButton.RIGHT_SHOULDER);
                assertEquals(2, tabs.selectedKey());
                session.commit();
                pad.pressButton(1, GamepadButton.LEFT_SHOULDER);
                assertEquals(0, tabs.selectedKey());
                session.commit();
                for (var policy : ConfirmButtonPolicy.values()) {
                    session.setConfirmButtonPolicy(policy);
                    ui.runEventBatch(dialog::open);
                    session.commit();
                    assertTrue(dialog.isOpen());
                    pad.pressButton(1, policy == ConfirmButtonPolicy.SOUTH_CONFIRM ? GamepadButton.EAST : GamepadButton.SOUTH);
                    assertFalse(dialog.isOpen());
                    session.commit();
                }
            }
        }
    }
}
