package org.glavo.oruto.widgets;

import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Controls visibility of one mounted {@link PopoverWidget}.
@NotNullByDefault
public final class PopoverController extends OpenStateController<PopoverController.PopoverHandle> {
    /// Mounted popover handle invoked for dismissal.
    @FunctionalInterface
    @NotNullByDefault
    public interface PopoverHandle {
        /// Dismisses the popover cleanly.
        void dismiss();
    }

    /// Creates a closed controller.
    public PopoverController() {
        super("PopoverController", false, null, handle -> {
            handle.dismiss();
            return true;
        });
    }

    /// Attaches a mounted popover owner and returns its mount generation.
    public MountId attach(Widget owner, PopoverHandle handle) {
        return attachHandle(owner, handle);
    }

    /// Closes the popover.
    public void close() {
        requestClose();
    }

    /// Toggles the popover open/closed state.
    public void toggle() {
        toggleOpen();
    }
}
