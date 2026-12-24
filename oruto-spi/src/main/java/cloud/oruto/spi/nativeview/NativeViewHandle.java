package cloud.oruto.spi.nativeview;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.CapabilityProvider;
import cloud.oruto.spi.surface.HostKeyEvent;
import java.util.function.Predicate;

/// Platform-thread child slot.
@NotNullByDefault
@SuppressWarnings("exports")
public interface NativeViewHandle extends CapabilityProvider, AutoCloseable {
    /// Stable until removal.
    long viewId();
    /// Applies committed geometry and modal state.
    void updatePlacement(NativeViewPlacement placement);
    /// Transfers keyboard focus to the child.
    void requestFocus();
    /// Allows the host to claim shortcuts first.
    void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> preemptor);
    /// Removes the child once.
    @Override void close();
}
