package org.glavo.oruto.widgets;

import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Retains requested visibility across mounts and transactional owner handoffs.
/// Mounted controls can handle open and close requests before publishing their actual state.
@NotNullByDefault
public abstract class OpenStateController<H> {
    /// Visibility shared by the controller and its mounted owner.
    private final BooleanSignal open;
    /// The sole mounted owner, restored on rollback.
    private final ControllerAttachment<H> attachment;
    /// Optional mounted opening action.
    private final @Nullable Consumer<H> onOpen;
    /// Optional mounted dismissal action, returning false on veto.
    private final @Nullable Predicate<H> onClose;

    /// Creates a controller that updates its visibility directly.
    protected OpenStateController(String name, boolean initiallyOpen) {
        this(name, initiallyOpen, null, null);
    }

    /// Creates a controller with optional mounted request handlers.
    protected OpenStateController(String name, boolean initiallyOpen,
                                  @Nullable Consumer<H> onOpen, @Nullable Predicate<H> onClose) {
        attachment = new ControllerAttachment<>(name);
        open = Signal.ofBoolean(initiallyOpen);
        this.onOpen = onOpen;
        this.onClose = onClose;
    }

    /// Attaches a live owner and returns the generation required for detachment.
    protected final MountId attachHandle(Widget owner, H handle) {
        attachment.attach(owner, handle);
        return owner.mountId();
    }

    /// Detaches only the matching owner and mount generation.
    public final void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Opens the control or records an opening request until the next mount.
    public final void open() {
        attachment.checkThread();
        @Nullable H handle = attachment.target();
        if (handle != null && onOpen != null) onOpen.accept(handle);
        else if (!open.peek()) open.set(true);
    }

    /// Requests dismissal, respecting any mounted close veto.
    protected final boolean requestClose() {
        attachment.checkThread();
        @Nullable H handle = attachment.target();
        if (handle != null && onClose != null) return onClose.test(handle);
        if (!open.peek()) return false;
        open.set(false);
        return true;
    }

    /// Reports whether the requested change was accepted.
    protected final boolean toggleOpen() {
        if (isOpen()) return requestClose();
        open();
        return true;
    }

    /// Publishes an accepted visibility change without invoking request handlers.
    public final void setOpen(boolean visible) {
        attachment.checkThread();
        if (open.peek() != visible) open.set(visible);
    }

    /// Returns current visibility without subscribing.
    public final boolean isOpen() {
        return open.peek();
    }

    /// Returns the authoritative visibility signal.
    public final ReadableBooleanSignal isOpenSignal() {
        return open;
    }

    /// Reports whether a live owner is attached.
    public final boolean isAttached() {
        return attachment.isAttached();
    }
}
