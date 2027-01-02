package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutDescriptor;
import org.jetbrains.annotations.NotNullByDefault;

/// OpenGL bind-group layout storing validated binding metadata for pipeline slot resolution.
@NotNullByDefault
final class GLBindGroupLayout implements GPUBindGroupLayout {
    /// Owning logical device.
    final GLDevice device;
    /// Validated layout descriptor.
    private final GPUBindGroupLayoutDescriptor descriptor;
    /// Whether this layout has been closed.
    boolean closed;

    /// Registers a validated bind-group layout with {@code device}.
    GLBindGroupLayout(GLDevice device, GPUBindGroupLayoutDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        device.live.add(this);
    }

    /// Returns the immutable layout descriptor.
    @Override public GPUBindGroupLayoutDescriptor descriptor() { return descriptor; }

    /// Marks this layout closed and removes it from device tracking.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.live.remove(this);
    }
}
