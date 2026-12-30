package org.glavo.oruto.widgets.docking;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Detached floating window hosting a dock subtree.
@NotNullByDefault
public record DockFloatingWindow(String windowId, Rect logicalBounds, DockNode root) {
    /// Validates required window metadata and root subtree.
    public DockFloatingWindow {
        Objects.requireNonNull(windowId, "windowId");
        Objects.requireNonNull(logicalBounds, "logicalBounds");
        Objects.requireNonNull(root, "root");
    }
}
