package org.glavo.oruto.core.input;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Mutable negotiation event bubbled from the focused widget before window-scoped accelerators trigger.
@NotNullByDefault
public final class ShortcutOverrideEvent {
    /// Pending keyboard event under negotiation.
    private final KeyEvent keyEvent;
    /// Widget that currently holds keyboard focus.
    private final Widget focusedTarget;
    /// Whether an ancestor or the focused widget claimed the key for normal key dispatch.
    private boolean overridden;

    /// Creates an unaccepted override negotiation event.
    public ShortcutOverrideEvent(KeyEvent keyEvent, Widget focusedTarget) {
        this.keyEvent = Objects.requireNonNull(keyEvent, "keyEvent");
        this.focusedTarget = Objects.requireNonNull(focusedTarget, "focusedTarget");
    }

    /// Pending keyboard event being negotiated.
    public KeyEvent keyEvent() {
        return keyEvent;
    }

    /// Widget currently owning keyboard focus.
    public Widget focusedTarget() {
        return focusedTarget;
    }

    /// Reports whether any widget claimed this key event to suppress window-scoped accelerators.
    public boolean isOverridden() {
        return overridden;
    }

    /// Claims the key event for focused-widget key handling, suppressing window-scoped accelerators.
    public void acceptOverride() {
        overridden = true;
    }
}
