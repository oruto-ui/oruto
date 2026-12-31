package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.TooltipWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests single-source {@link KeyboardAccelerator} wiring across ActionButton, Tooltip, and Menu.
@NotNullByDefault
final class AcceleratorWidgetIntegrationTest {
    /// ActionButton fires via accelerator, Tooltip formats it automatically, and MenuItem stores it cleanly.
    @Test void actionButtonTooltipAndMenuItem() {
        var clicks = new AtomicInteger();
        var acc = KeyboardAccelerator.primary(PhysicalKey.S);
        var button = ActionButtonWidget.of("Save", clicks::incrementAndGet).accelerator(acc);
        var tooltip = TooltipWidget.of(button, "Save document");
        var env = Environment.empty()
                .with(PlatformEtiquette.KEY, PlatformEtiquette.WINDOWS_LINUX)
                .with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 80f), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(env, tooltip));
            ui.commitFrame(0L);

            assertEquals("Ctrl+S", tooltip.effectiveShortcut());
            assertTrue(ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.S, null, null, false, "", KeyEvent.CTRL, 1L)));
            assertEquals(1, clicks.get());

            tooltip.showAccelerator(false);
            assertNull(tooltip.effectiveShortcut());
        }

        var item = MenuItem.of("Save", acc, () -> {});
        assertSame(acc, item.accelerator());
        var menu = MenuWidget.of("File", List.of(item));
        assertNotNull(menu);
    }
}
