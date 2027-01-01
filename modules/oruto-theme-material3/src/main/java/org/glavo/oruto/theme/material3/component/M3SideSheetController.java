package org.glavo.oruto.theme.material3.component;

import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.widgets.OpenStateController;
import org.jetbrains.annotations.NotNullByDefault;

/// Controls visibility of one mounted {@link M3SideSheetWidget}.
@NotNullByDefault
public final class M3SideSheetController extends OpenStateController<M3SideSheetController.SideSheetHandle> {
    /// Mounted side sheet handle delegating veto-aware dismissal and toggling.
    @NotNullByDefault
    public interface SideSheetHandle {
        /// Opens the side sheet.
        void open();

        /// Attempts to close the side sheet honoring {@code onCloseRequest}.
        boolean closeWithVeto();
    }

    /// Creates a closed controller.
    public M3SideSheetController() {
        super("M3SideSheetController", false, SideSheetHandle::open, SideSheetHandle::closeWithVeto);
    }

    /// Attaches a mounted side sheet owner and returns its mount generation.
    public MountId attach(Widget owner, SideSheetHandle handle) {
        return attachHandle(owner, handle);
    }

    /// Deprecated alias for {@link #isOpenSignal()}.
    @Deprecated(forRemoval = true)
    public ReadableBooleanSignal openSignal() {
        return isOpenSignal();
    }

    /// Attempts to close the side sheet, respecting any installed veto when mounted.
    public boolean close() {
        return requestClose();
    }

    /// Toggles the side sheet open or closed.
    public void toggle() {
        toggleOpen();
    }
}
