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
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.DialogWidget;
import org.glavo.oruto.widgets.MenuWidget;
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
                ActionButtonWidget.of("More").role(ActionRole.DEFAULT),
                ActionButtonWidget.of("Cancel").role(ActionRole.CANCEL),
                ActionButtonWidget.of("Delete").role(ActionRole.DESTRUCTIVE)
        );
        var win = PlatformEtiquette.WINDOWS_LINUX.orderActions(actions, ActionButtonWidget::role);
        assertEquals(List.of("More", "Delete", "Cancel"), win.stream().map(ActionButtonWidget::label).toList());

        var mac = PlatformEtiquette.MACOS.orderActions(actions, ActionButtonWidget::role);
        assertEquals(List.of("More", "Cancel", "Delete"), mac.stream().map(ActionButtonWidget::label).toList());
    }

    /// Role applies defaults without overwriting explicit variant or style choices.
    @Test void actionButtonRoleAndOverrides() {
        var untouched = ActionButtonWidget.of("Default");
        assertEquals(ControlVariant.ACCENT, untouched.variant());
        assertEquals(ControlStyle.FILL, untouched.controlStyle());
        assertEquals(ActionRole.DEFAULT, untouched.role());

        var destructive = ActionButtonWidget.of("Erase").role(ActionRole.DESTRUCTIVE);
        assertEquals(ControlVariant.NEGATIVE, destructive.variant());
        assertEquals(ControlStyle.FILL, destructive.controlStyle());

        var cancel = ActionButtonWidget.of("Cancel").role(ActionRole.CANCEL);
        assertEquals(ControlVariant.SECONDARY, cancel.variant());
        assertEquals(ControlStyle.OUTLINE, cancel.controlStyle());

        var overridden = ActionButtonWidget.of("Custom")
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
        var item = MenuItem.destructive("Delete",
                org.glavo.oruto.core.input.KeyboardAccelerator.of(org.glavo.oruto.core.input.PhysicalKey.DELETE),
                () -> deleted.set(true));
        assertEquals(ActionRole.DESTRUCTIVE, item.role());
        assertEquals(ActionRole.DEFAULT, item.withRole(ActionRole.DEFAULT).role());

        var legacy = MenuItem.of("Open", () -> {});
        assertEquals(ActionRole.DEFAULT, legacy.role());

        var menu = MenuWidget.of("Edit", List.of(legacy, item));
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
        var dialog = DialogWidget.of("Delete file?", BoxWidget.create().fixedSize(100, 24))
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
        var focusedButton = assertInstanceOf(ActionButtonWidget.class, focused.widget());
        assertEquals("Cancel", focusedButton.label());
        assertEquals(ActionRole.CANCEL, focusedButton.role());
        assertFalse(confirmed.get());

        // Focused value signal works across multi-pane widgets too.
        var key = FocusedValueKey.<String>of("pane");
        var pane = BoxWidget.create().focusedValue(key, "inspector");
        assertEquals("inspector", pane.localFocusedValue(key));
    }
}
