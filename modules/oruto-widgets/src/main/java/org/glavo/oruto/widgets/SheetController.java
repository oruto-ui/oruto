package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Formal imperative controller for a single mounted {@link SheetWidget}.
@NotNullByDefault
public final class SheetController {
    /// Mounted sheet handle for detent transitions and vetoed dismissal.
    @NotNullByDefault
    public interface SheetHandle {
        /// Opens the sheet at its default lowest detent.
        void openDefault();

        /// Opens or snaps the sheet to {@code detent}.
        void openDetent(PresentationDetent detent);

        /// Attempts to close the sheet respecting {@code onCloseRequest}.
        boolean closeWithVeto();
    }

    /// Authoritative active detent ({@code null} when closed).
    private final Signal<@Nullable PresentationDetent> activeDetent = Signal.of(null);
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<SheetHandle> attachment = new ControllerAttachment<>("SheetController");

    /// Creates a closed sheet controller.
    public SheetController() {}

    /// Attaches a mounted sheet owner and returns its mount generation.
    public MountId attach(Widget owner, SheetHandle handle) {
        attachment.attach(owner, Objects.requireNonNull(handle, "handle"));
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Opens the sheet at its default detent.
    public void open() {
        attachment.checkThread();
        @Nullable SheetHandle handle = attachment.target();
        if (handle != null) {
            handle.openDefault();
        } else {
            activeDetent.set(PresentationDetent.MEDIUM);
        }
    }

    /// Opens or snaps the sheet to {@code detent}.
    public void open(PresentationDetent detent) {
        attachment.checkThread();
        Objects.requireNonNull(detent, "detent");
        @Nullable SheetHandle handle = attachment.target();
        if (handle != null) {
            handle.openDetent(detent);
        } else {
            activeDetent.set(detent);
        }
    }

    /// Attempts to dismiss the sheet respecting {@code onCloseRequest} when attached.
    public boolean close() {
        attachment.checkThread();
        @Nullable SheetHandle handle = attachment.target();
        if (handle != null) {
            return handle.closeWithVeto();
        }
        boolean wasOpen = activeDetent.peek() != null;
        if (wasOpen) activeDetent.set(null);
        return wasOpen;
    }

    /// Applies a detent change emitted by the sheet.
    public void setActiveDetent(@Nullable PresentationDetent detent) {
        attachment.checkThread();
        if (!Objects.equals(activeDetent.peek(), detent)) {
            activeDetent.set(detent);
        }
    }

    /// Reports whether the sheet is currently open.
    public boolean isOpen() {
        return activeDetent.peek() != null;
    }

    /// Returns the active detent, or {@code null} when closed.
    public @Nullable PresentationDetent activeDetent() {
        return activeDetent.peek();
    }

    /// Returns the authoritative reactive active detent signal.
    public ReadableSignal<@Nullable PresentationDetent> activeDetentSignal() {
        return activeDetent;
    }

    /// Reports whether a live sheet is attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
