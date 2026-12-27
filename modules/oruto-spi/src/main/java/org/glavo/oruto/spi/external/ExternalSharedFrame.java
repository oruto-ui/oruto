package org.glavo.oruto.spi.external;

import org.jetbrains.annotations.*;
import java.util.function.Supplier;
import org.glavo.oruto.spi.output.*;

/// Borrowed GPU frame with an optional software snapshot of the same revision.
/// Read the snapshot before releasing the lease. The returned pixels outlive the lease.
@NotNullByDefault
@SuppressWarnings("exports")
public record ExternalSharedFrame(long revision, SharedTextureDescriptor descriptor,
                                  boolean premultipliedAlpha, @Nullable Runnable onGpuRelease,
                                  @Nullable Supplier<ExternalPixelFrame> pixelFallback) {
    /// Creates a GPU-only frame.
    public ExternalSharedFrame(long revision, SharedTextureDescriptor descriptor,
                               boolean premultipliedAlpha, @Nullable Runnable onGpuRelease) {
        this(revision, descriptor, premultipliedAlpha, onGpuRelease, null);
    }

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
