package org.glavo.oruto.widgets;

import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Controls visibility of one mounted {@link CommandPaletteWidget}.
@NotNullByDefault
public final class CommandPaletteController extends OpenStateController<Widget> {
    /// Creates a closed controller.
    public CommandPaletteController() {
        super("CommandPaletteController", false);
    }

    /// Attaches a mounted palette owner, returning the captured mount generation for safe detachment.
    public MountId attach(Widget owner) {
        return attachHandle(owner, owner);
    }

    /// Closes the command palette.
    public void close() {
        requestClose();
    }

    /// Toggles the command palette open state.
    public void toggle() {
        toggleOpen();
    }
}
