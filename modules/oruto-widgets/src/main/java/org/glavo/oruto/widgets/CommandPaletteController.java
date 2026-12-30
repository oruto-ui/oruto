package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Formal imperative controller for a single mounted {@link CommandPaletteWidget}.
///
/// Supports pre-mount {@link #open()}/{@link #close()}/{@link #toggle()} calls and transactional
/// handoff across {@code Switch} / locale rebuilds via {@link ControllerAttachment}.
@NotNullByDefault
public final class CommandPaletteController {
    /// Authoritative open state shared with the attached palette.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<Object> attachment = new ControllerAttachment<>("CommandPaletteController");

    /// Creates a closed command palette controller.
    public CommandPaletteController() {}

    /// Attaches a mounted palette owner, returning the captured mount generation for safe detachment.
    public MountId attach(Widget owner) {
        Objects.requireNonNull(owner, "owner");
        attachment.attach(owner, owner);
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Opens the command palette.
    public void open() {
        attachment.checkThread();
        if (!open.peek()) open.set(true);
    }

    /// Closes the command palette.
    public void close() {
        attachment.checkThread();
        if (open.peek()) open.set(false);
    }

    /// Toggles the command palette open state.
    public void toggle() {
        attachment.checkThread();
        open.set(!open.peek());
    }

    /// Applies an external visibility update emitted by the palette itself.
    public void setOpen(boolean visible) {
        attachment.checkThread();
        if (open.peek() != visible) open.set(visible);
    }

    /// Reports whether the palette is currently open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Returns the authoritative open state signal.
    public ReadableBooleanSignal isOpenSignal() {
        return open;
    }

    /// Reports whether a live palette is currently attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
