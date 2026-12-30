package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Formal imperative controller for a single mounted {@link DisclosureWidget}.
@NotNullByDefault
public final class DisclosureController {
    /// Authoritative expansion state.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<Widget> attachment = new ControllerAttachment<>("DisclosureController");

    /// Creates a collapsed disclosure controller.
    public DisclosureController() {}

    /// Creates a disclosure controller with an initial expanded state.
    public DisclosureController(boolean initiallyOpen) {
        open.set(initiallyOpen);
    }

    /// Attaches a mounted disclosure owner and returns its mount generation.
    public MountId attach(Widget owner) {
        attachment.attach(Objects.requireNonNull(owner, "owner"), owner);
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Expands the disclosure.
    public void open() {
        attachment.checkThread();
        if (!open.peek()) open.set(true);
    }

    /// Collapses the disclosure.
    public void close() {
        attachment.checkThread();
        if (open.peek()) open.set(false);
    }

    /// Toggles expanded/collapsed state.
    public void toggle() {
        attachment.checkThread();
        open.set(!open.peek());
    }

    /// Applies an external expansion update emitted by the disclosure.
    public void setOpen(boolean expanded) {
        attachment.checkThread();
        if (open.peek() != expanded) open.set(expanded);
    }

    /// Reports whether the disclosure is currently expanded.
    public boolean isOpen() {
        return open.peek();
    }

    /// Returns the authoritative expansion signal.
    public ReadableBooleanSignal isOpenSignal() {
        return open;
    }

    /// Reports whether a live disclosure is attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
