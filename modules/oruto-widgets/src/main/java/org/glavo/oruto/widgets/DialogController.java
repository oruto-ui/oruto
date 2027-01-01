package org.glavo.oruto.widgets;

import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Controls visibility of one mounted {@link DialogWidget}.
@NotNullByDefault
public final class DialogController extends OpenStateController<DialogController.DialogHandle> {
    /// Mounted dialog handle consulted during vetoed dismissal.
    @FunctionalInterface
    @NotNullByDefault
    public interface DialogHandle {
        /// Attempts to close the dialog respecting its {@code onCloseRequest} veto callback.
        boolean closeWithVeto();
    }

    /// Creates a closed controller.
    public DialogController() {
        super("DialogController", false, null, DialogHandle::closeWithVeto);
    }

    /// Attaches a mounted dialog owner, returning the captured mount generation for safe detachment.
    public MountId attach(Widget owner, DialogHandle handle) {
        return attachHandle(owner, handle);
    }

    /// Attempts to close the dialog respecting {@code onCloseRequest} when attached.
    public boolean close() {
        return requestClose();
    }
}
