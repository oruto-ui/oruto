package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable descriptor for a command or separator inside {@link CommandBarWidget} / {@link CommandBarFlyoutWidget}.
@NotNullByDefault
public record CommandBarItem(
        String label,
        @Nullable StandardIcon icon,
        @Nullable Runnable action,
        int overflowOrder,
        boolean allowOverflow,
        boolean disabled,
        boolean checked,
        ActionRole role,
        @Nullable KeyboardAccelerator accelerator,
        boolean isSeparator) {
    /// Validates required label and role fields.
    public CommandBarItem {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(role, "role");
    }

    /// Creates a standard command item with an optional icon.
    public static CommandBarItem of(String label, @Nullable StandardIcon icon, Runnable action) {
        return new CommandBarItem(label, icon, Objects.requireNonNull(action, "action"),
                0, true, false, false, ActionRole.DEFAULT, null, false);
    }

    /// Creates a text-only command item.
    public static CommandBarItem of(String label, Runnable action) {
        return of(label, null, action);
    }

    /// Snapshots a first-class observable {@link UIAction} into a command bar item.
    public static CommandBarItem of(UIAction action) {
        return Objects.requireNonNull(action, "action").toCommandBarItem();
    }

    /// Creates a visual separator that collapses automatically when adjacent items overflow.
    public static CommandBarItem separator() {
        return new CommandBarItem("", null, null, 0, true, true, false, ActionRole.DEFAULT, null, true);
    }

    /// Returns a copy with the specified overflow priority (higher values overflow into `...` first).
    public CommandBarItem withOverflowOrder(int order) {
        return overflowOrder == order ? this
                : new CommandBarItem(label, icon, action, order, allowOverflow, disabled, checked, role, accelerator, isSeparator);
    }

    /// Returns a copy pinned against overflowing into `...` when {@code pinned} is true.
    public CommandBarItem withPinned(boolean pinned) {
        boolean nextAllow = !pinned;
        return allowOverflow == nextAllow ? this
                : new CommandBarItem(label, icon, action, overflowOrder, nextAllow, disabled, checked, role, accelerator, isSeparator);
    }

    /// Returns a copy with the specified disabled state.
    public CommandBarItem withDisabled(boolean value) {
        return disabled == value ? this
                : new CommandBarItem(label, icon, action, overflowOrder, allowOverflow, value, checked, role, accelerator, isSeparator);
    }

    /// Returns a copy with the specified checked state.
    public CommandBarItem withChecked(boolean value) {
        return checked == value ? this
                : new CommandBarItem(label, icon, action, overflowOrder, allowOverflow, disabled, value, role, accelerator, isSeparator);
    }

    /// Returns a copy with the specified semantic {@link ActionRole}.
    public CommandBarItem withRole(ActionRole value) {
        Objects.requireNonNull(value, "role");
        return role == value ? this
                : new CommandBarItem(label, icon, action, overflowOrder, allowOverflow, disabled, checked, value, accelerator, isSeparator);
    }

    /// Returns a copy carrying the given structured {@link KeyboardAccelerator}.
    public CommandBarItem withAccelerator(@Nullable KeyboardAccelerator value) {
        return Objects.equals(accelerator, value) ? this
                : new CommandBarItem(label, icon, action, overflowOrder, allowOverflow, disabled, checked, role, value, isSeparator);
    }
}
