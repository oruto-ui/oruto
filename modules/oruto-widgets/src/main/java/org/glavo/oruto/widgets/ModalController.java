package org.glavo.oruto.widgets;

import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Controls visibility of one mounted {@link ModalWidget}.
@NotNullByDefault
public final class ModalController extends OpenStateController<ModalController.ModalHandle> {
    /// Mounted modal handle consulted during vetoed dismissal.
    @FunctionalInterface
    @NotNullByDefault
    public interface ModalHandle {
        /// Attempts to close the modal respecting its close veto callback.
        boolean closeWithVeto();
    }

    /// Creates a closed controller.
    public ModalController() {
        super("ModalController", false, null, ModalHandle::closeWithVeto);
    }

    /// Attaches a mounted modal owner, returning the captured mount generation for safe detachment.
    public MountId attach(Widget owner, ModalHandle handle) {
        return attachHandle(owner, handle);
    }

    /// Attempts to close the modal respecting any registered close veto when attached.
    public boolean close() {
        return requestClose();
    }
}
