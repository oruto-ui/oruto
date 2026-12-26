package org.glavo.oruto.spi.external;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;

/// Borrowed GPU frame with a completion callback.
@NotNullByDefault
@SuppressWarnings("exports")
public record ExternalSharedFrame(long revision, SharedTextureDescriptor descriptor,
                                  boolean premultipliedAlpha, @Nullable Runnable onGpuRelease) {
    /// Requires the exported descriptor.
    public ExternalSharedFrame {
        java.util.Objects.requireNonNull(descriptor);
        if (onGpuRelease != null) {
            var release = new java.util.concurrent.atomic.AtomicReference<Runnable>(onGpuRelease);
            onGpuRelease = () -> {
                @Nullable var action = release.getAndSet(null);
                if (action != null) action.run();
            };
        }
    }
}
