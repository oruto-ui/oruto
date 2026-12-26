package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.CapabilityProvider;
import org.glavo.oruto.spi.surface.HostKeyEvent;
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

    /// Gives an embedded engine first access to the application shortcut filter.
    default boolean preempt(HostKeyEvent event) { return false; }
    /// Notifies the attached engine after a platform placement change.
    default void setPlacementListener(@Nullable java.util.function.Consumer<NativeViewPlacement> listener) {}
}
