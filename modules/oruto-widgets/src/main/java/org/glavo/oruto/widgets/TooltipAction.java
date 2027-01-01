package org.glavo.oruto.widgets;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable action descriptor rendered inside a rich {@link TooltipWidget}.
@NotNullByDefault
public record TooltipAction(String label, Runnable onClick) {
    /// Rejects null label or action callback.
    public TooltipAction {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(onClick, "onClick");
    }

    /// Creates a tooltip action with the given label and handler.
    public static TooltipAction of(String label, Runnable onClick) {
        return new TooltipAction(label, onClick);
    }
}
