package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Resolution strategy when multiple active widget accelerators match the same key event.
@NotNullByDefault
public enum AcceleratorConflictPolicy {
    /// Prefer the matching owner closest to the current focus target in the widget tree (default).
    NEAREST_FOCUS,
    /// Invoke the first matching owner in registration order.
    FIRST_REGISTERED,
    /// Suppress execution and notify the ambiguous-shortcut diagnostic listener whenever multiple owners match.
    DISALLOW_AMBIGUOUS
}
