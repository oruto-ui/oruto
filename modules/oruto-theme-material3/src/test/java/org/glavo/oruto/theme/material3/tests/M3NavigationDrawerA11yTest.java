package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceKind;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3NavigationDrawerWidget;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Regression tests for {@link M3NavigationDrawerWidget} modal focus restoration and Back-stack integration.
@NotNullByDefault
final class M3NavigationDrawerA11yTest {
    @Test
    void modalDrawerRestoresFocusAndClosesOnBack() {
        var open = Signal.ofBoolean(false);
        var selected = Signal.of("home");
        var fonts = M3TestFonts.chain();
        var env = Material3Theme.light().environment().with(TextWidget.FONTS, fonts);
        var tracker = new ResourceLifecycleTracker();
        for (var entry : fonts.entries()) {
            tracker.registerBorrowed(new ResourceKey(ResourceKind.FONT, entry.id().value()), () -> {});
        }

        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Drawer", new Size(640, 480), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     tracker, RenderThreadingMode.INLINE)) {
            window.setFocused(true);
            var trigger = ActionButtonWidget.of("Menu", () -> open.set(true));
            var drawer = M3NavigationDrawerWidget.modal(
                    List.of(M3NavigationItem.of("home", "Home", null), M3NavigationItem.of("settings", "Settings", null)),
                    selected, selected::set, open, () -> open.set(false))
                    .dividerBefore(1);
            var root = ColumnWidget.create().children(trigger, drawer);
            session.mount(root, env);
            session.commit();

            assertTrue(session.runtime().focusManager()
                    .requestFocus(new FocusTarget(trigger), FocusOrigin.KEYBOARD, true));
            assertEquals(trigger, session.runtime().focusManager().currentFocus().widget());
            assertFalse(host.dispatchBack());

            open.set(true);
            session.commit();
            assertTrue(open.get());

            // Host Back navigation dismisses the open modal drawer.
            assertTrue(host.dispatchBack());
            assertFalse(open.get());
            session.commit();
            session.commit();

            // Focus returns to the trigger that held focus before the drawer opened.
            var focused = session.runtime().focusManager().currentFocus();
            assertNotNull(focused);
            assertEquals(trigger, focused.widget());
            assertFalse(host.dispatchBack());
        }
    }
}
