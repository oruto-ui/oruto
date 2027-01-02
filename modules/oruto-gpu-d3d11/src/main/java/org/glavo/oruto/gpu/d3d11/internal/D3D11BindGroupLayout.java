package org.glavo.oruto.gpu.d3d11.internal;

import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutDescriptor;
import org.jetbrains.annotations.NotNullByDefault;

/// Direct3D 11 bind-group layout storing validated binding entries for sequential register assignment.
@NotNullByDefault
final class D3D11BindGroupLayout implements GPUBindGroupLayout {
    /// Owning device instance.
    final D3D11Device device;
    /// Immutable layout descriptor.
    private final GPUBindGroupLayoutDescriptor desc;
    /// Tracks whether this layout has been closed.
    private boolean closed;

    /// Registers a validated layout on {@code device}.
    D3D11BindGroupLayout(D3D11Device device, GPUBindGroupLayoutDescriptor desc) {
        this.device = device;
        this.desc = Objects.requireNonNull(desc, "desc");
        device.live.add(this);
    }

    /// Rejects subsequent usage after {@link #close()}.
    void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Bind group layout '" + desc.label() + "' is closed");
        }
    }

    /// Returns the immutable descriptor defining this layout.
    @Override
    public GPUBindGroupLayoutDescriptor descriptor() {
        return desc;
    }

    /// Marks this layout closed and removes it from device tracking.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        device.live.remove(this);
    }
}
