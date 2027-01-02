package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.spi.gpu.GPUBindGroup;
import org.glavo.oruto.spi.gpu.GPUBindGroupDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupEntry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// OpenGL bind group holding validated resource entries indexed for fast draw-time binding.
@NotNullByDefault
final class GLBindGroup implements GPUBindGroup {
    /// Owning logical device.
    final GLDevice device;
    /// Validated bind-group descriptor.
    private final GPUBindGroupDescriptor descriptor;
    /// Validated entries sorted by ascending binding index.
    final GPUBindGroupEntry[] sortedEntries;
    /// Whether this bind group has been closed.
    boolean closed;

    /// Validates resource ownership against {@code device} and records sorted entries.
    GLBindGroup(GLDevice device, GPUBindGroupDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        device.bindGroupLayout(descriptor.layout());
        var entries = descriptor.entries();
        var sorted = entries.toArray(GPUBindGroupEntry[]::new);
        java.util.Arrays.sort(sorted, java.util.Comparator.comparingInt(GPUBindGroupEntry::binding));
        for (var entry : sorted) {
            switch (entry) {
                case GPUBindGroupEntry.BufferBinding buf -> device.buffer(buf.buffer());
                case GPUBindGroupEntry.TextureBinding tex -> device.texture(tex.texture());
                case GPUBindGroupEntry.SamplerBinding smp -> device.sampler(smp.sampler());
            }
        }
        this.sortedEntries = sorted;
        device.live.add(this);
    }

    /// Returns the immutable bind-group descriptor.
    @Override public GPUBindGroupDescriptor descriptor() { return descriptor; }

    /// Finds the bound entry matching {@code binding}, or {@code null} when absent.
    @Nullable GPUBindGroupEntry entry(int binding) {
        int lo = 0;
        int hi = sortedEntries.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int current = sortedEntries[mid].binding();
            if (current == binding) return sortedEntries[mid];
            if (current < binding) lo = mid + 1;
            else hi = mid - 1;
        }
        return null;
    }

    /// Marks this bind group closed and removes it from device tracking.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.live.remove(this);
    }
}
