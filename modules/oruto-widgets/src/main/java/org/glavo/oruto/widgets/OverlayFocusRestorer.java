package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Remembers the focus that preceded an overlay, including its input modality and focus ring.
@NotNullByDefault
public final class OverlayFocusRestorer {
    /// A focus target is usable only during the captured mount generation.
    @NotNullByDefault
    record SavedFocus(FocusTarget target, MountGuard guard, FocusOrigin origin, boolean visible) {
        /// Returns false if the target retired or can no longer accept focus.
        boolean restore(FocusManager focus) {
            return guard.isAlive() && focus.requestFocus(target, origin, visible);
        }
    }

    /// Focus saved for the current opening, if any.
    private @Nullable SavedFocus saved;

    /// Creates an empty focus restorer.
    public OverlayFocusRestorer() {}

    /// Captures the current focus before the overlay takes it.
    public void capture(Widget overlay) {
        var focus = overlay.focusManager();
        @Nullable var target = focus.currentFocus();
        saved = target == null ? null : new SavedFocus(target, target.widget().mountGuard(),
                Objects.requireNonNullElse(focus.currentFocusOrigin(), FocusOrigin.PROGRAMMATIC),
                focus.isFocusVisible());
    }

    /// Returns whether a prior focus target is currently captured.
    public boolean hasSavedFocus() {
        return saved != null;
    }

    /// Returns the saved generation for a contextual popup handoff.
    @Nullable SavedFocus snapshot() {
        return saved;
    }

    /// Carries focus across a contextual popup reposition in the same dispatch.
    void resume(@Nullable SavedFocus previous) {
        saved = previous;
    }

    /// Consumes the saved target, optionally leaving newly established focus untouched.
    public boolean restore(Widget overlay, boolean guardUnfocusedOnly) {
        @Nullable var previous = saved;
        clear();
        var focus = overlay.focusManager();
        return previous != null && (!guardUnfocusedOnly || focus.currentFocus() == null) && previous.restore(focus);
    }

    /// Consumes the saved target and restores it after layout if the overlay is still closed.
    public void restoreAfterCommit(Widget overlay, BooleanSupplier stillClosed) {
        @Nullable var previous = saved;
        clear();
        if (previous == null) return;
        var focus = overlay.focusManager();
        overlay.runtime().scheduleAfterCommit(() -> {
            if (stillClosed.getAsBoolean()) previous.restore(focus);
        });
    }

    /// Discards the saved target without moving focus.
    public void clear() {
        saved = null;
    }
}
