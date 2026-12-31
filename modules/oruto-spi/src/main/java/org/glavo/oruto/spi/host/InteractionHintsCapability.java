package org.glavo.oruto.spi.host;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Live platform interaction preferences parallel to {@link SystemAppearanceCapability}.
@NotNullByDefault
public interface InteractionHintsCapability {
    /// Returns the latest observed platform interaction hints.
    InteractionHints currentHints();

    /// Replaces or clears the platform-thread change observer.
    void setListener(@Nullable Consumer<InteractionHints> listener);
}
