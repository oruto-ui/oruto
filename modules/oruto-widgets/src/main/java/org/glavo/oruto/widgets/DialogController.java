package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Formal imperative controller for a single mounted {@link DialogWidget}.
///
/// Safe to call {@link #open()} or {@link #close()} before mount or after unmount; supports
/// transactional handoff across {@code Switch} / locale rebuilds via {@link ControllerAttachment}.
@NotNullByDefault
public final class DialogController {
    /// Mounted dialog handle consulted during vetoed dismissal.
    @FunctionalInterface
    @NotNullByDefault
    public interface DialogHandle {
        /// Attempts to close the dialog respecting its {@code onCloseRequest} veto callback.
        boolean closeWithVeto();
    }

    /// Authoritative open state shared with the attached dialog.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<DialogHandle> attachment = new ControllerAttachment<>("DialogController");

    /// Creates a closed dialog controller.
    public DialogController() {}

    /// Attaches a mounted dialog owner, returning the captured mount generation for safe detachment.
    public MountId attach(Widget owner, DialogHandle handle) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(handle, "handle");
        attachment.attach(owner, handle);
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Requests opening the dialog (records desired state when detached).
    public void open() {
        attachment.checkThread();
        if (!open.peek()) open.set(true);
    }

    /// Attempts to close the dialog respecting {@code onCloseRequest} when attached.
    public boolean close() {
        attachment.checkThread();
        @Nullable DialogHandle handle = attachment.target();
        if (handle != null) {
            return handle.closeWithVeto();
        }
        boolean wasOpen = open.peek();
        if (wasOpen) open.set(false);
        return wasOpen;
    }

    /// Applies an external visibility request emitted by the dialog itself.
    public void setOpen(boolean visible) {
        attachment.checkThread();
        if (open.peek() != visible) open.set(visible);
    }

    /// Reports whether the dialog is currently open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Returns the authoritative open state signal.
    public ReadableBooleanSignal isOpenSignal() {
        return open;
    }

    /// Reports whether a live dialog is currently attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
