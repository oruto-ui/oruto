package org.glavo.oruto.widgets;

import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Controls visibility of one mounted {@link DisclosureWidget}.
@NotNullByDefault
public final class DisclosureController extends OpenStateController<Widget> {
    /// Creates a closed controller.
    public DisclosureController() {
        this(false);
    }

    /// Creates a controller with the given initial expansion state.
    public DisclosureController(boolean initiallyOpen) {
        super("DisclosureController", initiallyOpen);
    }

    /// Attaches a mounted disclosure owner and returns its mount generation.
    public MountId attach(Widget owner) {
        return attachHandle(owner, owner);
    }

    /// Collapses the disclosure.
    public void close() {
        requestClose();
    }

    /// Toggles expanded/collapsed state.
    public void toggle() {
        toggleOpen();
    }
}
