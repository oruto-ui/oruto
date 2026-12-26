package org.glavo.oruto.spi.host;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Live desktop appearance preferences.
@NotNullByDefault
public interface SystemAppearanceCapability {
    /// Returns the most recent snapshot.
    SystemAppearance currentAppearance();

    /// Replaces the platform-thread listener, or clears it with null.
    void setListener(@Nullable Consumer<SystemAppearance> listener);
}
