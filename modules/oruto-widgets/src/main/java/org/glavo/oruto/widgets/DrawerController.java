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

/// Formal imperative controller for a single mounted {@link DrawerWidget}.
///
/// Safe to call {@link #open()} or {@link #close()} before mount or after unmount; supports
/// transactional handoff across {@code Switch} / locale rebuilds via {@link ControllerAttachment}.
@NotNullByDefault
public final class DrawerController {
    /// Mounted drawer handle consulted during vetoed dismissal.
    @FunctionalInterface
    @NotNullByDefault
    public interface DrawerHandle {
        /// Attempts to close the drawer respecting its close veto callback.
        boolean closeWithVeto();
    }

    /// Authoritative open state shared with the attached drawer.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<DrawerHandle> attachment = new ControllerAttachment<>("DrawerController");

    /// Creates a closed drawer controller.
    public DrawerController() {}

    /// Attaches a mounted drawer owner, returning the captured mount generation for safe detachment.
    public MountId attach(Widget owner, DrawerHandle handle) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(handle, "handle");
        attachment.attach(owner, handle);
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Requests opening the drawer (records desired state when detached).
    public void open() {
        attachment.checkThread();
        if (!open.peek()) open.set(true);
    }

    /// Attempts to close the drawer respecting any registered close veto when attached.
    public boolean close() {
        attachment.checkThread();
        @Nullable DrawerHandle handle = attachment.target();
        if (handle != null) {
            return handle.closeWithVeto();
        }
        boolean wasOpen = open.peek();
        if (wasOpen) open.set(false);
        return wasOpen;
    }

    /// Toggles drawer open state.
    public boolean toggle() {
        if (isOpen()) return close();
        open();
        return true;
    }

    /// Applies an external visibility update emitted by the drawer itself.
    public void setOpen(boolean visible) {
        attachment.checkThread();
        if (open.peek() != visible) open.set(visible);
    }

    /// Reports whether the drawer is currently open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Returns the authoritative open state signal.
    public ReadableBooleanSignal isOpenSignal() {
        return open;
    }

    /// Reports whether a live drawer is currently attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
