package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Formal imperative controller for a single mounted {@link M3SideSheetWidget}.
@NotNullByDefault
public final class M3SideSheetController {
    /// Mounted side sheet handle delegating veto-aware dismissal and toggling.
    @NotNullByDefault
    public interface SideSheetHandle {
        /// Opens the side sheet.
        void open();

        /// Attempts to close the side sheet honoring {@code onCloseRequest}.
        boolean closeWithVeto();
    }

    /// Authoritative open state.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Transactional single-owner attachment guard.
    private final ControllerAttachment<SideSheetHandle> attachment =
            new ControllerAttachment<>("M3SideSheetController");

    /// Creates a closed side sheet controller.
    public M3SideSheetController() {}

    /// Attaches a mounted side sheet owner and returns its mount generation.
    public MountId attach(Widget owner, SideSheetHandle handle) {
        attachment.attach(owner, Objects.requireNonNull(handle, "handle"));
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Opens the side sheet.
    public void open() {
        attachment.checkThread();
        @Nullable SideSheetHandle handle = attachment.target();
        if (handle != null) {
            handle.open();
        } else {
            open.set(true);
        }
    }

    /// Attempts to close the side sheet, respecting any installed veto when mounted.
    public boolean close() {
        attachment.checkThread();
        @Nullable SideSheetHandle handle = attachment.target();
        if (handle != null) {
            return handle.closeWithVeto();
        }
        boolean wasOpen = open.peek();
        if (wasOpen) open.set(false);
        return wasOpen;
    }

    /// Toggles the side sheet open or closed.
    public void toggle() {
        if (isOpen()) close();
        else open();
    }

    /// Applies an open-state change emitted by the sheet.
    public void setOpen(boolean value) {
        attachment.checkThread();
        if (open.peek() != value) open.set(value);
    }

    /// Reports whether the side sheet is currently open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Returns the authoritative reactive open signal.
    public ReadableBooleanSignal openSignal() {
        return open;
    }

    /// Reports whether a live side sheet is currently attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
