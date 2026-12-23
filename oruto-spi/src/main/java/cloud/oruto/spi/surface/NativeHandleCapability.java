package cloud.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Exposes a borrowed platform identifier for the lifetime of its surface.
@SuppressWarnings("exports")
@NotNullByDefault
public interface NativeHandleCapability {
    /// Returns the opaque native handle without transferring ownership.
    long nativeHandle();
}
