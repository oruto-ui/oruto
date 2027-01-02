package org.glavo.oruto.gpu.metal.internal;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUBindGroup;
import org.glavo.oruto.spi.gpu.GPUBindGroupDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupEntry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Managed Metal bind group storing validated resource handles for direct command-encoder binding.
@NotNullByDefault
final class MetalBindGroup implements GPUBindGroup {
    /// Owning device.
    final MetalDevice device;
    /// Immutable bind-group description.
    private final GPUBindGroupDescriptor descriptor;
    /// Fast lookup of bound resource entries keyed by binding index.
    private final Map<Integer, GPUBindGroupEntry> entriesByBinding;
    /// Prevents use after close.
    boolean closed;

    /// Validates ownership and liveness of the layout and all referenced resources.
    MetalBindGroup(MetalDevice device, GPUBindGroupDescriptor descriptor) {
        this.device = device;
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        device.bindGroupLayout(descriptor.layout());
        var entries = descriptor.entries();
        this.entriesByBinding = new HashMap<>(entries.size() * 2);
        for (var entry : entries) {
            switch (entry) {
                case GPUBindGroupEntry.BufferBinding bb -> device.buffer(bb.buffer());
                case GPUBindGroupEntry.TextureBinding tb -> device.texture(tb.texture());
                case GPUBindGroupEntry.SamplerBinding sb -> device.sampler(sb.sampler());
            }
            entriesByBinding.put(entry.binding(), entry);
        }
        device.live.add(this);
    }

    /// Returns the entry bound at {@code binding}, or {@code null} when absent.
    @Nullable GPUBindGroupEntry entry(int binding) {
        return entriesByBinding.get(binding);
    }

    /// Immutable bind-group description.
    @Override
    public GPUBindGroupDescriptor descriptor() {
        return descriptor;
    }

    /// Idempotently detaches this bind-group handle from the device.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        device.live.remove(this);
    }
}
