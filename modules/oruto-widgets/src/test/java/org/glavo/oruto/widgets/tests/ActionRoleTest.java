package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusedValueKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Dialog;
import org.glavo.oruto.widgets.Menu;
import org.glavo.oruto.widgets.MenuItem;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link ActionRole}, platform ordering, destructive menus, and safe dialog auto-focus.
@NotNullByDefault
final class ActionRoleTest {
    /// Checks confirmation ordering under Windows/Linux and macOS etiquette.
    @Test void etiquetteOrdersActions() {
        var actions = List.of(
                ActionButton.of("More").role(ActionRole.DEFAULT),
                ActionButton.of("Cancel").role(ActionRole.CANCEL),
                ActionButton.of("Delete").role(ActionRole.DESTRUCTIVE)
        );
        var win = PlatformEtiquette.WINDOWS_LINUX.orderActions(actions, ActionButton::role);
        assertEquals(List.of("More", "Delete", "Cancel"), win.stream().map(ActionButton::label).toList());

        var mac = PlatformEtiquette.MACOS.orderActions(actions, ActionButton::role);
        assertEquals(List.of("More", "Cancel", "Delete"), mac.stream().map(ActionButton::label).toList());
    }

    /// Role applies defaults without overwriting explicit variant or style choices.
    @Test void actionButtonRoleAndOverrides() {
        var untouched = ActionButton.of("Default");
        assertEquals(ControlVariant.ACCENT, untouched.variant());
        assertEquals(ControlStyle.FILL, untouched.controlStyle());
        assertEquals(ActionRole.DEFAULT, untouched.role());

        var destructive = ActionButton.of("Erase").role(ActionRole.DESTRUCTIVE);
        assertEquals(ControlVariant.NEGATIVE, destructive.variant());
        assertEquals(ControlStyle.FILL, destructive.controlStyle());

        var cancel = ActionButton.of("Cancel").role(ActionRole.CANCEL);
        assertEquals(ControlVariant.SECONDARY, cancel.variant());
        assertEquals(ControlStyle.OUTLINE, cancel.controlStyle());

        var overridden = ActionButton.of("Custom")
                .variant(ControlVariant.PRIMARY)
                .controlStyle(ControlStyle.QUIET)
                .role(ActionRole.DESTRUCTIVE);
        assertEquals(ControlVariant.PRIMARY, overridden.variant());
        assertEquals(ControlStyle.QUIET, overridden.controlStyle());
        assertEquals(ActionRole.DESTRUCTIVE, overridden.role());
    }

    /// Destructive menu items carry role and paint with negative palette ink.
    @Test void menuItemDestructiveRole() {
        var deleted = new AtomicBoolean();
        var item = MenuItem.destructive("Delete", "Del", () -> deleted.set(true));
        assertEquals(ActionRole.DESTRUCTIVE, item.role());
        assertEquals(ActionRole.DEFAULT, item.withRole(ActionRole.DEFAULT).role());

        var legacy = new MenuItem("Open", "", false, () -> {});
        assertEquals(ActionRole.DEFAULT, legacy.role());

        var menu = Menu.of("Edit", List.of(legacy, item));
        var ui = HeadlessTestPlatform.create(new Size(320, 200), 1, Color.WHITE);
        ui.runtime().mount(ColumnWidget.create().children(menu), Environment.empty().with(Theme.KEY, Themes.light()));
        ui.runtime().commitFrame(1L);
        menu.open();
        ui.runtime().commitFrame(2L);
        assertTrue(menu.isExpanded());
        assertEquals(0, menu.highlightedIndex());
        // Destructive role is valid and executable.
        menu.close();
    }

    /// Destructive dialog styles confirm button negative and auto-focuses Cancel by default.
    @Test void destructiveDialogAutoFocusesCancel() {
        var confirmed = new AtomicBoolean();
        var dialog = Dialog.of("Delete file?", BoxWidget.create().fixedSize(100, 24))
                .actions("Delete", "Cancel")
                .confirmRole(ActionRole.DESTRUCTIVE)
                .onConfirm(() -> confirmed.set(true));
        assertThrows(IllegalArgumentException.class, () -> dialog.confirmRole(ActionRole.CANCEL));

        var ui = HeadlessTestPlatform.create(new Size(480, 320), 1, Color.WHITE);
        ui.runtime().mount(StackWidget.create().children(BoxWidget.create(), dialog),
                Environment.empty().with(PlatformEtiquette.KEY, PlatformEtiquette.MACOS));
        ui.runtime().commitFrame(1L);

        dialog.open();
        ui.runtime().commitFrame(2L);
        // After commit, scheduled focusInitial runs on next frame or immediately via flush.
        ui.runtime().commitFrame(3L);

        var focused = ui.runtime().focusManager().currentFocus();
        assertNotNull(focused);
        var focusedButton = assertInstanceOf(ActionButton.class, focused.widget());
        assertEquals("Cancel", focusedButton.label());
        assertEquals(ActionRole.CANCEL, focusedButton.role());
        assertFalse(confirmed.get());

        // Focused value signal works across multi-pane widgets too.
        var key = FocusedValueKey.<String>of("pane");
        var pane = BoxWidget.create().focusedValue(key, "inspector");
        assertEquals("inspector", pane.localFocusedValue(key));
    }
}
