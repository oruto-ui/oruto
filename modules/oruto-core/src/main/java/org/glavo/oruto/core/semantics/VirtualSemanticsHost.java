package org.glavo.oruto.core.semantics;

import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Implemented by virtualized list widgets exposing lazy item realization and lookup to accessibility.
@NotNullByDefault
public interface VirtualSemanticsHost {
    /// Returns the currently mounted row widget at {@code index}, or {@code null} when unrealized.
    @Nullable Widget realizedItem(int index);

    /// Requests realization of the row at {@code index} for semantic navigation, returning {@code true} if valid.
    boolean realizeItem(int index);
}
