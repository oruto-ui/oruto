package org.glavo.oruto.core.style;

import org.jetbrains.annotations.NotNullByDefault;

/// Origin of the winning declaration at a mounted widget.
@SuppressWarnings("exports")
@NotNullByDefault
public enum StyleOrigin {
    /// Key fallback.
    DEFAULT,
    /// Resolved through an ancestor.
    INHERITED,
    /// Control-provided declaration.
    CONTROL_DEFAULT,
    /// Theme, local or forced-color declaration.
    APPLICATION
}
