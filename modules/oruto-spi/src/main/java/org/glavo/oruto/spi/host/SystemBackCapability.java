package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;

/// Delivers committed system Back gestures and key presses on the platform thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SystemBackCapability {
    /// Installs or clears the handler. Returning false delegates navigation to the operating system.
    void setBackHandler(@Nullable BooleanSupplier handler);
}
