package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional surface drop target.
@NotNullByDefault
public interface DropTargetCapability {
    /// Replaces the handler, or disables drops with null.
    void setDropHandler(@Nullable DropTargetHandler handler);
}
