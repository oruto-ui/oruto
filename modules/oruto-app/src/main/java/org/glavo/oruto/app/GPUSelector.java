package org.glavo.oruto.app;

import org.glavo.oruto.spi.gpu.GPUAdapterInfo;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/// Application policy for graphics adapter selection.
@FunctionalInterface
@NotNullByDefault
public interface GPUSelector {
    /// Returns the adapters to try in order, or an empty list to use software rendering.
    @Unmodifiable List<GPUAdapterInfo> select(@Unmodifiable List<GPUAdapterInfo> adapters,
                                             NativeSurfaceKind surfaceKind, HostEnvironmentInfo env);
}
