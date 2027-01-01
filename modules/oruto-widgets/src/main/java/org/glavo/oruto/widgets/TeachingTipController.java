package org.glavo.oruto.widgets;

import org.glavo.oruto.core.MountId;
import org.jetbrains.annotations.NotNullByDefault;

/// Controls visibility of one mounted {@link TeachingTipWidget}.
@NotNullByDefault
public final class TeachingTipController extends OpenStateController<TeachingTipWidget> {
    /// Creates a closed controller.
    public TeachingTipController() {
        super("TeachingTipController", false);
    }

    /// Attaches a mounted teaching tip and returns its mount generation.
    public MountId attach(TeachingTipWidget owner) {
        return attachHandle(owner, owner);
    }

    /// Closes the teaching tip.
    public void close() {
        requestClose();
    }

    /// Toggles the teaching tip open/closed state.
    public void toggle() {
        toggleOpen();
    }
}
