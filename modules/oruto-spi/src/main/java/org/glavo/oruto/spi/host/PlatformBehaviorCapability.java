package org.glavo.oruto.spi.host;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Push-based host capability publishing theme-independent OS or client interaction conventions.
@NotNullByDefault
public interface PlatformBehaviorCapability {
    /// Returns the current platform behavior conventions.
    PlatformBehavior currentBehavior();

    /// Replaces or clears the platform-thread change observer.
    void setListener(@Nullable Consumer<PlatformBehavior> listener);
}
