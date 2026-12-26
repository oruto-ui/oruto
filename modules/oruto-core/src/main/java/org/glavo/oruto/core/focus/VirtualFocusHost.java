package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.*;

/// A viewport that can continue navigation beyond its mounted children.
@NotNullByDefault
@SuppressWarnings("exports")
public interface VirtualFocusHost {
    /// Returns true when a logical neighbor was focused or queued for realization.
    boolean moveVirtualFocus(FocusDirection direction, FocusOrigin origin);
}
