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

/// Formal imperative controller for a single mounted {@link PopoverWidget}.
@NotNullByDefault
public final class PopoverController {
    /// Mounted popover handle invoked for dismissal.
    @FunctionalInterface
    @NotNullByDefault
    public interface PopoverHandle {
        /// Dismisses the popover cleanly.
        void dismiss();
    }

    /// Authoritative open state shared with the attached popover.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<PopoverHandle> attachment = new ControllerAttachment<>("PopoverController");

    /// Creates a closed popover controller.
    public PopoverController() {}

    /// Attaches a mounted popover owner and returns its mount generation.
    public MountId attach(Widget owner, PopoverHandle handle) {
        attachment.attach(owner, Objects.requireNonNull(handle, "handle"));
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Opens the popover (or records desired state while detached).
    public void open() {
        attachment.checkThread();
        if (!open.peek()) open.set(true);
    }

    /// Closes the popover.
    public void close() {
        attachment.checkThread();
        @Nullable PopoverHandle handle = attachment.target();
        if (handle != null) {
            handle.dismiss();
        } else if (open.peek()) {
            open.set(false);
        }
    }

    /// Toggles the popover open/closed state.
    public void toggle() {
        if (isOpen()) close();
        else open();
    }

    /// Applies an external open-state update emitted by the popover.
    public void setOpen(boolean visible) {
        attachment.checkThread();
        if (open.peek() != visible) open.set(visible);
    }

    /// Reports whether the popover is open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Returns the authoritative open state signal.
    public ReadableBooleanSignal isOpenSignal() {
        return open;
    }

    /// Reports whether a live popover is attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
