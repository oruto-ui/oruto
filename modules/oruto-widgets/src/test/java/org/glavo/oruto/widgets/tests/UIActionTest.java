package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.spi.host.AppMenuRole;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.CommandBarWidget;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.CommandItem;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.UIAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies first-class observable {@link UIAction} sync across buttons, bars, menus, palettes, and native app menus.
@NotNullByDefault
final class UIActionTest {
    /// Verifies enabled, label, checkState, and AppMenuItem conversion stay synchronized across all views.
    @Test void synchronizesAcrossSurfaces() {
        var triggers = new AtomicInteger();
        var action = UIAction.of("file.save", "Save", triggers::incrementAndGet)
                .accelerator(KeyboardAccelerator.primary(PhysicalKey.S))
                .menuRole(AppMenuRole.APPLICATION_SPECIFIC)
                .checkable(true)
                .tooltip("Save document");

        var button = ActionButtonWidget.of(action);
        var bar = new CommandBarWidget().primaryCommands(List.of(CommandBarItem.of(action)));
        var menu = MenuWidget.ofActions("File", List.of(action));
        var paletteItem = CommandItem.of(action, PlatformEtiquette.WINDOWS_LINUX);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400, 200), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(Environment.empty(), ColumnWidget.create().children(button, bar, menu)));
            ui.commitFrame(0L);

            assertEquals("Save", button.label());
            assertFalse(button.isDisabled());
            assertEquals("Ctrl+S", paletteItem.shortcut());

            // Updating action label updates the mounted ActionButton reactively.
            action.label().set("Save All");
            ui.commitFrame(16_000_000L);
            assertEquals("Save All", button.label());

            // Triggering checkable action flips CheckState.UNCHECKED -> CHECKED.
            assertTrue(action.trigger());
            assertEquals(1, triggers.get());
            assertEquals(CheckState.CHECKED, action.checkState().peek());

            // Disabling action disables button and blocks triggering across surfaces.
            action.enabled().set(false);
            ui.commitFrame(32_000_000L);
            assertTrue(button.isDisabled());
            assertFalse(action.trigger());
            assertEquals(1, triggers.get());

            // Native AppMenuItem snapshot retains role, checked state, disabled state, and shortcut.
            var appItem = action.toAppMenuItem(PlatformEtiquette.MACOS);
            assertEquals("file.save", appItem.id());
            assertEquals("Save All", appItem.label());
            assertEquals("⌘S", appItem.shortcut());
            assertTrue(appItem.disabled());
            assertTrue(appItem.checked());
            assertEquals(AppMenuRole.APPLICATION_SPECIFIC, appItem.role());
        }
    }

    /// Verifies reactive UIAction updates on Menu, CommandBar, CommandPalette, and FocusedValues tracking.
    @Test void reactiveActionsAndFocusedValues() {
        var key = org.glavo.oruto.core.focus.FocusedValueKey.<String>of("docId");
        var invoked = new java.util.ArrayList<String>();
        var save = UIAction.of("doc.save", "Save", () -> invoked.add("save")).checkable(true);
        var export = UIAction.forFocusedValue("doc.export", "Export", key, invoked::add);

        var bar = new CommandBarWidget().primaryActions(List.of(save, export));
        var menu = MenuWidget.ofActions("Doc", List.of(save, export));
        var palette = org.glavo.oruto.widgets.CommandPaletteWidget.ofActions(List.of(save, export));

        var docA = org.glavo.oruto.core.widgets.BoxWidget.create().fixedSize(60, 40).focusable(true).focusedValue(key, "A");
        var docB = org.glavo.oruto.core.widgets.BoxWidget.create().fixedSize(60, 40).focusable(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400, 300), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(Environment.empty(), ColumnWidget.create().children(bar, menu, palette, docA, docB)));
            ui.commitFrame(0L);

            assertFalse(export.isEnabled());
            assertTrue(ui.focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(docA), true));
            ui.commitFrame(16_000_000L);
            assertTrue(export.isEnabled());
            assertTrue(export.trigger());
            assertEquals(List.of("A"), invoked);

            // Moving focus to a widget without the key disables the command automatically.
            assertTrue(ui.focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(docB), true));
            ui.commitFrame(32_000_000L);
            assertFalse(export.isEnabled());
            assertFalse(export.trigger());
            assertEquals(List.of("A"), invoked);

            // Mutating label/enabled/checked updates live Menu and CommandBar children without rebuild.
            save.label().set("Save Copy");
            save.checked(true);
            save.enabled().set(false);
            ui.commitFrame(48_000_000L);
            var barBtn = (ActionButtonWidget) bar.children().getFirst();
            assertEquals("Save Copy", barBtn.label());
            assertTrue(barBtn.isDisabled());
            assertEquals(CheckState.CHECKED, save.checkState().peek());

            palette.open();
            ui.commitFrame(64_000_000L);
            assertTrue(palette.isOpen());
            palette.close();
        }
    }
}
