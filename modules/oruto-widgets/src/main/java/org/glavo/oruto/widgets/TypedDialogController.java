package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Formal asynchronous transactional controller for a typed {@link DialogWidget}.
///
/// Opens the modal without nested event loops and resolves a {@link CompletableFuture} of
/// {@link Optional} on the UI thread when dismissed, confirmed, or permanently unmounted.
@NotNullByDefault
public final class TypedDialogController<R extends @Nullable Object> {
    /// Mounted dialog handle consulted during vetoed dismissal.
    @FunctionalInterface
    @NotNullByDefault
    public interface TypedDialogHandle<R extends @Nullable Object> {
        /// Attempts to close the dialog respecting its {@code onCloseRequest} veto callback.
        boolean closeWithVeto();
    }

    /// Authoritative open state shared with the attached dialog.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Active single-flight result future while the dialog is open or awaiting mount.
    private @Nullable CompletableFuture<Optional<R>> pending;
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<TypedDialogHandle<R>> attachment =
            new ControllerAttachment<>("TypedDialogController");

    /// Creates a closed typed dialog controller.
    public TypedDialogController() {}

    /// Attaches a mounted dialog owner, returning its mount generation for safe detachment.
    public MountId attach(Widget owner, TypedDialogHandle<R> handle) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(handle, "handle");
        attachment.attach(owner, handle);
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and mount generation.
    ///
    /// On permanent unmount (not transactional handoff), resolves any pending future with
    /// {@link Optional#empty()} so callers never wait indefinitely.
    public void detach(Widget owner, MountId mountId) {
        boolean wasActive = attachment.owner() == owner && attachment.isAttached();
        attachment.detach(owner, mountId);
        if (wasActive && !attachment.isAttached()) {
            completePending(Optional.empty());
            if (open.peek()) {
                var runtime = owner.runtime();
                if (runtime.currentPhase() != org.glavo.oruto.core.CommitPhase.IDLE) {
                    runtime.scheduleAfterCommit(() -> {
                        if (!attachment.isAttached() && open.peek()) open.set(false);
                    });
                } else {
                    open.set(false);
                }
            }
        }
    }

    /// Opens the dialog and returns a single-flight future resolved on dismissal or selection.
    public CompletableFuture<Optional<R>> open() {
        attachment.checkThread();
        if (pending != null && !pending.isDone()) {
            return pending;
        }
        var next = new CompletableFuture<Optional<R>>();
        pending = next;
        if (!open.peek()) {
            open.set(true);
        }
        return next;
    }

    /// Attempts to close the dialog (respecting {@code onCloseRequest}) and resolve with {@code result}.
    public boolean closeWithResult(@Nullable R result) {
        attachment.checkThread();
        @Nullable TypedDialogHandle<R> handle = attachment.target();
        if (handle != null) {
            if (!handle.closeWithVeto()) {
                return false;
            }
        } else if (!open.peek()) {
            return false;
        } else {
            open.set(false);
        }
        completePending(Optional.ofNullable(result));
        return true;
    }

    /// Attempts to dismiss the dialog (respecting {@code onCloseRequest}) and resolve with empty.
    public boolean cancel() {
        attachment.checkThread();
        @Nullable TypedDialogHandle<R> handle = attachment.target();
        if (handle != null) {
            if (!handle.closeWithVeto()) {
                return false;
            }
        } else if (!open.peek()) {
            return false;
        } else {
            open.set(false);
        }
        completePending(Optional.empty());
        return true;
    }

    /// Completes the pending future after the dialog itself accepted a closing result action.
    void completeFromAction(@Nullable R result) {
        attachment.checkThread();
        if (open.peek()) open.set(false);
        completePending(Optional.ofNullable(result));
    }

    /// Completes the pending future after the dialog itself accepted a cancel/Escape dismissal.
    void dismissFromDialog() {
        attachment.checkThread();
        if (open.peek()) open.set(false);
        completePending(Optional.empty());
    }

    /// Applies an external visibility change emitted by the dialog host.
    void setOpenFromDialog(boolean visible) {
        attachment.checkThread();
        if (open.peek() != visible) open.set(visible);
        if (!visible) completePending(Optional.empty());
    }

    /// Reports whether the dialog is currently open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Zero-boxing reactive open state signal.
    public ReadableBooleanSignal isOpenSignal() {
        return open;
    }

    /// Reports whether a live dialog is currently attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }

    /// Resolves and clears {@link #pending} if still incomplete.
    private void completePending(Optional<R> value) {
        @Nullable var active = pending;
        pending = null;
        if (active != null && !active.isDone()) {
            active.complete(value);
        }
    }
}
