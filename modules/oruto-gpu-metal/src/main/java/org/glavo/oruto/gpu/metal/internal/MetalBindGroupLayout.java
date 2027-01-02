package org.glavo.oruto.gpu.metal.internal;

import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutDescriptor;
import org.jetbrains.annotations.NotNullByDefault;

/// Managed Metal handle for an immutable {@link GPUBindGroupLayoutDescriptor}.
@NotNullByDefault
final class MetalBindGroupLayout implements GPUBindGroupLayout {
    /// Owning device.
    final MetalDevice device;
    /// Immutable layout description.
    private final GPUBindGroupLayoutDescriptor descriptor;
    /// Prevents use after close.
    boolean closed;

    /// Tracks a new layout handle on {@code device}.
    MetalBindGroupLayout(MetalDevice device, GPUBindGroupLayoutDescriptor descriptor) {
        this.device = device;
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        device.live.add(this);
    }

    /// Immutable layout description.
    @Override
    public GPUBindGroupLayoutDescriptor descriptor() {
        return descriptor;
    }

    /// Idempotently detaches this layout handle from the device.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        device.live.remove(this);
    }
}
