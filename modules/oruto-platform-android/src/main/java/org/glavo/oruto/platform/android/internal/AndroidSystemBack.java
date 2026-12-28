package org.glavo.oruto.platform.android.internal;

import java.util.function.BooleanSupplier;
import org.glavo.oruto.spi.host.SystemBackCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Routes Android Back button and predictive back commits into the registered session handler.
@NotNullByDefault
public final class AndroidSystemBack implements SystemBackCapability {
    /// Active navigation handler registered by `WindowHostSession`.
    private @Nullable BooleanSupplier handler;

    /// Creates an empty back handler slot.
    public AndroidSystemBack() {}

    /// Installs or clears the handler.
    @Override
    public void setBackHandler(@Nullable BooleanSupplier next) {
        handler = next;
    }

    /// Invokes the handler on the platform thread, returning false when absent or declined.
    public boolean dispatch() {
        return handler != null && handler.getAsBoolean();
    }
}
