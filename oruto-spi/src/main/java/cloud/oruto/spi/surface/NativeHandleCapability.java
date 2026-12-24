package cloud.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Exposes a borrowed platform identifier for the lifetime of its surface.
@SuppressWarnings("exports")
@NotNullByDefault
public interface NativeHandleCapability {
    /// Returns the opaque native handle without transferring ownership.
    long nativeHandle();

    /// Identifies the platform window-system handle family.
    default NativeSurfaceKind nativeSurfaceKind() {
        return NativeSurfaceKind.UNKNOWN;
    }

    /// Optional connection or display paired with the window, or zero if absent.
    default long nativeDisplayHandle() {
        return 0L;
    }

    /// Secondary connection used by embedded child slots.
    default long secondaryNativeHandle() { return nativeDisplayHandle(); }
}
