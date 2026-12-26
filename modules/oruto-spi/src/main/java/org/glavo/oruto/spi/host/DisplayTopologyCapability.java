package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Rect;
import java.util.List;

/// Snapshot and platform-thread notification of monitor changes.
@NotNullByDefault
@SuppressWarnings("exports")
public interface DisplayTopologyCapability {
    /// Currently connected monitors.
    @Unmodifiable List<DisplayInfo> displays();
    /// Union including gaps between monitors.
    default Rect virtualDesktopLogicalBounds() {
        Rect bounds = Rect.EMPTY;
        for (var display : displays()) bounds = bounds.union(display.logicalBounds());
        return bounds;
    }
    /// Replaces or removes the listener.
    void setListener(@Nullable Runnable onTopologyChanged);
}
