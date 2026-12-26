package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.*;
/// Native embedding service on a window.
@NotNullByDefault
@SuppressWarnings("exports")
public interface NativeViewHostCapability {
    /// Type of child container.
    NativeViewContainerKind containerKind();
    /// Zero for virtual containers.
    long parentNativeHandle();
    /// Allocates an initially hidden slot.
    NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config);
}
