package org.glavo.oruto.widgets;

import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Controls visibility of one mounted {@link DrawerWidget}.
@NotNullByDefault
public final class DrawerController extends OpenStateController<DrawerController.DrawerHandle> {
    /// Mounted drawer handle consulted during vetoed dismissal.
    @FunctionalInterface
    @NotNullByDefault
    public interface DrawerHandle {
        /// Attempts to close the drawer respecting its close veto callback.
        boolean closeWithVeto();
    }

    /// Creates a closed controller.
    public DrawerController() {
        super("DrawerController", false, null, DrawerHandle::closeWithVeto);
    }

    /// Attaches a mounted drawer owner, returning the captured mount generation for safe detachment.
    public MountId attach(Widget owner, DrawerHandle handle) {
        return attachHandle(owner, handle);
    }

    /// Attempts to close the drawer respecting any registered close veto when attached.
    public boolean close() {
        return requestClose();
    }

    /// Toggles drawer open state.
    public boolean toggle() {
        return toggleOpen();
    }
}
