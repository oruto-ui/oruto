package org.glavo.oruto.spi.host;

import org.glavo.oruto.base.geometry.Size;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Initial logical window size, host-managed frame preferences, and screen placement policy.
@SuppressWarnings("exports")
@NotNullByDefault
public record WindowDescriptor(String title, Size initialLogicalSize, boolean resizable, boolean decorated,
                               WindowInitialPlacement initialPlacement) {
    /// Requires non-null descriptor components.
    public WindowDescriptor {
        Objects.requireNonNull(title);
        Objects.requireNonNull(initialLogicalSize);
        Objects.requireNonNull(initialPlacement);
    }

    /// Uses cursor-display centering by default for consistent desktop ergonomics across platforms.
    public WindowDescriptor(String title, Size initialLogicalSize, boolean resizable, boolean decorated) {
        this(title, initialLogicalSize, resizable, decorated, WindowInitialPlacement.CENTER_CURSOR_DISPLAY);
    }

    /// Returns a copy with the requested initial placement policy.
    public WindowDescriptor withInitialPlacement(WindowInitialPlacement placement) {
        return new WindowDescriptor(title, initialLogicalSize, resizable, decorated, placement);
    }
}
