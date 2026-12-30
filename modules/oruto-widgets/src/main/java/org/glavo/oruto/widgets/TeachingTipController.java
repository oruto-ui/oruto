package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Formal imperative controller for a single mounted {@link TeachingTipWidget}.
@NotNullByDefault
public final class TeachingTipController {
    /// Authoritative open state.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<TeachingTipWidget> attachment = new ControllerAttachment<>("TeachingTipController");

    /// Creates a closed teaching tip controller.
    public TeachingTipController() {}

    /// Attaches a mounted teaching tip and returns its mount generation.
    public MountId attach(TeachingTipWidget owner) {
        attachment.attach(Objects.requireNonNull(owner, "owner"), owner);
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Opens the teaching tip.
    public void open() {
        attachment.checkThread();
        if (!open.peek()) open.set(true);
    }

    /// Closes the teaching tip.
    public void close() {
        attachment.checkThread();
        if (open.peek()) open.set(false);
    }

    /// Toggles the teaching tip open/closed state.
    public void toggle() {
        if (isOpen()) close();
        else open();
    }

    /// Reports whether the teaching tip is open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Returns the authoritative open state signal.
    public ReadableBooleanSignal isOpenSignal() {
        return open;
    }

    /// Reports whether a live teaching tip is attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
