package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Surface-local pointer feedback.
@NotNullByDefault
public interface CursorCapability {
    /// Selects the cursor for the client area.
    void setCursor(CursorShape shape);
}
