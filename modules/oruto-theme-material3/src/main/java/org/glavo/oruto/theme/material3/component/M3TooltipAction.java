package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable action descriptor rendered inside a Material Design 3 Rich Tooltip.
///
/// @deprecated Use {@link org.glavo.oruto.widgets.TooltipAction} directly.
@Deprecated(forRemoval = true)
@NotNullByDefault
public record M3TooltipAction(String label, Runnable onClick) {
    /// Rejects null label or action callback.
    public M3TooltipAction {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(onClick, "onClick");
    }

    /// Creates a tooltip action with the given label and handler.
    public static M3TooltipAction of(String label, Runnable onClick) {
        return new M3TooltipAction(label, onClick);
    }
}
